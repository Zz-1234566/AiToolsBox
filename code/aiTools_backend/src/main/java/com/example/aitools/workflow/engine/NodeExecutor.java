package com.example.aitools.workflow.engine;

import com.example.aitools.ai.AiClient;
import com.example.aitools.common.NodeIoTypeEnum;
import com.example.aitools.dto.BatchFilePayload;
import com.example.aitools.entity.AiTool;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.service.AiPromptTemplateService;
import com.example.aitools.service.OcrService;
import com.example.aitools.service.TranscribeService;
import com.example.aitools.service.document.DocumentParser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 工作流节点执行器：把一个节点（工具）执行 N 次，返回 N 个输出。
 * <p>
 * <b>定位</b>：只依赖「能力层」（TranscribeService / DocumentParser / OcrService / AiClient），
 * 不依赖 Controller / Handler，与现有工具入口是平级的消费者，互不影响。
 * <p>
 * <b>数组语义</b>：inputs 为上游输出列表。
 * <ul>
 *   <li>源节点（无上游）：inputs 长度 1（用户填的文本或上传的单个文件）</li>
 *   <li>汇聚节点（多上游）：inputs 长度 N，逐项独立处理，输出 N 个结果，不混在一起</li>
 * </ul>
 * 单输入即 N=1 的特例，故统一成一个签名。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NodeExecutor {

    private final TranscribeService transcribeService;
    private final DocumentParser documentParser;
    private final OcrService ocrService;
    private final AiClient aiClient;
    private final AiPromptTemplateService aiPromptTemplateService;
    private final AiToolMapper aiToolMapper;
    private final com.example.aitools.service.HistoryService historyService;
    private final com.example.aitools.config.FileConfig fileConfig;
    private final com.example.aitools.service.SegmentationService segmentationService;
    private final com.example.aitools.service.FileStorageService fileStorageService;

    /**
     * 执行节点：N 进 N 出（不含工作流来源信息，历史按「单工具调用」记录）。
     *
     * @see #execute(String, List, Map, Long, String, String)
     */
    public List<String> execute(String toolCode, List<String> inputs, Map<String, String> params) {
        return execute(toolCode, inputs, params, null, null, null, null);
    }

    /**
     * 执行节点：N 进 N 出，并按需写入带工作流来源的工具历史。
     * <p>
     * 每处理一个输入写一条历史（sourceType=2 + runId + nodeId + nodeName），
     * 使工具使用历史可反查「由哪条工作流的哪个节点产生」。
     *
     * @param toolCode 节点对应的工具编码（sys_aitools_tool.tool_code）
     * @param inputs   输入列表。文本节点为文本内容；文件节点为文件路径/URL 标识（由调用方落盘后传入）
     * @param params   节点参数（promptFormat / promptGenerate / promptId 等），可为 null
     * @param userId   发起工作流的用户；为 null 时不写历史（历史需归属用户）
     * @param runId    工作流运行 ID；为 null 时按「单工具调用」记录
     * @param nodeId   节点 ID（node_results 的键，如 n1）
     * @param nodeName 节点名称快照；为 null 时用工具名兜底
     * @return 输出列表，与 inputs 等长（逐项处理）
     */
    public List<String> execute(String toolCode, List<String> inputs, Map<String, String> params,
                                Long userId, String runId, String nodeId, String nodeName) {
        return execute(toolCode, inputs, params, userId, runId, nodeId, nodeName, null);
    }

    /**
     * 执行节点（带源节点输入文件的原始文件名）。
     * <p>
     * <b>为什么要这一层</b>：文件节点拿到的 input 是 COS 签名地址，
     * object key 形如 {uuid}.{ext}，写进历史就是一条 32 位十六进度的 uuid 名，
     * 用户在「工具使用历史」里根本认不出自己传的是哪个文件。
     * 原始名只在「上传那一刻」存在于前端，由 WorkflowRunRequest.inputFileNames 旁路带进来，
     * 此处按数组下标与 inputs 对应（源节点二者同序同长），
     * 写历史时用原始名代替 URL。取不到就<b>原样写 input</b>（URL），不编造。
     *
     * @param inputNames 与 inputs 同序的原始文件名数组；为 null / 长度不够时回落到写 input 本身。
     *                   仅源节点有值；下游节点的输入是上游文本产物，不适用。
     */
    public List<String> execute(String toolCode, List<String> inputs, Map<String, String> params,
                                Long userId, String runId, String nodeId, String nodeName,
                                List<String> inputNames) {
        if (inputs == null || inputs.isEmpty()) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点缺少输入内容，请检查上游节点配置");
        }
        AiTool tool = findByCode(toolCode);
        String inputType = firstInputType(tool.getInputType());

        // 【待办】工作流的**文件类**节点产物尚未接入产物表：
        //   节点输出若是文件（如抠图结果），这里只拿到文本，产物没有落 sys_tool_output，
        //   导致 listByRunId 恒空、运行详情里的 outputs 恒空。
        //   接入方式：在下面的循环里，对文件型输出调 ToolOutputService.saveFileOutput(runId, nodeId, ...)。
        //   注意：批量任务来源的产物链路是通的（saveBatchFileOutput），不要混淆。
        List<String> outputs = new ArrayList<>(inputs.size());
        for (int i = 0; i < inputs.size(); i++) {
            String input = inputs.get(i);
            Long historyId = null;
            if (userId != null) {
                // 优先写原始文件名；拿不到（老数据 / 非源节点 / 下标越界）就写 input 本身
                String originalName = (inputNames != null && i < inputNames.size()) ? inputNames.get(i) : null;
                String historyInput = (originalName != null && !originalName.isBlank())
                        ? originalName : truncateForHistory(input);
                historyId = historyService.createWorkflowNodeHistory(userId, tool.getId(), null,
                        toolCode, historyInput, runId, nodeId,
                        nodeName != null ? nodeName : tool.getToolName());
            }
            long start = System.currentTimeMillis();
            try {
                String out = executeOne(toolCode, inputType, input, params);
                outputs.add(out);
                if (historyId != null) {
                    historyService.completeHistory(historyId, out, (int) (System.currentTimeMillis() - start));
                }
                log.info("[workflow-node] toolCode={} inputType={} [{}/{}] outLen={} history={}",
                        toolCode, inputType, i + 1, inputs.size(), out == null ? 0 : out.length(), historyId);
            } catch (Exception e) {
                if (historyId != null) {
                    historyService.failHistory(historyId, e.getMessage());
                }
                throw e;
            }
        }
        return outputs;
    }

    /** 写历史前的输入截断（与 HistoryServiceImpl 的上限保持一致，避免超长文本写库失败） */
    /**
     * image 输入的节点：按<b>工具编码</b>分派，而不是一律 OCR。
     * <p>
     * 旧实现只按 input_type 的第一段分派，导致「图片背景去除 / 证件照换底」节点
     * 实际调用的是腾讯云 OCR（付费文本接口），产出与声明的 output_type=image 不符。
     */
    String runImageNode(String toolCode, String input, Map<String, String> params) {
        if ("image-bg-remover".equals(toolCode)) {
            com.example.aitools.dto.SegmentResult r =
                    segmentationService.removeBackgroundTransparent(bytesOf(input));
            return storeImageResult(r, "背景已去除");
        }
        if ("id-photo-bg-change".equals(toolCode)) {
            String color = params == null ? null : params.get("backgroundColor");
            com.example.aitools.dto.SegmentResult r = segmentationService.removeBackground(
                    bytesOf(input), (color == null || color.isBlank()) ? "white" : color);
            return storeImageResult(r, "换底色完成（" + ((color == null || color.isBlank()) ? "white" : color) + "）");
        }
        // 其余 image → text 工具（OCR 识别等）保持原行为
        return ocrService.recognizeText(toMultipartFile(input, fileNameOf(input)));
    }

    private String storeImageResult(com.example.aitools.dto.SegmentResult r, String what) {
        com.example.aitools.dto.FileUploadResponse up = fileStorageService.store(
                r.getImageBytes(), "result.png", "image/png", "ai-bg");
        return what + "，结果文件：" + up.getFileUrl()
                + "\n文件卡已推给用户，回答里不要贴链接。";
    }

    private byte[] bytesOf(String input) {
        try {
            return toMultipartFile(input, fileNameOf(input)).getBytes();
        } catch (java.io.IOException e) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "读取图片失败，请重新上传");
        }
    }

    private String truncateForHistory(String input) {
        if (input == null) {
            return null;
        }
        int max = com.example.aitools.common.Constants.AI_INPUT_MAX_LENGTH;
        return input.length() <= max ? input : input.substring(0, max);
    }

    /**
     * 流式执行节点（单文件）：与 {@link #execute} 语义一致，但仅处理 1 个输入，
     * 且对文本类节点使用流式 AI 调用，逐 chunk 回调，便于上层实时推送给前端。
     * <p>
     * 说明：非文本节点（audio/document/image）没有流式接口，一次性拿到结果后
     * 作为单个 chunk 回调一次，行为对上层一致。
     *
     * @param toolCode 工具编码
     * @param input    单个输入（文本内容 或 文件路径/URL）
     * @param params   节点参数
     * @param onChunk  文本片段回调（可为 null；非文本节点只会被调用一次，或零次）
     * @return 该输入的完整输出
     */
    public String executeStreaming(String toolCode, String input, Map<String, String> params,
                                   java.util.function.Consumer<String> onChunk) {
        if (input == null || input.isBlank()) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点缺少输入内容，请检查上游节点配置");
        }
        AiTool tool = findByCode(toolCode);
        String inputType = firstInputType(tool.getInputType());

        // 文本节点：走流式 AI 调用，逐 chunk 回调
        if ("text".equals(inputType)) {
            String result = aiTextStreaming(toolCode, input, params, onChunk);
            log.info("[workflow-node] toolCode={} inputType=text 流式完成 outLen={}", toolCode,
                    result == null ? 0 : result.length());
            return result;
        }

        // 非文本节点：无流式接口，一次性执行后回调一次（保证上层收到内容）
        String out = executeOne(toolCode, inputType, input, params);
        if (onChunk != null && out != null && !out.isEmpty()) {
            onChunk.accept(out);
        }
        log.info("[workflow-node] toolCode={} inputType={} 一次性完成 outLen={}", toolCode, inputType,
                out == null ? 0 : out.length());
        return out;
    }

    /**
     * 文本节点流式版本：AI 调用改为 chatStream，逐 chunk 回调。
     * <p>提示词解析逻辑与 {@link #aiText} 完全一致，避免两处漂移。
     */
    private String aiTextStreaming(String toolCode, String content, Map<String, String> params,
                                   java.util.function.Consumer<String> onChunk) {
        Map<String, String> p = params == null ? Map.of() : params;
        String formatPrompt = resolveNodePrompt(
                p.get("promptFormat"), parseLong(p.get("promptIdFormat")), "format", toolCode);
        String generatePrompt = resolveNodePrompt(
                p.get("promptGenerate"), parseLong(p.get("promptIdGenerate")), "generate", toolCode);
        if (isBlank(formatPrompt)) {
            throw new BusinessException(ResultCode.PROMPT_INVALID.getCode(), "节点的格式提示词无效或已被删除，请重新选择");
        }
        if (isBlank(generatePrompt)) {
            throw new BusinessException(ResultCode.PROMPT_INVALID.getCode(), "节点的生成提示词无效或已被删除，请重新选择");
        }
        String userPrompt = generatePrompt + "\n\n原文：\n" + content;
        StringBuilder sb = new StringBuilder();
        aiClient.chatStream(formatPrompt, userPrompt, chunk -> {
            sb.append(chunk);
            if (onChunk != null) onChunk.accept(chunk);
        });
        return sb.toString();
    }

    /** 逐项执行：按该工具支持的输入类型分派到能力层 */
    private String executeOne(String toolCode, String inputType, String input, Map<String, String> params) {
        if (input == null || input.isBlank()) {
            return "";
        }
        switch (inputType == null ? "" : inputType) {
            case "audio":
                return transcribeService.transcribe(toMultipartFile(input, "audio.mp3")).getText();
            case "document":
            case "file": {
                // 上游节点产物是正文（不是路径/URL）时，不能再当文件解析：
                //   1) 当路径判断会报「文件不存在」；2) 写成临时 .txt 再 parse 只是把原文回吐，工具根本没跑。
                // 这类节点（重点提取/周报生成等）本质是「吃文本的加工工具」，直接走 AI 文本加工。
                boolean isFileInput = input.startsWith("data:") || input.startsWith("http://")
                        || input.startsWith("https://") || new java.io.File(input).isFile();
                if (!isFileInput) {
                    return aiText(toolCode, input, params);
                }
                return documentParser.parse(toMultipartFile(input, fileNameOf(input)));
            }
            case "image":
                return runImageNode(toolCode, input, params);
            case "text":
                return aiText(toolCode, input, params);
            case "none":
                throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "该工具不能作为工作流节点执行");
            default:
                throw new BusinessException(ResultCode.WORKFLOW_INVALID.getCode(), "不支持的节点输入类型");
        }
    }

    /**
     * 文本加工：走 AI（复用公共提示词解析，与工具入口同一套逻辑）。
     * <p>
     * <b>为什么暴露成 public</b>：智能体拿到一段文字后要调用某个文本加工工具
     * （如「重点提取」）时走这里 —— 提示词解析（用户选的 → 工具系统默认）只此一份实现，
     * 智能体另写一份必然与工具页的行为漂移。
     *
     * @param toolCode 工具编码（用于回退该工具的系统默认提示词）
     * @param content  待加工的正文
     * @param params  节点参数（promptFormat / promptGenerate / promptId 等），可为 null
     * @return AI 加工后的文本
     */
    public String processText(String toolCode, String content, Map<String, String> params) {
        return aiText(toolCode, content, params);
    }

    /**
     * 文本节点：走 AI（复用公共提示词解析，与工具入口同一套逻辑）
     */
    private String aiText(String toolCode, String content, Map<String, String> params) {
        Map<String, String> p = params == null ? Map.of() : params;

        // 提示词来源三选一（优先级从高到低）：
        //   1) 直接文本（兼容旧数据 / 工具入口直接传文本）
        //   2) 选中的系统/用户提示词（只存 id，跟随提示词更新）
        //   3) 该工具的系统默认提示词（用户未配置时）
        // 注意：若用户「选了具体提示词(id)」但该提示词已被删除 → 置空并报错，不静默回退，
        //       避免用户以为自己在用某条提示词、实际却跑的是默认。
        String formatPrompt = resolveNodePrompt(
                p.get("promptFormat"), parseLong(p.get("promptIdFormat")), "format", toolCode);
        String generatePrompt = resolveNodePrompt(
                p.get("promptGenerate"), parseLong(p.get("promptIdGenerate")), "generate", toolCode);

        if (isBlank(formatPrompt)) {
            throw new BusinessException(ResultCode.PROMPT_INVALID.getCode(), "节点的格式提示词无效或已被删除，请重新选择");
        }
        if (isBlank(generatePrompt)) {
            throw new BusinessException(ResultCode.PROMPT_INVALID.getCode(), "节点的生成提示词无效或已被删除，请重新选择");
        }
        String userPrompt = generatePrompt + "\n\n原文：\n" + content;
        return aiClient.chat(formatPrompt, userPrompt);
    }

    /**
     * 解析节点提示词。
     *
     * @param userProvided 直接填写的提示词文本（可空）
     * @param promptId     选中的提示词 id（可空）；非空但查不到 → 返回 null，由调用方报错
     * @param promptUse    format / generate
     * @param toolCode     工具编码（用于回退系统默认）
     * @return 提示词内容；无法解析时返回 null
     */
    private String resolveNodePrompt(String userProvided, Long promptId, String promptUse, String toolCode) {
        // 1) 直接文本优先
        if (userProvided != null && !userProvided.isBlank()) {
            return userProvided.trim();
        }
        // 2) 选了具体提示词：按 id 取，用途需匹配；查不到/异常 → 置空（不静默回退）
        if (promptId != null) {
            try {
                com.example.aitools.entity.AiPrompt selected = aiPromptTemplateService.getById(promptId);
                if (selected != null && promptUse.equals(selected.getPromptUse())) {
                    return selected.getPromptContent();
                }
            } catch (Exception e) {
                log.warn("[workflow-node] 提示词不可用 promptId={} use={}: {}", promptId, promptUse, e.getMessage(), e);
            }
            return null;
        }
        // 3) 未配置：回退该系统默认提示词
        com.example.aitools.entity.AiPrompt def = aiPromptTemplateService.getDefaultByUse(toolCode, promptUse);
        return def == null ? null : def.getPromptContent();
    }

    /**
     * 文件标识 → MultipartFile。
     * <p>
     * 说明：当前 FileStorageService 只提供 store（无读回），工作流采用「运行时上传」方案，
     * 因此输入直接是上传文件的本地路径或 data URL（H5），此处统一包装成内存版 MultipartFile。
     * 预留：后续如需支持"历史文件复用"，在此处改为从存储服务读回。
     * <p>
     * <b>为什么是 public</b>：智能体（agent）要复用同一套「本地路径 / data URL / http URL → 字节」
     * 的处理，不能另写一份（两处一旦口径不同，文件类工具就会时好时坏）。
     */
    public org.springframework.web.multipart.MultipartFile toMultipartFile(String pathOrDataUrl, String fallbackName) {
        if (pathOrDataUrl == null || pathOrDataUrl.isBlank()) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入为空，请重新上传");
        }
        try {
            // 1) data URL（data:application/pdf;base64,xxxx）→ 解码
            if (pathOrDataUrl.startsWith("data:")) {
                int comma = pathOrDataUrl.indexOf(',');
                if (comma < 0) throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入数据格式非法");
                String meta = pathOrDataUrl.substring(5, comma);
                byte[] bytes = java.util.Base64.getDecoder().decode(pathOrDataUrl.substring(comma + 1));
                if (bytes.length > Constants.BATCH_SINGLE_FILE_MAX_SIZE) {
                    throw new BusinessException(ResultCode.FILE_TOO_LARGE.getCode(),
                            Constants.fileSizeLimitMessage("节点输入文件", Constants.BATCH_SINGLE_FILE_MAX_SIZE));
                }
                String name = meta.contains("/") ? meta.substring(meta.indexOf('/') + 1).split(";")[0] : fallbackName;
                return payloadToMultipart(BatchFilePayload.ofBytes(bytes, name));
            }
            // 2) HTTP(S) URL（本站上传地址 / COS 签名地址）→ 下载字节
            if (pathOrDataUrl.startsWith("http://") || pathOrDataUrl.startsWith("https://")) {
                assertTrustedHttpUrl(pathOrDataUrl);
                byte[] bytes = downloadBytes(pathOrDataUrl);
                if (bytes.length == 0) {
                    throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件为空，请重新上传");
                }
                return payloadToMultipart(BatchFilePayload.ofBytes(bytes, fileNameOf(pathOrDataUrl)));
            }
            // 3) 本站上传目录的相对地址（本地存储模式：/uploads/file/1/x.pdf）
            if (pathOrDataUrl.startsWith("/uploads/")) {
                return readUploadedFile(pathOrDataUrl);
            }
            // 4) 其余一律拒绝：输入来自用户请求，直接当本地路径读就是「任意文件读取」
            log.warn("拒绝本地路径形式的节点输入: {}", pathOrDataUrl);
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(),
                    "节点输入必须是已上传文件的地址，不接受本地路径");
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // 脱敏：NoSuchFileException 等 message 含服务器绝对路径，只进日志
            log.error("读取节点输入文件失败", e);
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "读取节点输入文件失败，请重新上传");
        }
    }

    /**
     * 校验下载地址可信：只允许本站 {@code /uploads/} 路径或腾讯云 COS 域名，
     * 并显式拦截云元数据/链路本地地址（SSRF）。
     */
    private static void assertTrustedHttpUrl(String url) {
        java.net.URI uri;
        try {
            uri = java.net.URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件地址非法");
        }
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入只支持 http(s) 地址");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件地址非法");
        }
        String h = host.toLowerCase(java.util.Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();
        boolean ownUpload = path.startsWith("/uploads/");
        boolean objectStorage = h.endsWith(".myqcloud.com");
        if (!ownUpload && !objectStorage) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(),
                    "节点输入只允许本站上传文件或对象存储地址");
        }
        // 云元数据 / 链路本地：即便路径伪装成 /uploads/ 也一律拒绝
        if (h.equals("169.254.169.254") || h.startsWith("169.254.")
                || h.equals("0.0.0.0") || h.equals("metadata.google.internal")) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(),
                    "节点输入文件地址不受信任");
        }
    }

    /** 读取本站上传目录下的文件（归一化后必须仍在 uploadDir 内，防目录穿越） */
    private org.springframework.web.multipart.MultipartFile readUploadedFile(String urlPath) throws java.io.IOException {
        String key = urlPath.substring("/uploads/".length());
        if (key.isBlank() || key.contains("..") || key.indexOf('\\') >= 0) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件地址非法");
        }
        java.nio.file.Path root = java.nio.file.Paths.get(fileConfig.getUploadDir())
                .toAbsolutePath().normalize();
        java.nio.file.Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件地址非法");
        }
        if (!java.nio.file.Files.isRegularFile(target)) {
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件不存在，请重新上传");
        }
        if (java.nio.file.Files.size(target) > Constants.BATCH_SINGLE_FILE_MAX_SIZE) {
            throw new BusinessException(ResultCode.FILE_TOO_LARGE.getCode(),
                    Constants.fileSizeLimitMessage("节点输入文件", Constants.BATCH_SINGLE_FILE_MAX_SIZE));
        }
        return payloadToMultipart(BatchFilePayload.ofBytes(
                java.nio.file.Files.readAllBytes(target), target.getFileName().toString()));
    }

    /** 下载 http(s) 资源字节（COS 签名 URL 等），失败抛业务异常 */
    private byte[] downloadBytes(String url) {
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(30_000);
            // 不跟随重定向：否则白名单校验过的地址可被 30x 带到任意目标（SSRF 绕过）
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new BusinessException(ResultCode.FILE_NOT_FOUND.getCode(), "节点输入文件下载失败，可能链接已过期，请重新上传");
            }
            try (java.io.InputStream in = conn.getInputStream();
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    // 边读边限：不能先整包读进内存再校验（大文件/无限流会打爆堆）
                    if (total > Constants.BATCH_SINGLE_FILE_MAX_SIZE) {
                        throw new BusinessException(ResultCode.FILE_TOO_LARGE.getCode(),
                                Constants.fileSizeLimitMessage("节点输入文件", Constants.BATCH_SINGLE_FILE_MAX_SIZE));
                    }
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            // 脱敏：HttpURLConnection 异常 message 含完整 COS 签名 URL（含签名参数），只进日志
            log.error("节点输入文件下载失败", e);
            throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点输入文件下载失败，可能链接已过期，请重新上传");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** 复用 BatchFilePayload 已有的内存版 MultipartFile 适配（避免重复实现） */

    private org.springframework.web.multipart.MultipartFile payloadToMultipart(BatchFilePayload payload) {
        return payload.toMultipartFile();
    }

    private String fileNameOf(String path) {
        if (path == null) return "file";
        String p = path;
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        int slash = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
        return slash >= 0 && slash < p.length() - 1 ? p.substring(slash + 1) : "file";
    }

    private AiTool findByCode(String toolCode) {
        LambdaQueryWrapper<AiTool> w = new LambdaQueryWrapper<>();
        w.eq(AiTool::getToolCode, toolCode).last("LIMIT 1");
        AiTool tool = aiToolMapper.selectOne(w);
        if (tool == null) {
            throw new BusinessException(ResultCode.WORKFLOW_INVALID.getCode(), "节点引用的工具不存在，请重新选择工具");
        }
        return tool;
    }

    /** 取工具输入类型集合中的第一个（工作流节点按首个类型分派执行） */
    private String firstInputType(String inputTypes) {
        if (inputTypes == null || inputTypes.isBlank()) return null;
        return Arrays.stream(inputTypes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .findFirst()
                .orElse(null);
    }

    /** 供引擎做连线类型校验：上游输出类型能否被下游输入类型集合接住 */
    public boolean canConnect(String upstreamOutputType, String downstreamInputTypes) {
        return NodeIoTypeEnum.canConnect(upstreamOutputType, downstreamInputTypes);
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private Long parseLong(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
