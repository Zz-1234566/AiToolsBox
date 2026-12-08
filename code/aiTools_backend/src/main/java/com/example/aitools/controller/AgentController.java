package com.example.aitools.controller;

import com.example.aitools.agent.AgentAttachment;
import com.example.aitools.agent.AgentService;
import com.example.aitools.agent.dto.AgentCancelRequest;
import com.example.aitools.agent.dto.AgentRunRequest;
import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.common.Result;
import com.example.aitools.common.StreamHelper;
import com.example.aitools.config.ExecutorConfig;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.utils.AuthUtil;
import com.example.aitools.vo.AgentRunVO;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 智能体 Controller。
 *
 * <p>只做：收参 / 鉴权 / 校验 / 交给 Service / 返回 SSE。
 * <b>业务逻辑全在 {@link AgentService}</b>（AGENTS.md 第 2 节）。
 *
 * <p><b>为什么是 SSE 而不是普通 JSON</b>：智能体是「想一步 → 调一步」的循环，
 * 用户要看到**过程**（想什么、调了什么、结果是什么），
 * 否则一个跑 30 秒的请求在页面上就只是一个转圈。
 *
 * <p><b>为什么附件是 JSON 里的 URL 而不是 multipart</b>：
 * 前端的 SSE 走「JSON POST + 增量读响应」（App 端还要跨 renderjs 层），
 * multipart 直传带不过去。附件先用现成的 {@code POST /api/file/upload} 上传拿 URL。
 */
@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
@Slf4j
public class AgentController {

    /** 单次运行的附件数量上限（防止一次塞几十个文件把上下文与内存打爆） */
    private static final int MAX_ATTACHMENTS = 10;

    private final AgentService agentService;
    private final AuthUtil authUtil;
    private final com.example.aitools.service.FileStorageService fileStorageService;

    /** 智能体专用线程池（长任务，不能和普通 SSE 工具共用） */
    @Qualifier(ExecutorConfig.AGENT_EXECUTOR)
    private final ExecutorService agentExecutor;

    /**
     * 跑一次智能体（SSE 流式）。
     *
     * @param req     请求体（目标 / 模型 / 附件）
     */
    @PostMapping(value = "/run", produces = "text/event-stream;charset=UTF-8")
    public SseEmitter run(@RequestBody AgentRunRequest req, HttpServletRequest request) {

        Long userId = authUtil.getUserIdFromRequest(request);

        if (req == null || req.getGoal() == null || req.getGoal().isBlank()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请输入你的目标");
        }
        if (req.getGoal().length() > Constants.AI_INPUT_MAX_LENGTH) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                    "目标内容过长（最多 " + Constants.AI_INPUT_MAX_LENGTH + " 字）");
        }
        List<AgentAttachment> attachments = toAttachments(req.getFiles());
        log.info("[agent] 用户 {} 发起运行，附件 {} 个，技能={} 主题={} 模板={} 文档样式={}",
                userId, attachments.size(), req.getSkillCode(), req.getThemeCode(),
                req.getTemplateCode(), req.getDocStyleCode());

        boolean regenerate = Boolean.TRUE.equals(req.getRegenerate());
        // 用户选了模板（模板库 1–48）：模板的视觉令牌就是 theme-h<code>.json，
        // 复用主题这条链路（提示词 + 渲染强制覆盖），不再单独加一套参数。
        String theme = req.getThemeCode();
        if (req.getTemplateCode() != null && !req.getTemplateCode().isBlank()) {
            String tpl = req.getTemplateCode().trim();
            // 内置模板 1..44 → h<code>；用户上传的模板 code 本身就是主题名（u2-1）
            theme = tpl.startsWith("u") ? tpl : "h" + tpl;
            log.info("[agent] 本轮按模板生成：template={} → theme={}", req.getTemplateCode(), theme);
        }
        String themeCode = theme;
        // 首帧（--- [运行:runId] ---）里带着 runId：超时回调要靠它通知业务层取消
        java.util.concurrent.atomic.AtomicReference<String> runIdRef =
                new java.util.concurrent.atomic.AtomicReference<>();
        return StreamHelper.stream(agentExecutor, Constants.AGENT_SSE_TIMEOUT_MS,
                // 超时不是只关流：置取消标志，让业务线程在下一个检查点收尾，停止继续调用模型
                () -> {
                    String runningId = runIdRef.get();
                    if (runningId != null) {
                        agentService.cancel(userId, runningId, AgentService.CANCEL_REASON_TIMEOUT);
                    }
                },
                emitter -> {
                    java.util.function.Consumer<String> chunks = StreamHelper.asChunkConsumer(emitter);
                    java.util.function.Consumer<String> onFrame = chunk -> {
                        if (runIdRef.get() == null && chunk != null
                                && chunk.startsWith("--- [" + AgentService.FRAME_RUN + ":")) {
                            int start = chunk.indexOf(':') + 1;
                            int end = chunk.lastIndexOf(']');
                            if (end > start) {
                                runIdRef.set(chunk.substring(start, end));
                            }
                        }
                        chunks.accept(chunk);
                    };
                    agentService.run(userId, req.getSessionId(), req.getGoal(), attachments,
                            req.getModelCode(), req.getSkillCode(), themeCode, req.getDocStyleCode(),
                            regenerate, onFrame);
                });
    }

    /**
     * 取消一次正在运行的智能体。
     * <p>
     * runId 由运行时的**首帧**下发（{@code --- [运行:xxx] ---}）——
     * 前端必须先拿到它才能调取消。
     *
     * @param req 含 runId
     */
    @PostMapping("/cancel")
    public Result<Boolean> cancel(@RequestBody AgentCancelRequest req, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        if (req == null || req.getRunId() == null || req.getRunId().isBlank()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少运行 ID");
        }
        boolean cancelled = agentService.cancel(userId, req.getRunId());
        if (!cancelled) {
            // 已经跑完 / 正在收尾 / 不是自己的运行 —— 都当「没得取消」
            throw new BusinessException(ResultCode.AGENT_RUN_NOT_FOUND.getCode(),
                    "该运行已结束或不存在，无法取消");
        }
        return Result.success("已发送取消请求", true);
    }

    /**
     * 我最近的智能体运行记录（不含步骤明细）。
     *
     * @param limit 条数上限（1~50）
     */
    @GetMapping("/runs")
    public Result<List<AgentRunVO>> listRuns(
            @RequestParam(value = "limit", defaultValue = "20") int limit,
            HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(agentService.listRuns(userId, limit));
    }

    /**
     * 运行详情（含步骤明细）。
     *
     * @param runId 运行 ID
     */
    @GetMapping("/runs/{runId}")
    public Result<AgentRunVO> getRun(@PathVariable("runId") String runId,
                                     HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        AgentRunVO vo = agentService.getRun(userId, runId);
        if (vo == null) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "运行记录不存在");
        }
        return Result.success(vo);
    }

    /**
     * 请求附件 → 智能体附件（给模型的是 file_1/file_2 这种稳定 ID，不是真实地址）。
     */
    private List<AgentAttachment> toAttachments(List<AgentRunRequest.Attachment> files) {
        List<AgentAttachment> list = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            return list;
        }
        if (files.size() > MAX_ATTACHMENTS) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                    "附件最多 " + MAX_ATTACHMENTS + " 个");
        }
        for (int i = 0; i < files.size(); i++) {
            AgentRunRequest.Attachment f = files.get(i);
            int no = i + 1;
            if (f == null || f.getUrl() == null || f.getUrl().isBlank()) {
                // 静默跳过会让用户以为附件已带上，模型却看不到；直接说明是第几个
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                        "第 " + no + " 个附件缺少地址，请重新上传");
            }
            // 签名 URL 会过期（重放旧会话/隔一段时间再发就会 403），入参一律重新签发
            String fresh = fileStorageService.signUrl(f.getUrl());
            // 必须使用存储层签发的地址：客户端原值直通会把任务带向任意本地路径 / 内网 URL
            if (fresh == null || fresh.isBlank() || !isSafeAttachmentUrl(fresh)) {
                log.warn("[agent] 附件地址不可信，已拒绝 index={} url={}", no, f.getUrl());
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                        "第 " + no + " 个附件地址无效，请重新上传");
            }
            list.add(new AgentAttachment(
                    "file_" + no,
                    (f.getName() == null || f.getName().isBlank()) ? ("附件" + no) : f.getName(),
                    fresh,
                    null));
        }
        return list;
    }

    /**
     * 附件地址必须来自本站存储：{@code /uploads/} 相对路径，或 http(s) 公网地址。
     * <p>
     * <b>为什么必须校验</b>：附件地址最终会交给 {@code NodeExecutor#toMultipartFile}，
     * 它既接受本地绝对路径也接受 http URL。客户端传入 {@code C:/.../application-dev.yml}
     * 或 {@code http://127.0.0.1:8080/...} 就能读任意文件 / 打内网（本地存储部署时）。
     * 这里拒绝绝对路径、{@code file:}、反斜杠、{@code ..} 与内网地址。
     */
    static boolean isSafeAttachmentUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        if (url.indexOf('\\') >= 0 || url.contains("..")) {
            return false;
        }
        if (url.startsWith("/uploads/")) {
            return true;
        }
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            return false;
        }
        try {
            java.net.URI uri = java.net.URI.create(url);
            String host = uri.getHost();
            return host != null && !host.isBlank() && !isInternalHost(host);
        } catch (Exception e) {
            return false;
        }
    }

    /** 内网 / 回环 / 链路本地地址：SSRF 防护 */
    private static boolean isInternalHost(String host) {
        String h = host.toLowerCase(java.util.Locale.ROOT);
        if (h.equals("localhost") || h.endsWith(".localhost") || h.equals("0.0.0.0")) {
            return true;
        }
        if (h.startsWith("[") || h.contains(":")) {
            // IPv6 字面量（含 ::1）：保守拒绝，正常对象存储走域名
            return true;
        }
        if (h.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
            String[] p = h.split("\\.");
            int a = Integer.parseInt(p[0]);
            int b = Integer.parseInt(p[1]);
            return a == 0 || a == 10 || a == 127
                    || (a == 169 && b == 254)
                    || (a == 192 && b == 168)
                    || (a == 172 && b >= 16 && b <= 31);
        }
        return false;
    }
}
