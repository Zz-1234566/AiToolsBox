package com.example.aitools.agent;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.aitools.common.Constants;
import com.example.aitools.entity.AiTool;
import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.service.AiPromptTemplateService;
import com.example.aitools.service.OcrService;
import com.example.aitools.service.TranscribeService;
import com.example.aitools.service.document.DocumentParser;
import com.example.aitools.service.document.ZipArchiveService;
import com.example.aitools.service.document.OfficeToolsService;
import com.example.aitools.service.doc.DocStyle;
import com.example.aitools.service.doc.DocStylePresets;
import com.example.aitools.service.web.WebRateLimiter;
import com.example.aitools.service.web.WebSearchService;
import com.example.aitools.workflow.engine.NodeExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 智能体可用工具目录。
 *
 * <p><b>工具清单从 DB 生成</b>（{@code sys_aitools_tool}）——
 * 表里已经有 {@code description} + {@code input_type} + {@code output_type}，
 * 这三样拼起来就是 LLM 需要的工具说明表，**不必再维护一份代码里的注册表**。
 *
 * <p><b>但「怎么调」不能靠 input_type 猜</b>：工作流的 {@code NodeExecutor} 是
 * 按 {@code input_type} 单类型分派的，所以
 * {@code doc-keypoint-extract}（input_type=file）在工作流里**只解析文档、不做重点提取**。
 * 智能体要的是「解析 + 提取」，所以这里给每个工具显式声明一条**管线**：
 * <pre>
 *   doc-to-text           → [parse]
 *   doc-keypoint-extract  → [parse, process]
 *   work-summary          → [process]
 *   audio-transcribe      → [transcribe]
 *   ocr-recognize         → [ocr]
 * </pre>
 *
 * <p><b>排除规则</b>：
 * <ul>
 *   <li>{@code input_type=none} 的工具（番茄钟等纯交互）→ 不是「输入→产出」型，不适合当工具</li>
 *   <li>{@code output_type} 含 image 的工具（抠图/压缩/二维码）→ 产物是文件不是文本，
 *       喂不回上下文；这类工具本来就有独立页面</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentToolCatalog {

    /** 管线步骤：解析文件（PDF/Word/TXT → 文本） */
    public static final String STEP_PARSE = "parse";
    /** 管线步骤：音频转写 */
    public static final String STEP_TRANSCRIBE = "transcribe";
    /** 管线步骤：图片 OCR */
    public static final String STEP_OCR = "ocr";
    /** 管线步骤：文本加工（走 AI + 该工具的 format/generate 提示词） */
    public static final String STEP_PROCESS = "process";
    /** 管线步骤：图片理解（走多模态模型，把图片真正喂给模型看） */
    public static final String STEP_VISION = "vision";

    /** 内置工具编码：图片理解（不入库，避免出现在工具页） */
    public static final String TOOL_IMAGE_UNDERSTAND = "image-understand";
    /** 内置工具编码：图片背景去除（DB 里该工具 input_type 为空，不会自动进目录） */
    public static final String TOOL_BG_REMOVER = "image-bg-remover";
    /** 内置工具：文件格式转换（本地转换服务） */
    public static final String TOOL_FILE_CONVERT = "file-convert";
    /** 内置工具：读取技能完整流程 */
    public static final String TOOL_READ_SKILL = "read-skill";
    /** 内置工具：联网搜索（Tavily） */
    public static final String TOOL_WEB_SEARCH = "web-search";
    /** 内置工具：读取网页正文（Tavily Extract） */
    public static final String TOOL_WEB_READ = "web-read";
    /** 内置工具：查看压缩包清单（不解正文） */
    public static final String TOOL_ZIP_LIST = "zip-list";
    /** 内置工具：读取压缩包内指定条目正文 */
    public static final String TOOL_ZIP_READ = "zip-read";
    /** 办公工具认识的参数名（多一个都不行，未知参数必须报错） */
    public static final java.util.Set<String> OFFICE_TOOL_ARGS = java.util.Set.of(
            "file", "fileName", "files", "ranges", "pages", "edits", "cells", "ops", "dpi",
            "hideFile", "deleteFrom", "deleteTo", "cleanupPageNumbers");

    /** 内置：docx 结构大纲 */
    public static final String TOOL_DOC_OUTLINE = "doc-outline";
    /** 内置：docx 按段落改文本 */
    public static final String TOOL_DOC_EDIT = "doc-edit";
    /** 内置：PDF 合并 */
    public static final String TOOL_PDF_MERGE = "pdf-merge";
    /** 内置：PDF 拆分（打包 zip） */
    public static final String TOOL_PDF_SPLIT = "pdf-split";
    /** 内置：PDF 转图片 */
    public static final String TOOL_PDF_TO_IMAGE = "pdf-to-image";
    /** 内置：读取 Excel */
    public static final String TOOL_XLSX_READ = "xlsx-read";
    /** 内置：写入 Excel（按坐标改值） */
    public static final String TOOL_XLSX_WRITE = "xlsx-write";
    /** 内置工具：Markdown 渲染成 docx */
    public static final String TOOL_DOC_RENDER = "doc-render";
    /** 内置工具：受控 JSON 渲染成原生 pptx（版式配方渲染器） */
    public static final String TOOL_PPTX_BUILD = "pptx-build";

    private final AiToolMapper aiToolMapper;
    private final AiPromptTemplateService promptTemplateService;
    private final NodeExecutor nodeExecutor;
    private final DocumentParser documentParser;
    private final ZipArchiveService zipArchiveService;
    private final OfficeToolsService officeToolsService;
    private final TranscribeService transcribeService;
    private final OcrService ocrService;
    private final com.example.aitools.service.HistoryService historyService;
    private final com.example.aitools.ai.AiVisionClient aiVisionClient;
    private final com.example.aitools.service.SegmentationService segmentationService;
    private final com.example.aitools.service.FileStorageService fileStorageService;
    private final com.example.aitools.service.convert.FileConvertService fileConvertService;
    private final com.example.aitools.agent.skill.SkillRegistry skillRegistry;
    private final WebSearchService webSearchService;
    private final WebRateLimiter webRateLimiter;
    private final com.example.aitools.service.doc.Md2DocxService md2DocxService;
    private final com.example.aitools.service.ppt.PptxRecipeService pptxRecipeService;

    /**
     * 智能体可用工具。
     */
    public static final class AgentTool {
        /** 工具 ID（写历史时用） */
        private final Long toolId;
        /** 工具编码 */
        private final String code;
        /** 工具名 */
        private final String name;
        /** 工具说明（来自 DB 的 description，喂给 LLM） */
        private final String description;
        /** 首个输入类型（text / file / audio / image） */
        private final String inputType;
        /** 输出类型 */
        private final String outputType;
        /** 执行管线 */
        private final List<String> pipeline;

        AgentTool(Long toolId, String code, String name, String description,
                  String inputType, String outputType, List<String> pipeline) {
            this.toolId = toolId;
            this.code = code;
            this.name = name;
            this.description = description;
            this.inputType = inputType;
            this.outputType = outputType;
            this.pipeline = pipeline;
        }

        public Long getToolId() {
            return toolId;
        }

        public String getCode() {
            return code;
        }

        public String getName() {
            return name;
        }

        public String getDescription() {
            return description;
        }

        public String getInputType() {
            return inputType;
        }

        public String getOutputType() {
            return outputType;
        }

        public List<String> getPipeline() {
            return pipeline;
        }

        /** 是否需要模型提供「文件」参数 */
        public boolean needsFile() {
            return "file".equals(inputType) || "document".equals(inputType)
                    || "audio".equals(inputType) || "image".equals(inputType);
        }
    }

    /**
     * 列出所有可用的智能体工具。
     */
    public List<AgentTool> listTools() {
        LambdaQueryWrapper<AiTool> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(AiTool::getStatus, 1)
                .eq(AiTool::getDr, Constants.DR_NORMAL)
                .isNotNull(AiTool::getInputType)
                .ne(AiTool::getInputType, "")
                .orderByAsc(AiTool::getSortNo);
        List<AgentTool> tools = new ArrayList<>();
        for (AiTool t : aiToolMapper.selectList(wrapper)) {
            AgentTool tool = toAgentTool(t);
            if (tool != null) {
                tools.add(tool);
            }
        }
        // 内置工具：图片理解（走多模态模型）。不写 DB，避免出现在工具页/工作流里
        tools.add(builtinVisionTool());
        tools.add(builtinBgRemoverTool());
        tools.add(builtinFileConvertTool());
        tools.add(builtinReadSkillTool());
        if (webSearchService.isEnabled()) {
            tools.add(builtinWebSearchTool());
            tools.add(builtinWebReadTool());
        }
        tools.add(builtinZipListTool());
        tools.add(builtinZipReadTool());
        tools.add(builtinOfficeTool(TOOL_DOC_OUTLINE, "查看 Word 结构",
                "读取 docx 的段落序号与表格结构，改文档前先看它。args: {\"file\":\"file_1\"}", "file"));
        tools.add(builtinOfficeTool(TOOL_DOC_EDIT, "修改 Word 段落",
                "按段落序号替换文字、删除段落范围或清理页码。args: {\"file\":\"file_1\","
                        + "\"edits\":[{\"index\":3,\"text\":\"新内容\"}],"
                        + "\"deleteFrom\":10,\"deleteTo\":20,\"cleanupPageNumbers\":true}", "file"));
        tools.add(builtinOfficeTool(TOOL_PDF_MERGE, "合并 PDF",
                "把多个 PDF 合成一个。args: {\"files\":[\"file_1\",\"file_2\"]}", "file"));
        tools.add(builtinOfficeTool(TOOL_PDF_SPLIT, "拆分 PDF",
                "按页码范围拆分并打包成 zip。args: {\"file\":\"file_1\",\"ranges\":\"1-3,5\"}", "file"));
        tools.add(builtinOfficeTool(TOOL_PDF_TO_IMAGE, "PDF 转图片",
                "把指定页渲染成 PNG。args: {\"file\":\"file_1\",\"pages\":\"1-3\"}", "file"));
        tools.add(builtinOfficeTool(TOOL_XLSX_READ, "读取 Excel",
                "逐表逐行读取表格内容。args: {\"file\":\"file_1\"}", "file"));
        tools.add(builtinOfficeTool(TOOL_XLSX_WRITE, "写入 Excel",
                "按坐标改单元格并返回新 xlsx。args: {\"file\":\"file_1\",\"cells\":[[0,1,2,\"值\"]]}", "file"));
        tools.add(builtinDocRenderTool());
        tools.add(builtinPptxBuildTool());
        log.info("[agent] 可用工具 {} 个：{}", tools.size(),
                tools.stream().map(AgentTool::getCode).toList());
        return tools;
    }

    /**
     * 按编码取工具；不存在或不可用返回 null。
     */
    public AgentTool find(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        if (TOOL_IMAGE_UNDERSTAND.equals(code.trim())) {
            return builtinVisionTool();
        }
        if (TOOL_BG_REMOVER.equals(code.trim())) {
            return builtinBgRemoverTool();
        }
        if (TOOL_FILE_CONVERT.equals(code.trim())) {
            return builtinFileConvertTool();
        }
        if (TOOL_READ_SKILL.equals(code.trim())) {
            return builtinReadSkillTool();
        }
        if (TOOL_WEB_SEARCH.equals(code.trim())) {
            return webSearchService.isEnabled() ? builtinWebSearchTool() : null;
        }
        if (TOOL_WEB_READ.equals(code.trim())) {
            return webSearchService.isEnabled() ? builtinWebReadTool() : null;
        }
        if (TOOL_ZIP_LIST.equals(code.trim())) {
            return builtinZipListTool();
        }
        if (TOOL_ZIP_READ.equals(code.trim())) {
            return builtinZipReadTool();
        }
        for (String c : new String[]{TOOL_DOC_OUTLINE, TOOL_DOC_EDIT, TOOL_PDF_MERGE,
                TOOL_PDF_SPLIT, TOOL_PDF_TO_IMAGE, TOOL_XLSX_READ, TOOL_XLSX_WRITE}) {
            if (c.equals(code.trim())) {
                return findBuiltinOfficeTool(c);
            }
        }
        if (TOOL_DOC_RENDER.equals(code.trim())) {
            return builtinDocRenderTool();
        }
        if (TOOL_PPTX_BUILD.equals(code.trim())) {
            return builtinPptxBuildTool();
        }
        AiTool t = aiToolMapper.selectOne(new LambdaQueryWrapper<AiTool>()
                .eq(AiTool::getToolCode, code.trim())
                .eq(AiTool::getStatus, 1)
                .eq(AiTool::getDr, Constants.DR_NORMAL)
                .last("LIMIT 1"));
        return t == null ? null : toAgentTool(t);
    }

    /**
     * DB 行 → 智能体工具（含管线解析）。
     * <p>返回 null 表示该工具不适合当智能体工具（被排除规则过滤掉）。
     */
    private AgentTool toAgentTool(AiTool t) {
        String inputType = firstInputType(t.getInputType());
        if (inputType == null || "none".equals(inputType)) {
            // 纯交互工具（番茄钟等）不是「输入→产出」型
            return null;
        }
        String outputType = t.getOutputType();
        // 图片产物工具（抠图/证件照换底）现在也开放给智能体：
        // 产物落 COS，文本说明进上下文，URL 通过 [图片] 帧给前端展示
        List<String> pipeline = new ArrayList<>();
        switch (inputType) {
            case "audio":
                pipeline.add(STEP_TRANSCRIBE);
                break;
            case "image":
                pipeline.add(STEP_OCR);
                break;
            case "file":
            case "document":
                pipeline.add(STEP_PARSE);
                break;
            default:
                break;
        }
        if (hasProcessingPrompts(t.getToolCode())) {
            pipeline.add(STEP_PROCESS);
        }
        return new AgentTool(t.getId(), t.getToolCode(), t.getToolName(), t.getDescription(),
                inputType, outputType, pipeline);
    }

    /**
     * 该工具是否有「format + generate」两条系统提示词。
     * <p>
     * <b>两条都要有</b>才算可加工：{@code NodeExecutor#aiText} 缺任一条都会直接报错。
     */
    private boolean hasProcessingPrompts(String toolCode) {
        try {
            return promptTemplateService.getDefaultByUse(toolCode, "format") != null
                    && promptTemplateService.getDefaultByUse(toolCode, "generate") != null;
        } catch (Exception e) {
            log.warn("[agent] 查询工具提示词失败 tool={}", toolCode, e);
            return false;
        }
    }

    /**
     * 执行工具（并写一条工具历史，来源 = 智能体）。
     *
     * @param tool   工具
     * @param input  输入：文本类工具传文本；文件/音频/图片类工具传**文件标识**
     *               （本地路径 / data URL / http URL，由 {@code NodeExecutor#toMultipartFile} 统一处理）
     * @param params 节点参数（初版传空，提示词走工具的系统默认）
     * @param userId 发起用户（写历史用；null 则不写历史）
     * @param runId  本次智能体运行 ID（写历史用，可为 null）
     * @return 工具输出（文本）
     */
    public ToolResult invoke(AgentTool tool, String input, Map<String, String> params,
                             Long userId, String runId) {
        if (tool == null) {
            throw new IllegalArgumentException("工具不存在");
        }
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("工具输入为空");
        }
        if (TOOL_WEB_SEARCH.equals(tool.getCode()) || TOOL_WEB_READ.equals(tool.getCode())) {
            WebRateLimiter.Decision decision = webRateLimiter.acquire(userId, runId, tool.getCode());
            if (!decision.allowed()) {
                return ToolResult.failure("WEB_RATE_LIMITED", decision.message());
            }
        }
        // 工具历史是旁路记账：写失败只告警，绝不能把成功的工具判成失败
        Long historyId = startHistory(tool, input, userId, runId);
        long start = System.currentTimeMillis();
        try {
            // 读取技能：返回正文给模型
            if (TOOL_READ_SKILL.equals(tool.getCode())) {
                // 参数名两套都收：提示词曾写 {"text":...}，历史调用也用过 {"skill":...}
                String name = params == null ? null : params.get("skill");
                if (name == null || name.isBlank()) {
                    name = params == null ? null : params.get("text");
                }
                var sk = skillRegistry.get(name, userId);
                if (sk != null) {
                    skillRegistry.markUsed(name);
                }
                String text = sk == null ? ("技能不存在：" + name + "（可用："
                        + String.join("、", skillRegistry.all().stream().map(x -> x.getName()).toList()) + "）")
                        : sk.getBody();
                if (historyId != null) {
                    completeHistory(historyId, brief(text), start);
                }
                // 技能不存在 = 业务失败：交给上层按失败计数，不能靠字符串前缀判断
                return sk == null ? ToolResult.failure("SKILL_NOT_FOUND", text) : ToolResult.text(text);
            }
            // 联网搜索 / 网页正文
            if (TOOL_WEB_SEARCH.equals(tool.getCode()) || TOOL_WEB_READ.equals(tool.getCode())) {
                String out = TOOL_WEB_SEARCH.equals(tool.getCode())
                        ? webSearchService.search(input)
                        : webSearchService.read(input);
                if (historyId != null) {
                    completeHistory(historyId, brief(out), start);
                }
                return ToolResult.text(out);
            }
            // 压缩包：先清单，再按需读条目（不解成正文，避免整包塞进上下文）
            if (TOOL_ZIP_LIST.equals(tool.getCode()) || TOOL_ZIP_READ.equals(tool.getCode())) {
                String out = runZipTool(tool, input, params);
                if (historyId != null) {
                    completeHistory(historyId, brief(out), start);
                }
                return ToolResult.text(out);
            }
            // 办公技能工具：docx / pdf / xlsx（纯本地，不调 AI）
            if (isOfficeTool(tool.getCode())) {
                ToolResult r = runOfficeTool(tool, input, params);
                if (historyId != null) {
                    completeHistory(historyId, brief(r.getText()), start);
                }
                return r;
            }
            // 渲染 PPT：受控 JSON → 原生 pptx → COS
            if (TOOL_PPTX_BUILD.equals(tool.getCode())) {
                ToolResult r = runPptxBuild(input, params);
                if (historyId != null) {
                    completeHistory(historyId, brief(r.getText()), start);
                }
                return r;
            }
            // 渲染文档：Markdown → docx → COS
            if (TOOL_DOC_RENDER.equals(tool.getCode())) {
                ToolResult r = runDocRender(input, params);
                if (historyId != null) {
                    completeHistory(historyId, brief(r.getText()), start);
                }
                return r;
            }
            // 文件转换工具：附件字节 → 转换服务 → 新文件落 COS
            if (TOOL_FILE_CONVERT.equals(tool.getCode())) {
                ToolResult fileResult = runFileConvertTool(tool, input, params);
                if (historyId != null) {
                    completeHistory(historyId, fileResult.getText(), start);
                }
                return fileResult;
            }
            // 图片产物工具：走独立管线（分割 → 落 COS），返回带 URL 的结果
            if (isImageOutput(tool)) {
                ToolResult imageResult = runImageTool(tool, input, params);
                if (historyId != null) {
                    completeHistory(historyId, imageResult.getText(), start);
                }
                return imageResult;
            }
            String content = input;
            for (String step : tool.getPipeline()) {
                content = runStep(tool, step, content, params);
            }
            if (historyId != null) {
                completeHistory(historyId, content, start);
            }
            return ToolResult.text(content);
        } catch (Exception e) {
            // 历史失败态只是记账，写不进去也不能盖住工具本身的异常
            failHistory(historyId, e.getMessage());
            throw e;
        }
    }

    /**
     * 工具历史开始记账。
     * <p>
     * <b>为什么单独包一层</b>：历史表只是旁路审计，写失败（DB 抖动 / 字段超长）不能把
     * 一个已经成功的工具判成失败 —— 那会让模型重复调用、重复消耗，用户还会看到「失败」。
     */
    private Long startHistory(AgentTool tool, String input, Long userId, String runId) {
        if (userId == null || tool.getToolId() == null) {
            return null;
        }
        try {
            return historyService.createAgentToolHistory(userId, tool.getToolId(), null,
                    tool.getCode(), brief(input), runId, tool.getName());
        } catch (Exception e) {
            log.warn("[agent] 工具历史创建失败（不影响工具执行）tool={}", tool.getCode(), e);
            return null;
        }
    }

    /** 工具历史完成：失败只告警 */
    private void completeHistory(Long historyId, String output, long start) {
        if (historyId == null) {
            return;
        }
        try {
            historyService.completeHistory(historyId, output, (int) (System.currentTimeMillis() - start));
        } catch (Exception e) {
            log.warn("[agent] 工具历史完成失败（不影响工具结果）historyId={}", historyId, e);
        }
    }

    /** 工具历史失败态：失败只告警 */
    private void failHistory(Long historyId, String errorMsg) {
        if (historyId == null) {
            return;
        }
        try {
            historyService.failHistory(historyId, errorMsg);
        } catch (Exception e) {
            log.warn("[agent] 工具历史失败态写入失败 historyId={}", historyId, e);
        }
    }

    /** 写历史时的输入摘要（长文本只留头，避免历史表膨胀） */
    private String brief(String input) {
        if (input == null) {
            return null;
        }
        String oneLine = input.replace("\r", " ").replace("\n", " ").trim();
        return oneLine.length() <= 200 ? oneLine : oneLine.substring(0, 200) + "…";
    }

    private String runStep(AgentTool tool, String step, String content, Map<String, String> params) {
        switch (step) {
            case STEP_PARSE:
                return documentParser.parse(nodeExecutor.toMultipartFile(content, "input"));
            case STEP_TRANSCRIBE:
                return transcribeService.transcribe(
                        nodeExecutor.toMultipartFile(content, "audio.mp3"), null).getText();
            case STEP_OCR:
                return ocrService.recognizeText(nodeExecutor.toMultipartFile(content, "input.png"));
            case STEP_PROCESS:
                return nodeExecutor.processText(tool.getCode(), content, params);
            case STEP_VISION: {
                String question = params == null ? null : params.get("question");
                if (question == null || question.isBlank()) {
                    question = "请详细描述这张图片的内容；如果有人物，说明其外貌、动作与所处场景。用中文回答。";
                }
                try {
                    byte[] bytes = nodeExecutor.toMultipartFile(content, "image.png").getBytes();
                    return aiVisionClient.chatImages(question, List.of(bytes), null);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("读取图片失败：" + e.getMessage(), e);
                }
            }
            default:
                throw new IllegalStateException("未知的工具管线步骤：" + step);
        }
    }

    /** 内置的图片背景去除工具（不入库；find 与 listTools 共用） */
    private AgentTool builtinBgRemoverTool() {
        return new AgentTool(null, TOOL_BG_REMOVER, "图片背景去除",
                "去掉图片背景并输出透明底 PNG（不要用于换底色，换底色用 id-photo-bg-change）",
                "image", "image", List.of());
    }

    /** 内置：读取技能正文（渐进式披露，避免一次性把所有流程塞进上下文） */
    private AgentTool builtinReadSkillTool() {
        return new AgentTool(null, TOOL_READ_SKILL, "读取技能",
                "按名称读取某个技能的完整流程与规范。写整份文档前必须先读对应技能。"
                        + "args: {\"skill\":\"doc-generate\"}",
                "text", "text", List.of());
    }

    /** 内置：联网搜索（返回标题/URL/摘要） */
    private AgentTool builtinWebSearchTool() {
        return new AgentTool(null, TOOL_WEB_SEARCH, "联网搜索",
                "搜索最新网页信息。args: {\"query\":\"搜索词\"}；返回标题、URL、摘要，最多 5 条。"
                        + "需要网页正文时，对结果里的 URL 再调用 web-read。",
                "text", "text", List.of());
    }

    /** 内置：读取网页正文（Tavily Extract） */
    private AgentTool builtinWebReadTool() {
        return new AgentTool(null, TOOL_WEB_READ, "读取网页",
                "提取网页正文。args: {\"url\":\"https://...\"}；只读取搜索结果或用户提供的 URL，"
                        + "返回 Markdown 正文（过长会截断）。",
                "text", "text", List.of());
    }

    /** 内置：查看压缩包清单（只给目录，不给正文） */
    private AgentTool builtinZipListTool() {
        return new AgentTool(null, TOOL_ZIP_LIST, "查看压缩包清单",
                "列出 ZIP 压缩包里的条目（序号 / 路径 / 类型 / 体量 / 首段摘要），不含正文。"
                        + "附件是 .zip 时先用它看结构，再决定读哪几个条目。args: {\"file\":\"file_1\"}",
                "file", "text", List.of());
    }

    /** 内置：读取压缩包内指定条目正文 */
    private AgentTool builtinZipReadTool() {
        return new AgentTool(null, TOOL_ZIP_READ, "读取压缩包内文件",
                "读取 ZIP 里指定条目的正文。args: {\"file\":\"file_1\",\"entries\":[\"1\",\"3\"]}，"
                        + "条目用清单里的序号或路径，一次最多 5 个；会回报还有多少条目没读。",
                "file", "text", List.of());
    }

    /** 压缩包工具执行：zip-list 给清单，zip-read 给指定条目正文 */
    private String runZipTool(AgentTool tool, String input, Map<String, String> params) {
        ZipArchiveService.Archive archive = zipArchiveService.open(nodeExecutor.toMultipartFile(input, "input.zip"));
        if (TOOL_ZIP_LIST.equals(tool.getCode())) {
            zipArchiveService.fillSummaries(archive, documentParser);
            return zipArchiveService.manifest(archive, params == null ? null : params.get("fileName"));
        }
        List<String> refs = new ArrayList<>();
        String raw = params == null ? null : params.get("entries");
        if (raw != null && !raw.isBlank()) {
            // 模型可能给 1 / "1" / ["1","2"] / 1,2 —— 统一洗成纯序号或路径
            String cleaned = raw.replaceAll("[\\[\\]\"']", "");
            for (String part : cleaned.split("[,，\\s]+")) {
                if (!part.isBlank()) {
                    refs.add(part.trim());
                }
            }
        }
        return zipArchiveService.readEntries(archive, refs, documentParser);
    }


    // ==================== 办公技能工具 ====================

    /** 生成一个内置办公工具（inputType 固定 file，输出 text 或 file） */
    private AgentTool builtinOfficeTool(String code, String name, String desc, String inputType) {
        boolean fileOut = !TOOL_DOC_OUTLINE.equals(code) && !TOOL_XLSX_READ.equals(code);
        return new AgentTool(null, code, name, desc, inputType, fileOut ? "file" : "text", List.of());
    }

    /** 按编码取内置办公工具（listTools 与 find 共用同一份定义） */
    private AgentTool findBuiltinOfficeTool(String code) {
        Map<String, String[]> defs = new java.util.LinkedHashMap<>();
        defs.put(TOOL_DOC_OUTLINE, new String[]{"查看 Word 结构",
                "读取 docx 的段落序号与表格结构，改文档前先看它。args: {\"file\":\"file_1\"}"});
        defs.put(TOOL_DOC_EDIT, new String[]{"修改 Word 段落",
                "按段落序号替换文字并返回新 docx。args: {\"file\":\"file_1\",\"edits\":[{\"index\":3,\"text\":\"新内容\"}]}"});
        defs.put(TOOL_PDF_MERGE, new String[]{"合并 PDF",
                "把多个 PDF 合成一个。args: {\"files\":[\"file_1\",\"file_2\"]}"});
        defs.put(TOOL_PDF_SPLIT, new String[]{"拆分 PDF",
                "按页码范围拆分并打包成 zip。args: {\"file\":\"file_1\",\"ranges\":\"1-3,5\"}"});
        defs.put(TOOL_PDF_TO_IMAGE, new String[]{"PDF 转图片",
                "把指定页渲染成 PNG。args: {\"file\":\"file_1\",\"pages\":\"1-3\"}"});
        defs.put(TOOL_XLSX_READ, new String[]{"读取 Excel", "逐表逐行读取表格内容。args: {\"file\":\"file_1\"}"});
        defs.put(TOOL_XLSX_WRITE, new String[]{"写入 Excel",
                "按坐标改单元格并返回新 xlsx。args: {\"file\":\"file_1\",\"cells\":[[0,1,2,\"值\"]]}"});
        String[] d = defs.get(code);
        return d == null ? null : builtinOfficeTool(code, d[0], d[1], "file");
    }

    /** 办公工具的参数白名单校验：未知参数直接抛错，附上可用参数名 */
    public void assertOfficeArgs(String code, java.util.Set<String> provided) {
        if (provided == null || provided.isEmpty()) {
            return;
        }
        java.util.List<String> unknown = new java.util.ArrayList<>();
        for (String k : provided) {
            if (!OFFICE_TOOL_ARGS.contains(k)) {
                unknown.add(k);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("参数 " + unknown + " 不属于 " + code
                    + "。可用参数只有：" + new java.util.TreeSet<>(OFFICE_TOOL_ARGS)
                    + "（不要自己造参数名）");
        }
    }

    public boolean isOfficeTool(String code) {
        return TOOL_DOC_OUTLINE.equals(code) || TOOL_DOC_EDIT.equals(code)
                || TOOL_PDF_MERGE.equals(code) || TOOL_PDF_SPLIT.equals(code)
                || TOOL_PDF_TO_IMAGE.equals(code) || TOOL_XLSX_READ.equals(code)
                || TOOL_XLSX_WRITE.equals(code);
    }

    /** 执行办公工具：产物落存储并回文件卡 */
    private ToolResult runOfficeTool(AgentTool tool, String input, Map<String, String> params) {
        try {
            byte[] data = nodeExecutor.toMultipartFile(input, "input.bin").getBytes();
            String code = tool.getCode();
            String fileName = params == null ? null : params.get("fileName");
            if (fileName == null || fileName.isBlank()) {
                fileName = "input";
            }
            String baseName = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;

            if (TOOL_DOC_OUTLINE.equals(code)) {
                return ToolResult.text(officeToolsService.docxOutline(data));
            }
            if (TOOL_XLSX_READ.equals(code)) {
                return ToolResult.text(officeToolsService.xlsxRead(data));
            }
            if (TOOL_DOC_EDIT.equals(code)) {
                List<Object[]> edits = parsePairs(params == null ? null : params.get("edits"), "index", "text");
                List<String> changed = new ArrayList<>();
                Integer deleteFrom = parseOptionalInt(params == null ? null : params.get("deleteFrom"));
                Integer deleteTo = parseOptionalInt(params == null ? null : params.get("deleteTo"));
                boolean cleanupPageNumbers = params != null
                        && "true".equalsIgnoreCase(params.get("cleanupPageNumbers"));
                byte[] out = officeToolsService.editDocx(data, edits, changed,
                        deleteFrom, deleteTo, cleanupPageNumbers);
                boolean hide = params != null && "true".equalsIgnoreCase(params.get("hideFile"));
                String verify = changed.isEmpty() ? "没有替换文字"
                        : "回读校验（改后重新解析这份新文件得到）：\n- " + String.join("\n- ", changed);
                return storeOne(out, baseName + "-已修改.docx", verify, hide);
            }
            if (TOOL_PDF_MERGE.equals(code)) {
                List<byte[]> pdfs = new ArrayList<>();
                pdfs.add(data);
                java.util.Set<String> seen = new java.util.HashSet<>();
                seen.add(sumOf(data));
                String more = params == null ? null : params.get("files");
                if (more != null) {
                    for (String ref : more.split("[,，]")) {
                        if (ref.isBlank()) {
                            continue;
                        }
                        byte[] extra = nodeExecutor.toMultipartFile(ref.trim(), "more.pdf").getBytes();
                        if (seen.add(sumOf(extra))) {
                            pdfs.add(extra);
                        }
                    }
                }
                if (pdfs.size() < 2) {
                    throw new IllegalStateException("只解析到 1 个文件，没有东西可合并。"
                            + "合并至少需要两份：input 用 file=file_1，其余放 files=[file_2,…]");
                }
                byte[] merged = officeToolsService.pdfMerge(pdfs);
                return storeOne(merged, baseName + "-合并.pdf",
                        "回读校验：合并了 " + pdfs.size() + " 份文件，结果是 "
                                + officeToolsService.pdfPages(merged) + " 页");
            }
            if (TOOL_PDF_SPLIT.equals(code)) {
                // 不传 ranges = 每页一个（服务层默认行为），这里不要塞默认值
                String ranges = params == null ? null : params.get("ranges");
                byte[] zip = officeToolsService.pdfSplit(data, ranges);
                return storeOne(zip, baseName + "-拆分.zip",
                        "回读校验：原文件 " + officeToolsService.pdfPages(data) + " 页，"
                                + "打包出 " + officeToolsService.zipEntries(zip) + " 个 PDF");
            }
            if (TOOL_PDF_TO_IMAGE.equals(code)) {
                String pages = params == null ? null : params.get("pages");
                float dpi = parseDpi(params == null ? null : params.get("dpi"));
                var images = officeToolsService.pdfToImages(data, pages, dpi);
                List<ToolResult.FileArtifact> files = new ArrayList<>();
                StringBuilder msg = new StringBuilder("已渲染 " + images.size() + " 页：");
                for (Object[] img : images) {
                    var up = fileStorageService.store((byte[]) img[1], (String) img[0], null, "file");
                    files.add(new ToolResult.FileArtifact(up.getFileUrl(), (String) img[0],
                            ((byte[]) img[1]).length));
                    msg.append("\n- ").append(img[0]);
                }
                msg.append("\n文件卡已推给用户，回答里不要贴链接。");
                return ToolResult.files(msg.toString(), files);
            }
            if (TOOL_XLSX_WRITE.equals(code)) {
                String opsJson = params == null ? null : params.get("ops");
                String cellsJson = params == null ? null : params.get("cells");
                List<String> written = new ArrayList<>();
                byte[] out;
                if (opsJson != null && !opsJson.isBlank()) {
                    out = officeToolsService.xlsxApply(data, parseOps(opsJson), written);
                } else {
                    out = officeToolsService.xlsxWrite(data, parseCells(cellsJson), written);
                }
                String proof = opsJson != null && !opsJson.isBlank() && written.isEmpty() ? ""
                        : officeToolsService.readCells(out, written);
                return storeOne(out, baseName + "-已填写.xlsx",
                        written.isEmpty() ? "注意：没有可回读的坐标" : "回读校验（改后重新读取这份新文件）：\n- " + proof.replace("\n", "\n- "));
            }
            throw new IllegalStateException("未知办公工具：" + code);
        } catch (Exception e) {
            throw new IllegalStateException(tool.getName() + "失败：" + e.getMessage(), e);
        }
    }

    /**
     * dpi 参数：夹在 72–300，非法/缺省按 150（与旧行为一致）。
     * <p>模型给了 dpi 却永远按 150 渲染，属于「参数静默落空」，必须真正生效。
     */
    static float parseDpi(String raw) {
        if (raw == null || raw.isBlank()) {
            return 150f;
        }
        try {
            float v = Float.parseFloat(raw.trim());
            if (v < 72f || v > 300f) {
                log.warn("[agent] dpi 超出 72–300，按 150 处理：{}", raw);
                return 150f;
            }
            return v;
        } catch (NumberFormatException e) {
            log.warn("[agent] dpi 不是数字，按 150 处理：{}", raw);
            return 150f;
        }
    }

    /** 内容指纹：用于合并去重（同一个附件被 file 和 files 同时传时只算一份） */
    private String sumOf(byte[] b) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(b);
            return java.util.HexFormat.of().formatHex(d);
        } catch (Exception e) {
            return String.valueOf(java.util.Arrays.hashCode(b));
        }
    }

    private ToolResult storeOne(byte[] bytes, String name) {
        return storeOne(bytes, name, null);
    }

    /** 存产物；verify 非空时把「回读校验」拼在文本里，模型据此回答，不能凭空说改好了 */
    private ToolResult storeOne(byte[] bytes, String name, String verify) {
        return storeOne(bytes, name, verify, false);
    }

    private ToolResult storeOne(byte[] bytes, String name, String verify, boolean hidden) {
        var up = fileStorageService.store(bytes, name, null, "file");
        String text = "已生成：" + name + "（" + bytes.length + " 字节）。"
                + (verify == null || verify.isBlank() ? "" : "\n" + verify)
                + (hidden ? "\n这是中间格式，不会生成下载卡。"
                : "\n文件卡已推给用户，回答里不要贴链接；上面的回读结果才是事实，不要自己推测。");
        ToolResult.FileArtifact artifact = new ToolResult.FileArtifact(up.getFileUrl(), name, bytes.length);
        artifact.setHidden(hidden);
        return ToolResult.files(text, List.of(artifact));
    }

    private Integer parseOptionalInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("参数必须是整数，收到：" + raw);
        }
    }

    /** edits 参数：[{"index":3,"text":"…"}] 或 [[3,"…"]] */
    private List<Object[]> parsePairs(String json, String keyA, String keyB) {
        List<Object[]> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
            for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                if (n.isArray() && n.size() >= 2) {
                    out.add(new Object[]{n.get(0).asInt(), n.get(1).asText("")});
                } else if (n.isObject()) {
                    out.add(new Object[]{n.path(keyA).asInt(), n.path(keyB).asText("")});
                }
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("edits 不是合法 JSON：[{\"index\":3,\"text\":\"...\"}]，收到：" + json);
        }
        for (Object[] pair : out) {
            if ((Integer) pair[0] < 0) {
                throw new IllegalArgumentException("edits 里的 index 不能为负：" + json);
            }
        }
        return out;
    }

    /** ops 参数：[{"op":"fill","header":"部门","row":1,"value":"技术部"}] 或 JSON 字符串 */
    @SuppressWarnings("unchecked")
    private List<java.util.Map<String, Object>> parseOps(String json) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(json, List.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("ops 不是合法 JSON 数组：" + e.getMessage());
        }
    }

    /** cells 参数：[[sheet,row,col,value], …] 或 [{"sheet":0,"row":1,"col":2,"value":"x"}] */
    private List<Object[]> parseCells(String json) {
        List<Object[]> out = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return out;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
            for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                if (n.isArray() && n.size() >= 4) {
                    out.add(new Object[]{n.get(0).asInt(), n.get(1).asInt(), n.get(2).asInt(), n.get(3).asText("")});
                } else if (n.isObject()) {
                    out.add(new Object[]{n.path("sheet").asInt(0), n.path("row").asInt(0),
                            n.path("col").asInt(0), n.path("value").asText("")});
                }
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("cells 不是合法 JSON：[[sheet,row,col,value],…]，收到：" + json);
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("cells 里没有可解析的单元格（每条要 4 个值：sheet,row,col,value），收到：" + json);
        }
        return out;
    }

    /** 内置：Markdown 渲染成 docx 并落 COS，返回可下载文件 */
    private AgentTool builtinDocRenderTool() {
        return new AgentTool(null, TOOL_DOC_RENDER, "渲染文档",
                "把整篇 Markdown 渲染成 docx 文件并返回下载链接。"
                        + "args: {\"markdown\":\"整篇正文\",\"title\":\"文档标题\","
                        + "\"styleCode\":\"academic|official|business|technical\"}",
                "text", "file", List.of());
    }

    /** 内置的格式转换工具（走本地 FastAPI 转换服务；输出文件） */
    private AgentTool builtinFileConvertTool() {
        return new AgentTool(null, TOOL_FILE_CONVERT, "文件格式转换",
                "把附件换成另一种格式并返回新文件。支持：图片(jpg/png/webp)；PDF→png/jpg/docx/txt；"
                        + "Word→pdf/txt；PPT→pdf/png；Excel↔CSV。args 用 targetFormat 指定目标格式",
                "file", "file", List.of());
    }

    /** 内置：受控 JSON 渲染成 pptx */
    private AgentTool builtinPptxBuildTool() {
        return new AgentTool(null, TOOL_PPTX_BUILD, "生成演示文稿",
                "把整份 deck JSON 渲染成可编辑的 pptx 并返回下载链接。"
                        + "版式由 recipe 决定，条目多会自动分页。args: {\"deck\":{...}} 或 {\"deckJson\":\"…\"}；"
                        + "deck 必须一次给全（含 theme 与 slides），不要先传空字符串再补。",
                "text", "file", List.of());
    }

    /** deck JSON → pptx → COS，返回文件产物 */
    private ToolResult runPptxBuild(String input, Map<String, String> params) {
        String deckJson = params == null ? null : params.get("deckJson");
        if (deckJson == null || deckJson.isBlank()) {
            deckJson = input;
        }
        if (deckJson == null || deckJson.isBlank()) {
            throw new IllegalStateException("缺少 deck JSON");
        }
        String title = params == null ? null : params.get("title");
        if (title == null || title.isBlank()) {
            title = "演示文稿";
        }
        int limit = 30;
        if (params != null && params.get("maxSlides") != null) {
            try {
                limit = Integer.parseInt(params.get("maxSlides").trim());
            } catch (NumberFormatException ignored) {
                // 用默认上限
            }
        }
        String theme = params == null ? null : params.get("theme");
        // 用户在前端选了模板：模板号 h<code> 覆盖主题（模板是可选的软指定）
        String tpl = params == null ? null : params.get("template");
        if (tpl != null && !tpl.isBlank()) {
            theme = "h" + tpl.trim();
        }
        var rendered = pptxRecipeService.renderWithMeta(deckJson, title, limit, theme);
        byte[] pptx = rendered.bytes();
        String fileName = title + (title.endsWith(".pptx") ? "" : ".pptx");
        com.example.aitools.dto.FileUploadResponse up = fileStorageService.store(pptx, fileName, null, "file");
        // 把真实页数带回给模型：回答里写「共 N 页」就不会和文件对不上
        // 不在文本里放签名长链接：前端已经有文件卡，链接贴进回答又长又丑，模型还会照着抄
        StringBuilder msg = new StringBuilder("演示文稿已生成：" + fileName + "（共 " + rendered.pages() + " 页，"
                + pptx.length + " 字节）。文件卡已推给用户，回答里**只要说文件名和页数**，不要贴任何链接。");
        // 渲染前自动修过字段的，回灌给模型：下一轮就知道该按什么写，不用再猜
        List<String> fixes = rendered.fixes();
        if (fixes != null && !fixes.isEmpty()) {
            msg.append("\n[已自动修正 ").append(fixes.size()).append(" 处，下次请直接按规范写]：");
            for (String f : fixes) {
                msg.append("\n- ").append(f);
            }
        }
        return ToolResult.files(msg.toString(),
                List.of(new ToolResult.FileArtifact(up.getFileUrl(), fileName, pptx.length)));
    }

    /** Markdown → docx → COS，返回文件产物 */
    private ToolResult runDocRender(String input, Map<String, String> params) {
        String md = params == null ? null : params.get("markdown");
        if (md == null || md.isBlank()) {
            md = input;   // 兼容：正文直接作为工具输入
        }
        if (md == null || md.isBlank()) {
            throw new IllegalStateException("缺少 markdown 正文");
        }
        String title = params == null ? null : params.get("title");
        if (title == null || title.isBlank()) {
            title = "文档";
        }
        try {
            DocStyle style = DocStylePresets.get(params == null ? null : params.get("styleCode"));
            byte[] docx = md2DocxService.render(md, title, style);
            String fileName = title + (title.endsWith(".docx") ? "" : ".docx");
            com.example.aitools.dto.FileUploadResponse up = fileStorageService.store(docx, fileName, null, "file");
            String url = up.getFileUrl();
            return ToolResult.files("文档已生成：" + fileName + "（" + docx.length + " 字节）。文件卡已推给用户，回答里不要贴链接。",
                    List.of(new ToolResult.FileArtifact(url, fileName, docx.length)));
        } catch (Exception e) {
            throw new IllegalStateException("渲染失败：" + e.getMessage(), e);
        }
    }

    /**
     * 文件格式转换：附件字节 → 转换服务 → 新文件落 COS。
     */
    private ToolResult runFileConvertTool(AgentTool tool, String input, Map<String, String> params) {
        String target = params == null ? null : params.get("targetFormat");
        if (target == null || target.isBlank()) {
            throw new IllegalStateException("缺少 targetFormat（目标格式），例如 docx / txt / png");
        }
        try {
            byte[] src = nodeExecutor.toMultipartFile(input, "input.bin").getBytes();
            // 附件地址带签名参数（xxx.docx?q-signature=...），必须去掉查询串再取文件名，
            // 否则转换服务会拿「带查询串」的名字去落盘，后续找不到文件。
            String clean = input;
            int q = clean.indexOf('?');
            if (q > 0) {
                clean = clean.substring(0, q);
            }
            String srcName = params == null ? null : params.get("fileName");
            if (srcName == null || srcName.isBlank()) {
                // 兜底：用 URL 末段（COS 对象名是 UUID，扩展名仍可用）
                srcName = clean.contains("/") ? clean.substring(clean.lastIndexOf('/') + 1) : clean;
            }
            if (srcName.isBlank() || !srcName.contains(".")) {
                srcName = "input.bin";
            }
            String token = fileConvertService.uploadBytes(src, srcName);
            com.example.aitools.service.convert.FileConvertService.Converted conv =
                    fileConvertService.convert(token, target);
            com.example.aitools.dto.FileUploadResponse up = fileStorageService.store(
                    conv.getBytes(), conv.getFileName(), null, "file");
            String url = up.getFileUrl();
            boolean hide = params != null && "true".equalsIgnoreCase(params.get("hideFile"));
            String text = "转换完成，新文件：" + conv.getFileName() + "（" + conv.getBytes().length
                    + " 字节）。" + (hide ? "这是中间格式，不会生成下载卡。" : "文件卡已推给用户，回答里不要贴链接。");
            ToolResult.FileArtifact artifact = new ToolResult.FileArtifact(url, conv.getFileName(), conv.getBytes().length);
            artifact.setHidden(hide);
            return ToolResult.files(text, List.of(artifact));
        } catch (Exception e) {
            throw new IllegalStateException("文件转换失败：" + e.getMessage(), e);
        }
    }

    /** 是否为图片产物工具 */
    private boolean isImageOutput(AgentTool tool) {
        return tool.getOutputType() != null && tool.getOutputType().contains("image");
    }

    /**
     * 图片产物工具：原图 → 分割 → 结果落 COS。
     * <p>
     * 证件照换底色按 params.backgroundColor（red/blue/white）；其余默认去背景（透明）。
     */
    private ToolResult runImageTool(AgentTool tool, String input, Map<String, String> params) {
        try {
            byte[] src = nodeExecutor.toMultipartFile(input, "input.png").getBytes();
            String color = params == null ? null : params.get("backgroundColor");
            com.example.aitools.dto.SegmentResult result;
            if ("id-photo-bg-change".equals(tool.getCode())) {
                result = segmentationService.removeBackground(src, color == null ? "white" : color);
            } else {
                result = segmentationService.removeBackgroundTransparent(src);
            }
            com.example.aitools.dto.FileUploadResponse up = fileStorageService.store(
                    result.getImageBytes(), "result.png", "image/png", "ai-bg");
            String url = up.getFileUrl();
            return ToolResult.image(
                    "图片处理完成，已生成结果图，可直接下载：\n" + url, List.of(url));
        } catch (Exception e) {
            throw new IllegalStateException("图片处理失败：" + e.getMessage(), e);
        }
    }

    /** 内置的图片理解工具（不入库；find 与 listTools 共用） */
    private AgentTool builtinVisionTool() {
        return new AgentTool(null, TOOL_IMAGE_UNDERSTAND, "图片理解",
                "看图回答问题：人物、场景、物体、画面文字、图表内容等；不识别具体身份",
                "image", "text", List.of(STEP_VISION));
    }

    /** 取逗号分隔类型里的第一个（与 NodeExecutor#firstInputType 同口径） */
    private String firstInputType(String inputTypes) {
        if (inputTypes == null || inputTypes.isBlank()) {
            return null;
        }
        return Arrays.stream(inputTypes.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .findFirst()
                .orElse(null);
    }
}
