package com.example.aitools.agent.impl;

import com.example.aitools.agent.AgentAction;
import com.example.aitools.agent.AgentActionParser;
import com.example.aitools.agent.AgentAttachment;
import com.example.aitools.agent.AgentPromptBuilder;
import com.example.aitools.agent.AgentService;
import com.example.aitools.agent.AgentToolCatalog;
import com.example.aitools.agent.dto.AgentStep;
import com.example.aitools.common.AgentRunStatusEnum;
import com.example.aitools.config.AgentAiConfig;
import com.example.aitools.entity.AgentRun;
import com.example.aitools.mapper.AgentRunMapper;
import com.example.aitools.vo.AgentRunVO;
import com.example.aitools.ai.AiClient;
import com.example.aitools.ai.ResolvedCredential;
import com.example.aitools.common.Constants;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.exception.ErrorFactory;
import com.example.aitools.service.ModelCredentialResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 智能体核心：ReAct 循环（想 → 调工具 → 看结果 → 再想）。
 *
 * <p><b>循环结构</b>：
 * <pre>
 *   目标 → LLM
 *      ├─ action=final     → 输出答案，结束
 *      └─ action=tool_call → 执行工具 → 结果回灌 → 继续
 * </pre>
 *
 * <p><b>四条硬约束</b>（没有它们，一次跑飞就烧掉用户的钱）：
 * <ol>
 *   <li>步数上限（{@link Constants#AGENT_MAX_STEPS}）</li>
 *   <li>模型输出解析失败 → 把错误回灌让它自己纠正，只给 1 次机会</li>
 *   <li>连续工具失败 2 次 → 终止</li>
 *   <li>工具结果回灌前截断（{@link Constants#AGENT_TOOL_RESULT_MAX_CHARS}）</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentServiceImpl implements AgentService {

    /** 时间格式化（与工作流运行记录同口径） */
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 取消后写进会话的占位文案（不能让历史里出现「用户发了没回应」的空洞） */
    private static final String RUN_CANCELLED_MESSAGE = "（本次运行已取消）";

    /**
     * 模型参数 → 工具参数的白名单。
     * <p>
     * 只透传实现真正会读的键（否则模型给了参数却静默落空）；新增工具参数时只改这里，
     * 不要再散落成一段段 if。{@code files} 需要把附件 ID 换成真实地址，单独处理。
     */
    private static final java.util.Set<String> PASS_THROUGH_ARGS = java.util.Set.of(
            "question", "ranges", "pages", "edits", "cells", "ops",
            "targetFormat", "markdown", "title", "styleCode", "hideFile", "deleteFrom", "deleteTo",
            "cleanupPageNumbers", "skill", "deck", "deckJson", "maxSlides",
            "dpi", "backgroundColor");

    /**
     * 业务终态异常：携带「该落哪种终态」的语义。
     * <p>
     * <b>为什么需要它</b>：取消 / 解析失败 / 动作不完整 / 连续工具失败都是**业务上的正常收尾**，
     * 但如果只抛普通异常，外层兜底会把已写好的终态再覆盖成「失败」并清空步骤。
     * 这里把终态随异常带出去，外层只写一次、且用条件更新兜底，保证终态不可回写。
     */
    private static final class AgentTerminalException extends RuntimeException {

        private final AgentRunStatusEnum status;
        private final com.example.aitools.common.ResultCode code;

        AgentTerminalException(AgentRunStatusEnum status,
                               com.example.aitools.common.ResultCode code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        AgentRunStatusEnum getStatus() {
            return status;
        }

        com.example.aitools.common.ResultCode getCode() {
            return code;
        }
    }

    /** 智能体专用模型配置（环境变量优先，见 AgentAiConfig） */
    private final AgentAiConfig agentAiConfig;

    /** JSON 序列化（步骤落库 / 解析） */
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private final AiClient aiClient;
    private final AgentToolCatalog catalog;
    private final AgentPromptBuilder promptBuilder;
    private final ModelCredentialResolver credentialResolver;
    private final AgentRunMapper agentRunMapper;

    /**
     * 运行中的智能体 → 取消信号（null=运行中，USER=用户取消，TIMEOUT=传输层超时）。
     * <p>
     * <b>为什么用内存标志而不是直接 interrupt 线程</b>：interrupt 会在任意位置抛
     * InterruptedException，可能打断「写运行记录」这类收尾动作，留下半截数据；
     * 标志位是<b>协作式</b>的 —— 循环在每个自然检查点看一眼，不点了就干净退出。
     * <p>
     * 用 {@link AtomicReference} 而不是 boolean：超时和用户取消的终态语义不同
     * （TIMEOUT 落「失败（运行超时）」，USER 落「已取消」）。
     */
    private final Map<String, AtomicReference<String>> runningAgents = new ConcurrentHashMap<>();

    /** 会话服务：把每次运行挂到会话上，并注入历史上下文 */
    private final com.example.aitools.service.AgentSessionService agentSessionService;

    /** 用户画像服务：注入画像 + 运行后异步抽取 */
    private final com.example.aitools.service.AgentProfileService agentProfileService;
    private final com.example.aitools.agent.skill.SkillRegistry skillRegistry;
    private final com.example.aitools.service.FileStorageService fileStorageService;

    @Override
    public String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
                      String modelCode, Consumer<String> onFrame) {
        return run(userId, sessionId, goal, attachments, modelCode, false, onFrame);
    }

    @Override
    public String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
                      String modelCode, boolean regenerate, Consumer<String> onFrame) {
        return run(userId, sessionId, goal, attachments, modelCode, null, regenerate, onFrame);
    }

    @Override
    public String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
                      String modelCode, String skillCode, boolean regenerate, Consumer<String> onFrame) {
        return run(userId, sessionId, goal, attachments, modelCode, skillCode, null, regenerate, onFrame);
    }

    @Override
    public String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
                      String modelCode, String skillCode, String themeCode, boolean regenerate,
                      Consumer<String> onFrame) {
        return run(userId, sessionId, goal, attachments, modelCode, skillCode, themeCode,
                null, regenerate, onFrame);
    }

    @Override
    public String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
                      String modelCode, String skillCode, String themeCode, String docStyleCode,
                      boolean regenerate, Consumer<String> onFrame) {
        if (goal == null || goal.isBlank()) {
            throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_MISSING, "请输入你的目标");
        }
        long start = System.currentTimeMillis();

        // 0) 会话：为空则新建；同时把本次目标落成一条 user 消息
        com.example.aitools.entity.AgentSession session = sessionId == null || sessionId.isBlank()
                ? createAndGetSession(userId)
                : agentSessionService.requireSession(userId, sessionId);
        agentSessionService.autoTitle(session, goal);
        if (regenerate) {
            // 重新生成：不新增 user 消息，复用会话里最后一条用户消息及其附件。
            // 附件本来就挂在消息 meta 里，按对话记录还原即可 —— 不必让前端再传一次。
            com.example.aitools.vo.AgentMessageVO lastUser = findLastUserMessage(userId, session);
            if (lastUser != null) {
                if (attachments == null || attachments.isEmpty()) {
                    attachments = attachmentsFromMeta(lastUser.getMeta());
                }
                if (attachments != null && !attachments.isEmpty()) {
                    log.info("[agent] 重新生成：从会话恢复 {} 个附件", attachments.size());
                }
            }
        } else {
            agentSessionService.appendMessage(session, "user", goal, buildUserMeta(attachments));
        }
        // 本轮目标的序号：注入历史时把它排除（下面单独作为本轮 user 消息加入）
        int currentGoalSeq = session.getMessageCount() == null ? 0 : session.getMessageCount();

        // 0) 先建「运行中」记录：这样即使进程被 kill / 用户关页面，
        //    也留下一条「运行中」的记录（可被识别为异常中断），而不是什么都查不到
        String runId = createRunRecord(userId, goal);
        AtomicReference<String> cancelSignal = new AtomicReference<>();

        java.util.concurrent.atomic.AtomicReference<String> finalAnswer = new java.util.concurrent.atomic.AtomicReference<>("");
        java.util.concurrent.atomic.AtomicReference<List<com.example.aitools.agent.dto.AgentStep>> stepsRef =
                new java.util.concurrent.atomic.AtomicReference<>(new ArrayList<>());
        // 本轮生成的图片产物（落 meta，供历史回放）
        List<String> runImages = new ArrayList<>();
        // 本轮生成的文件产物（docx/pdf 等，供下载卡与历史回放）
        List<Map<String, Object>> runFiles = new ArrayList<>();
        // 注册运行上下文、下发首帧、前置步骤（拼提示词 / 取凭据 / 压缩上下文）必须都在 try 内：
        // 任一环节抛异常（含首帧发送失败、模型凭据失效）都要落「失败」，
        // 否则运行记录会永久停在「运行中」，取消标志也会泄漏。
        try {
            runningAgents.put(runId, cancelSignal);
            // 首帧就把 runId 下发：前端要靠它才能调取消（取消接口的入参就是 runId）
            onFrame.accept(frame(FRAME_RUN, runId));
            // 会话ID：前端据此记录当前会话、刷新侧边栏
            onFrame.accept(frame(FRAME_SESSION, session.getSessionId()));
            // 1) 工具清单（DB 生成）+ system 提示词
            List<AgentToolCatalog.AgentTool> tools = catalog.listTools();
            java.util.Set<String> toolCodes = tools.stream()
                    .map(AgentToolCatalog.AgentTool::getCode)
                    .collect(java.util.stream.Collectors.toSet());
            String profileText = agentProfileService.getProfileText(userId);
            // 用户手动指定的技能：软指定。编码不存在/停用/依赖工具未注册都当作没选，不打断本轮
            String preferredSkill = null;
            if (skillCode != null && !skillCode.isBlank()) {
                var sk = skillRegistry.get(skillCode.trim(), userId);
                if (sk != null && skillRegistry.isAvailable(sk, toolCodes)) {
                    preferredSkill = sk.getName();
                    log.info("[agent] 本轮指定技能：{}", preferredSkill);
                } else {
                    log.warn("[agent] 指定技能不存在、未启用或依赖工具不可用，忽略：{}", skillCode);
                }
            }
            String systemPrompt = promptBuilder.buildSystemPrompt(tools, attachments, profileText,
                    skillRegistry.indexText(toolCodes), preferredSkill);
            String webIntentHint = promptBuilder.buildWebIntentHint(goal, tools);
            if (webIntentHint != null && !webIntentHint.isBlank()) {
                systemPrompt = systemPrompt + "\n" + webIntentHint;
            }
            // 用户在前端选了视觉主题：写进系统提示词，模型不要自己改、也不要在回答里另说一套
            if (themeCode != null && !themeCode.isBlank()) {
                systemPrompt = systemPrompt + "\n【本轮视觉主题】用户已选定主题 " + themeCode.trim()
                        + "。生成 deck 时 theme 必须写 " + themeCode.trim()
                        + "；回答里描述风格时也只说这一套，不要自行更换或另外推荐。\n";
            }
            String effectiveDocStyle = com.example.aitools.service.doc.DocStylePresets
                    .get(docStyleCode).code();
            systemPrompt = systemPrompt + "\n【本轮文档样式】" + effectiveDocStyle
                    + "。生成 docx 时 doc-render 必须传 styleCode=\"" + effectiveDocStyle
                    + "\"，不要省略；这套参数已由用户选定，不要自行改字体、字号、页边距。\n";

            // 2) 凭据（BYOK：用户自己的模型 Key 优先）—— 压缩也要用它调模型
            ResolvedCredential cred = resolveCred(userId, modelCode);

            // 3) 多轮上下文：system +（历史摘要）+ 历史原文 + 本次目标
            List<Map<String, String>> messages = new ArrayList<>();
            messages.add(message("system", systemPrompt));
            maybeCompressContext(userId, session, cred);
            appendHistoryContext(messages, userId, session, currentGoalSeq);
            messages.add(message("user", buildUserTurn(goal, attachments)));

            doRun(userId, runId, messages, attachments, cred, cancelSignal, finalAnswer, stepsRef, runImages, runFiles,
                    themeCode, effectiveDocStyle, pageRequirement(goal), onFrame);
            String answer = finalAnswer.get();
            if (answer == null || answer.isBlank()) {
                // 模型给了空答案（或兜底没写回）：绝不能让前端出现一个空气泡
                if (runFiles != null && !runFiles.isEmpty()) {
                    StringBuilder sb = new StringBuilder("文件已生成，可直接下载：\n");
                    for (Map<String, Object> f : runFiles) {
                        sb.append("- ").append(f.getOrDefault("name", "文件")).append("：")
                                .append(f.getOrDefault("url", "")).append('\n');
                    }
                    answer = sb.toString();
                } else {
                    answer = "这次没有产出内容（模型返回了空答案）。请把要求说得更具体一些再试一次。";
                }
                log.warn("[agent] 模型答案为空，已用兜底文案 runId={} files={}", runId,
                        runFiles == null ? 0 : runFiles.size());
            }
            // 成功：把最终答案落成一条 assistant 消息（meta 里带运行信息，供回放）。
            // 写会话失败不能让「已经拿到的答案」变成失败——只告警，答案照常返回。
            try {
                agentSessionService.appendMessage(session, "assistant", answer,
                        buildAssistantMeta(runId, System.currentTimeMillis() - start, stepsRef.get(), runImages, runFiles));
                // 画像抽取：异步，不阻塞本次回答
                agentProfileService.updateAsync(userId, session.getSessionId(),
                        agentSessionService.messages(userId, session.getSessionId(), 12), cred);
            } catch (Exception e) {
                log.warn("[agent] 成功收尾写会话失败（不影响本次答案）runId={}", runId, e);
            }
            return answer;
        } catch (AgentTerminalException te) {
            // 业务终态（取消 / 解析失败 / 动作不完整 / 连续工具失败）：终态只在这里写一次。
            // 注意：increment 步骤已通过 stepsRef 回填，绝不能像旧实现那样传空列表。
            if (te.getStatus() == AgentRunStatusEnum.CANCELLED) {
                cancelRunRecord(runId, stepsRef.get(), start);
            } else {
                failRunRecord(runId, te.getMessage(), stepsRef.get(), start);
            }
            try {
                agentSessionService.appendMessage(session, "assistant",
                        te.getStatus() == AgentRunStatusEnum.CANCELLED
                                ? RUN_CANCELLED_MESSAGE
                                : "[运行中断] " + te.getMessage(),
                        buildAssistantMeta(runId, System.currentTimeMillis() - start, stepsRef.get(), runImages, runFiles));
            } catch (Exception ignore) {
                log.warn("[agent] 终态写会话失败 runId={}", runId, ignore);
            }
            throw ErrorFactory.of(te.getCode(), te.getMessage());
        } catch (Exception e) {
            // 兜底：SSE 断开（用户关页面）会抛 IOException，
            // 这时运行记录不能停在「运行中」—— 标成失败，列表里能看出这次没跑完
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            failRunRecord(runId, "运行中断：" + reason, stepsRef.get(), start);
            // 失败也落一条 assistant 消息，保证回放时上下文完整
            try {
                agentSessionService.appendMessage(session, "assistant", "[运行中断] " + reason,
                        buildAssistantMeta(runId, System.currentTimeMillis() - start, stepsRef.get(), runImages, runFiles));
            } catch (Exception ignore) {
                log.warn("[agent] 失败写会话失败 runId={}", runId, ignore);
            }
            throw e;
        } catch (Error err) {
            // OOM 等 Error：至少把记录收尾，避免永久停在「运行中」
            try {
                failRunRecord(runId, "运行中断：" + err.getClass().getSimpleName(), stepsRef.get(), start);
            } catch (Exception ignore) {
                log.warn("[agent] Error 收尾失败 runId={}", runId, ignore);
            }
            throw err;
        } finally {
            // 无论正常结束 / 业务终态 / 意外异常，内存里的取消标志都必须注销
            runningAgents.remove(runId);
        }
    }

    /**
     * 循环主体（独立方法，便于在 {@link #run} 里统一兜底异常）。
     */
    private String doRun(Long userId, String runId, List<Map<String, String>> messages,
                         List<AgentAttachment> attachments,
                         ResolvedCredential cred,
                         AtomicReference<String> cancelSignal,
                         java.util.concurrent.atomic.AtomicReference<String> finalAnswer,
                         java.util.concurrent.atomic.AtomicReference<List<com.example.aitools.agent.dto.AgentStep>> stepsRef,
                         List<String> runImages,
                         List<Map<String, Object>> runFiles,
                         String themeCode,
                         String docStyleCode,
                         Integer expectedPages,
                         Consumer<String> onFrame) {
        long start = System.currentTimeMillis();
        List<AgentStep> steps = new ArrayList<>();

        // 4) 循环
        int step = 0;
        int parseFailures = 0;
        int consecutiveFailures = 0;
        String lastToolOutput = null;
        // 本轮工具生成的文件：允许后续工具用 out_1 / out_2 继续处理（如 PDF→docx→编辑→PDF）
        List<AgentAttachment> generatedAttachments = new ArrayList<>();
        int generatedSeq = 0;

        while (step < Constants.AGENT_MAX_STEPS) {
            // 取消检查点：每一步开始前看一眼（协作式，不用 interrupt）
            if (cancelSignal.get() != null) {
                throw cancelException(cancelSignal.get());
            }
            // 心跳：周期回收靠它判断这次运行还活着（不能只按 create_time 判悬挂）
            touchRun(runId);
            // 上下文占用估算：日志 + 下发给前端展示（不参与截断决策）
            int ctxTokens = logContextUsage(runId, step, messages);
            onFrame.accept(frame(FRAME_CONTEXT, ctxTokens + ":" + Constants.AGENT_CONTEXT_WINDOW_TOKENS));

            // 思考阶段计时：先通知前端，模型返回后给最终耗时
            onFrame.accept(frame(FRAME_THOUGHT_START, ""));
            long thinkStart = System.currentTimeMillis();
            String raw = aiClient.chatMessages(messages, cred, agentAiConfig.getTimeoutSeconds());
            long thinkCost = System.currentTimeMillis() - thinkStart;
            // 模型调用期间用户可能已经点了取消：模型直接给 final 时也要尊重取消，不能落「完成」
            if (cancelSignal.get() != null) {
                throw cancelException(cancelSignal.get());
            }

            AgentAction action = AgentActionParser.parse(raw);
            if (action == null) {
                // 解析失败：把模型的原话和错误说明回灌，让它自己纠正一次
                if (parseFailures >= Constants.AGENT_PARSE_RETRY) {
                    String msg = "模型未能按约定格式输出，已重试 " + Constants.AGENT_PARSE_RETRY + " 次仍失败";
                    throw new AgentTerminalException(AgentRunStatusEnum.FAILED,
                            com.example.aitools.common.ResultCode.AGENT_PARSE_FAILED, msg);
                }
                parseFailures++;
                // 本步思考必须收尾：否则前端那条「正在思考」永远停在计时中，
                // 下一轮又开始新的思考 → 界面上出现两条并行的「正在思考」
                onFrame.accept(frame(FRAME_THOUGHT_COST, String.valueOf(thinkCost)));
                messages.add(message("assistant", raw == null ? "" : raw));
                messages.add(message("user",
                        "[格式错误] 你的上一次输出无法解析。请**只输出一个 JSON 对象**，"
                                + "形如 {\"thought\":\"...\",\"action\":\"tool_call\",\"tool\":\"工具编码\",\"args\":{...}} "
                                + "或 {\"thought\":\"...\",\"action\":\"final\",\"output\":\"最终答案\"}。"));
                log.warn("[agent] 模型输出解析失败，第 {} 次回灌纠正", parseFailures);
                continue;
            }

            if (!AgentActionParser.isValid(action)) {
                // 动作不完整（缺 tool / 缺 output / action 类型未知）→ 重试纠正也没用，直接终止
                String msg = "模型返回的动作不完整（action=" + action.getAction() + "），已终止";
                throw new AgentTerminalException(AgentRunStatusEnum.FAILED,
                        com.example.aitools.common.ResultCode.AGENT_ACTION_INVALID, msg);
            }

            if (action.getThought() != null && !action.getThought().isBlank()) {
                // file_1 这种内部 ID 不该露给用户：展示/落库前换回真实文件名
                String thoughtText = humanizeFileRefs(action.getThought(), attachments);
                onFrame.accept(frame(FRAME_THOUGHT, thoughtText));
                // 思考步骤只在「收尾轮」单独落库（纯对话就只有这一条）。
                // 调工具的那一轮，思考会随工具步一起记录 —— 否则同一句思考
                // 会在历史里出现两次（一条思考步 + 一条工具步各带一遍）。
                if (AgentAction.ACTION_FINAL.equals(action.getAction())) {
                    com.example.aitools.agent.dto.AgentStep thoughtStep =
                            new com.example.aitools.agent.dto.AgentStep();
                    thoughtStep.setSeq(steps.size() + 1);
                    thoughtStep.setThought(thoughtText);
                    thoughtStep.setCostMs(thinkCost);
                    steps.add(thoughtStep);
                    stepsRef.set(new ArrayList<>(steps));
                }
            }
            // 收尾：把本步耗时告诉前端（空思考也要发，保证步骤能结束计时）
            onFrame.accept(frame(FRAME_THOUGHT_COST, String.valueOf(thinkCost)));

            // --- 收尾：模型给出最终答案 ---
            if (AgentAction.ACTION_FINAL.equals(action.getAction())) {
                onFrame.accept(frame(FRAME_ANSWER, ""));
                onFrame.accept(action.getOutput());
                onFrame.accept(frame(FRAME_DONE, ""));
                if (finalAnswer != null) {
                    finalAnswer.set(action.getOutput() == null ? "" : action.getOutput());
                }
                if (stepsRef != null) {
                    stepsRef.set(new ArrayList<>(steps));
                }
                completeRunRecord(runId, action.getOutput(), steps, start);
                log.info("[agent] 完成 runId={} step={} cost={}ms", runId, step, System.currentTimeMillis() - start);
                return runId;
            }

            // --- 调工具 ---
            messages.add(message("assistant", raw));

            String toolCode = action.getTool();
            AgentToolCatalog.AgentTool tool = catalog.find(toolCode);
            if (tool == null) {
                consecutiveFailures++;
                String err = "工具不存在或不可用：" + toolCode;
                onFrame.accept(frame(FRAME_TOOL, toolCode + "（不可用）"));
                onFrame.accept(err);
                onFrame.accept(frame(FRAME_TOOL_END, ""));
                messages.add(message("user", "[工具结果] tool=" + toolCode + " 失败\n" + err));
                if (consecutiveFailures >= Constants.AGENT_MAX_CONSECUTIVE_FAILURES) {
                    String msg = "连续 " + consecutiveFailures + " 次工具调用失败，已终止";
                    throw new AgentTerminalException(AgentRunStatusEnum.FAILED,
                            com.example.aitools.common.ResultCode.AGENT_TOOL_FAILED, msg);
                }
                continue;
            }

            long toolStart = System.currentTimeMillis();
            // 先告诉前端「开始执行哪个工具」，前端据此立刻插入一条进行中的步骤并本地计时
            onFrame.accept(frame(FRAME_TOOL_START, tool.getName() + "（" + tool.getCode() + "）"));
            String toolOutput;
            // 结构化结果：成功/失败不再靠「工具执行失败」字符串前缀猜（正常输出可能恰好以它开头）
            com.example.aitools.agent.ToolResult toolResultRef = null;
            String toolError = null;
            try {
                String input = resolveInput(tool, action, attachments, generatedAttachments, lastToolOutput);
                // 参数透传：只放行实现会读的键（question / 页码范围 / 编辑项 / dpi / 底色 …）
                Map<String, String> toolParams = new HashMap<>();
                for (String key : PASS_THROUGH_ARGS) {
                    Object v = action.getArgs() == null ? null : action.getArgs().get(key);
                    if (v == null) {
                        continue;
                    }
                    String sv = v instanceof String s ? s : toJson(v);
                    if (!sv.isBlank()) {
                        toolParams.put(key, sv);
                    }
                }
                // 换底色：提示词只说了红/蓝/白，没约定参数名；color 与 backgroundColor 两种都收
                if (!toolParams.containsKey("backgroundColor")) {
                    Object color = action.getArgs() == null ? null : action.getArgs().get("color");
                    if (color != null && !String.valueOf(color).isBlank()) {
                        toolParams.put("backgroundColor", String.valueOf(color));
                    }
                }
                // pdf-merge：files 里是附件 ID，换成真实地址（模型看不到服务器路径）
                Object mergeArg = action.getArgs() == null ? null : action.getArgs().get("files");
                List<String> mergeRefs = refsOf(mergeArg);
                if (!mergeRefs.isEmpty()) {
                    java.util.List<String> mergeUrls = new java.util.ArrayList<>();
                    java.util.List<String> missing = new java.util.ArrayList<>();
                    for (String one : mergeRefs) {
                        AgentAttachment merged = findAttachment(one, attachments);
                        if (merged == null) {
                            merged = findAttachment(one, generatedAttachments);
                        }
                        if (merged == null) {
                            missing.add(one);
                        } else {
                            mergeUrls.add(merged.getFileRef());
                        }
                    }
                    if (!missing.isEmpty()) {
                        // 少解析一个附件就等于少合并一份，不能静默继续
                        throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                                "files 里的 " + missing + " 找不到对应附件。本轮附件只有："
                                        + describeAttachmentIds(attachments));
                    }
                    toolParams.put("files", String.join(",", mergeUrls));
                }
                // zip-read 需要条目列表（模型可能给数组，也可能给逗号串）
                Object entriesArg = action.getArgs() == null ? null : action.getArgs().get("entries");
                if (entriesArg != null) {
                    if (entriesArg instanceof java.util.Collection<?> col) {
                        toolParams.put("entries", col.stream().map(String::valueOf)
                                .collect(java.util.stream.Collectors.joining(",")));
                    } else {
                        toolParams.put("entries", String.valueOf(entriesArg));
                    }
                }
                // 用户选的视觉主题：渲染器侧强制覆盖，避免模型自己改回去
                if (themeCode != null && !themeCode.isBlank()
                        && AgentToolCatalog.TOOL_PPTX_BUILD.equals(tool.getCode())) {
                    toolParams.put("theme", themeCode.trim());
                }
                // 用户选的文档样式：渲染器侧强制覆盖，模型不传或传错都用这一套
                if (AgentToolCatalog.TOOL_DOC_RENDER.equals(tool.getCode())) {
                    toolParams.put("styleCode", docStyleCode == null || docStyleCode.isBlank()
                            ? com.example.aitools.service.doc.DocStylePresets.DEFAULT_CODE
                            : docStyleCode.trim());
                }
                // 附件 / 中间产物的真实文件名（COS 对象名是 UUID，转换产物会跟着变成 UUID）
                AgentAttachment inputAtt = findAttachment(input, attachments);
                if (inputAtt == null) {
                    inputAtt = findAttachment(input, generatedAttachments);
                }
                if (inputAtt != null && inputAtt.getFileName() != null) {
                    toolParams.put("fileName", inputAtt.getFileName());
                }
                // 办公工具：模型自己造的参数名必须当场报错，不能被静默丢掉
                if (catalog.isOfficeTool(tool.getCode())) {
                    catalog.assertOfficeArgs(tool.getCode(),
                            action.getArgs() == null ? java.util.Set.of() : action.getArgs().keySet());
                }
                com.example.aitools.agent.ToolResult toolResult =
                        catalog.invoke(tool, input, toolParams, userId, runId);
                toolResultRef = toolResult;
                toolOutput = toolResult.getText();
                if (!toolResult.isSuccess()) {
                    toolError = toolResult.getErrorMsg() == null || toolResult.getErrorMsg().isBlank()
                            ? "工具未能完成请求" : toolResult.getErrorMsg();
                }
                // 页数审核：用户说了「N 页」就按 N 页验收，少页直接驳回，不让残稿流出去
                String shortfall = pageShortfall(expectedPages, tool.getCode(), toolOutput);
                if (shortfall != null) {
                    throw new IllegalStateException(shortfall);
                }
                // 图片产物：追加 [图片:url] 帧，并记录到本轮图片列表（落 meta 供回放）
                if (toolResult.hasImages()) {
                    for (String imgUrl : toolResult.getImageUrls()) {
                        onFrame.accept(frame(FRAME_IMAGE, imgUrl));
                        if (runImages != null) runImages.add(imgUrl);
                    }
                }
                // 文件产物：追加 [文件:url|文件名] 帧，前端渲染下载卡
                if (toolResult.hasFiles()) {
                    for (com.example.aitools.agent.ToolResult.FileArtifact f : toolResult.getFiles()) {
                        // 中间产物只用于 out_N 引用，不给前端生成下载卡
                        if (!f.isHidden()) {
                            onFrame.accept(frame(FRAME_FILE, f.getUrl() + "|" + f.getName()));
                            if (runFiles != null) {
                                mergeRunFile(runFiles, f.getUrl(), f.getName(), f.getSize());
                            }
                        }
                        // 给模型一个本轮内稳定的文件引用，下一步可以把 out_N 传给 doc-outline / file-convert
                        String outRef = "out_" + (++generatedSeq);
                        generatedAttachments.add(new AgentAttachment(outRef, f.getName(), f.getUrl(), f.getSize()));
                        String refNote = "\n[输出文件引用] " + outRef + " = " + f.getName()
                                + "（后续工具需要这个文件时，file 参数传 " + outRef + "）";
                        toolOutput = (toolOutput == null ? "" : toolOutput) + refNote;
                    }
                }
            } catch (Exception e) {
                // 异常消息可能为 null：绝不能拼出「工具执行失败：null」
                String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                toolError = detail;
                toolOutput = "工具执行失败：" + detail;
                log.warn("[agent] 工具执行失败 tool={}", toolCode, e);
            }
            // 成功与否只看结构化结果，不解析字符串前缀
            boolean ok = toolResultRef != null && toolResultRef.isSuccess() && toolError == null;
            boolean rateLimited = toolResultRef != null
                    && "WEB_RATE_LIMITED".equals(toolResultRef.getErrorCode());
            if (ok) {
                consecutiveFailures = 0;
            } else if (!rateLimited) {
                // 限流是「本轮/当日额度用尽」，不是坏工具；不能因此中断整个研究循环
                consecutiveFailures++;
            }
            long cost = System.currentTimeMillis() - toolStart;

            onFrame.accept(frame(FRAME_TOOL, tool.getName() + "（" + tool.getCode() + "）耗时 " + cost + "ms"));

            // 记录这一步（落库用）
            AgentStep stepRecord = new AgentStep();
            stepRecord.setSeq(steps.size() + 1);
            stepRecord.setThought(humanizeFileRefs(action.getThought(), attachments));
            stepRecord.setTool(tool.getCode());
            stepRecord.setArgs(argsJson(action));
            stepRecord.setCostMs(cost);
            steps.add(stepRecord);
            // 每完成一步就回填：任何异常路径（含 AI 超时/断连）都能保留已执行步骤
            stepsRef.set(new ArrayList<>(steps));

            // 工具结果回灌前截断（防 token 爆炸）
            String forModel = toolOutput;
            boolean truncated = false;
            if (forModel != null && forModel.length() > Constants.AGENT_TOOL_RESULT_MAX_CHARS) {
                int beforeTokens = com.example.aitools.common.TokenEstimator.estimate(forModel);
                forModel = forModel.substring(0, Constants.AGENT_TOOL_RESULT_MAX_CHARS) + "…（结果已截断）";
                truncated = true;
                log.info("[agent] 工具结果截断 tool={} 原 {} 字符（约 {} tokens）→ 保留 {} 字符",
                        tool.getCode(), toolOutput.length(), beforeTokens, Constants.AGENT_TOOL_RESULT_MAX_CHARS);
            }
            onFrame.accept(forModel == null ? "" : forModel);
            onFrame.accept(frame(FRAME_TOOL_END, truncated ? "已截断" : ""));

            stepRecord.setOutput(forModel);
            stepRecord.setOutputTruncated(truncated);
            if (!ok) {
                stepRecord.setErrorMsg(toolError == null ? toolOutput : toolError);
            }

            // 注意：失败也要标「失败」，否则模型看到「成功 + 工具执行失败：…」会自相矛盾
            messages.add(message("user", "[工具结果] tool=" + tool.getCode() + " "
                    + (ok ? (truncated ? "成功（结果已截断）" : "成功")
                    : (rateLimited ? "限流" : "失败")) + "\n" + forModel));

            lastToolOutput = toolOutput;
            if (consecutiveFailures >= Constants.AGENT_MAX_CONSECUTIVE_FAILURES) {
                log.warn("[agent] 连续 {} 次工具执行失败，提前收尾 runId={}", consecutiveFailures, runId);
                break;
            }
            step++;
        }

        // 步数用尽：把已有的工具结果交给模型做最后总结（再给一次机会出 final）
        String raw = aiClient.chatMessages(messages, cred, agentAiConfig.getTimeoutSeconds());
        AgentAction action = AgentActionParser.parse(raw);
        String answer = (action != null && action.getOutput() != null && !action.getOutput().isBlank())
                ? action.getOutput()
                : null;
        boolean exhaustedFailed = false;
        if (answer == null) {
            // 步数用尽：能用就先交付，不能就给清楚的原因 —— 别只丢一句「未得出结论」
            if (runFiles != null && !runFiles.isEmpty()) {
                StringBuilder sb = new StringBuilder("步数用尽（")
                        .append(Constants.AGENT_MAX_STEPS)
                        .append(" 步），但已生成的文件先给你，可直接下载：\n");
                for (Map<String, Object> f : runFiles) {
                    sb.append("- ").append(f.getOrDefault("name", "文件")).append("：")
                            .append(f.getOrDefault("url", "")).append('\n');
                }
                sb.append("\n如需继续调整（页数、措辞、版式），告诉我改哪一块即可。");
                answer = sb.toString();
                log.info("[agent] 步数用尽但有产物，按交付处理 runId={} files={}", runId, runFiles.size());
            } else {
                String reason = lastToolOutput == null ? "没有得到可用的工具结果"
                        : lastToolOutput.replace("工具执行失败：", "").strip();
                answer = "这次没能产出文件，原因：" + reason
                        + "\n可以换个说法、减少页数，或把要求说得更具体后再试。";
                exhaustedFailed = true;
            }
        }
        onFrame.accept(frame(FRAME_ANSWER, ""));
        onFrame.accept(answer);
        onFrame.accept(frame(FRAME_DONE, ""));
        if (finalAnswer != null) {
            finalAnswer.set(answer);
        }
        if (stepsRef != null) {
            stepsRef.set(new ArrayList<>(steps));
        }
        // 终态只写一次：无产物 → 失败并落 70010；模型给了答案或有产物 → 完成。
        // 旧实现先 fail 再无条件 complete，70010 永远不会出现在数据库里。
        if (exhaustedFailed) {
            failRunRecord(runId, com.example.aitools.common.ResultCode.AGENT_STEPS_EXCEEDED.getMessage(),
                    steps, start);
        } else {
            completeRunRecord(runId, answer, steps, start);
        }
        log.info("[agent] 步数用尽，返回兜底结论 runId={} step={} cost={}ms",
                runId, step, System.currentTimeMillis() - start);
        return runId;
    }

    // ==================== 取消 ====================

    @Override
    public boolean cancel(Long userId, String runId) {
        return cancel(userId, runId, CANCEL_REASON_USER);
    }

    @Override
    public boolean cancel(Long userId, String runId, String reason) {
        if (runId == null || runId.isBlank()) {
            return false;
        }
        // 只允许取消「自己且正在运行」的：先查库确认归属，再置标志
        AgentRun run = agentRunMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentRun>()
                        .eq(AgentRun::getRunId, runId)
                        .eq(AgentRun::getUserId, userId)
                        .last("LIMIT 1"));
        if (run == null) {
            return false;
        }
        AtomicReference<String> signal = runningAgents.get(runId);
        if (signal == null) {
            // 已经跑完了（或正在收尾）→ 没有可取消的运行
            return false;
        }
        // 先到先得：用户取消与超时同时到达时，以先登记的为准，不覆盖原因
        String why = reason == null || reason.isBlank() ? CANCEL_REASON_USER : reason;
        boolean accepted = signal.compareAndSet(null, why);
        log.info("[agent] 收到取消请求 runId={} reason={} accepted={}", runId, why, accepted);
        return accepted;
    }

    /** 取消原因 → 终态语义：超时按失败处理，用户取消按已取消处理 */
    private static AgentTerminalException cancelException(String reason) {
        boolean timeout = CANCEL_REASON_TIMEOUT.equals(reason);
        return new AgentTerminalException(
                timeout ? AgentRunStatusEnum.FAILED : AgentRunStatusEnum.CANCELLED,
                timeout ? com.example.aitools.common.ResultCode.AGENT_TIMEOUT
                        : com.example.aitools.common.ResultCode.AGENT_CANCELLED,
                timeout ? "运行超时，已停止" : "已取消");
    }

    /** 取消收尾：记录标「已取消」（不是「失败」——用户主动停的） */
    private void cancelRunRecord(String runId, List<AgentStep> steps, long start) {
        updateRunRecord(runId, AgentRunStatusEnum.CANCELLED, null, null, steps, start);
    }

    // ==================== 运行记录 ====================

    /** 建「运行中」记录 */
    private String createRunRecord(Long userId, String goal) {
        AgentRun run = new AgentRun();
        run.setRunId(UUID.randomUUID().toString().replace("-", ""));
        run.setUserId(userId);
        run.setGoal(goal);
        run.setStatus(AgentRunStatusEnum.RUNNING.getCode());
        run.setStepCount(0);
        run.setDuration(0);
        run.setSteps("[]");
        run.setHeartbeatAt(LocalDateTime.now());
        run.setDr(com.example.aitools.common.Constants.DR_NORMAL);
        agentRunMapper.insert(run);
        return run.getRunId();
    }

    /** 成功收尾 */
    private void completeRunRecord(String runId, String finalOutput,
                                   List<AgentStep> steps, long start) {
        updateRunRecord(runId, AgentRunStatusEnum.COMPLETED, finalOutput, null, steps, start);
    }

    /** 失败收尾 */
    private void failRunRecord(String runId, String errorMsg, List<AgentStep> steps, long start) {
        updateRunRecord(runId, AgentRunStatusEnum.FAILED, null, errorMsg, steps, start);
    }

    /**
     * 终态落库：失败立即重试一次。
     * <p>
     * 若两次都失败，记录会停在 RUNNING —— 由 {@code AgentRunRecovery} 的周期扫描兜底收尾，
     * 不会永久悬挂（DB 抖动是瞬时故障，重试一次覆盖绝大多数情况）。
     */
    private void updateRunRecord(String runId, AgentRunStatusEnum status, String finalOutput,
                                  String errorMsg, List<AgentStep> steps, long start) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                doUpdateRunRecord(runId, status, finalOutput, errorMsg, steps, start);
                return;
            } catch (Exception e) {
                if (attempt >= 2) {
                    log.warn("[agent] 运行记录落库失败（已重试一次）runId={} status={}", runId, status, e);
                    return;
                }
                log.warn("[agent] 运行记录落库失败，120ms 后重试 runId={}: {}", runId, e.getMessage());
                try {
                    Thread.sleep(120L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private boolean doUpdateRunRecord(String runId, AgentRunStatusEnum status, String finalOutput,
                                      String errorMsg, List<AgentStep> steps, long start) {
        AgentRun run = new AgentRun();
        run.setRunId(runId);
        run.setStatus(status.getCode());
        run.setFinalOutput(finalOutput);
        run.setErrorMsg(errorMsg == null ? null
                : (errorMsg.length() > 500 ? errorMsg.substring(0, 500) : errorMsg));
        run.setStepCount(steps == null ? 0 : steps.size());
        run.setDuration((int) (System.currentTimeMillis() - start));
        run.setSteps(com.example.aitools.agent.AgentStepsCodec.toJson(steps));
        run.setFinishedAt(LocalDateTime.now());
        // 终态只能从「运行中」进入：后到的写入（兜底 catch / 重复收尾）一律不生效，
        // 避免「先写 CANCELLED 又被覆盖成 FAILED」这类回写。
        int n = agentRunMapper.update(run, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<AgentRun>()
                .eq(AgentRun::getRunId, runId)
                .eq(AgentRun::getStatus, AgentRunStatusEnum.RUNNING.getCode()));
        if (n == 0) {
            log.warn("[agent] 运行记录已是终态或不存在，跳过写入 runId={} status={}", runId, status);
        }
        return n > 0;
    }

    /** 心跳：运行中的记录每步刷新一次，供周期回收判断是否还活着（失败只告警） */
    private void touchRun(String runId) {
        try {
            agentRunMapper.update(null,
                    new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<AgentRun>()
                            .eq(AgentRun::getRunId, runId)
                            .eq(AgentRun::getStatus, AgentRunStatusEnum.RUNNING.getCode())
                            .set(AgentRun::getHeartbeatAt, LocalDateTime.now()));
        } catch (Exception e) {
            log.warn("[agent] 心跳写入失败 runId={}: {}", runId, e.getMessage());
        }
    }

    /** 工具参数 → JSON 字符串（存步骤用） */
    private String argsJson(AgentAction action) {
        if (action.getArgs() == null || action.getArgs().isEmpty()) {
            return null;
        }
        try {
            return MAPPER.writeValueAsString(action.getArgs());
        } catch (Exception e) {
            return action.getArgs().toString();
        }
    }

    // ==================== 历史查询 ====================

    @Override
    public List<AgentRunVO> listRuns(Long userId, int limit) {
        int max = Math.min(Math.max(limit, 1), 50);
        List<AgentRun> runs = agentRunMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentRun>()
                        .eq(AgentRun::getUserId, userId)
                        .eq(AgentRun::getDr, com.example.aitools.common.Constants.DR_NORMAL)
                        .orderByDesc(AgentRun::getId)
                        .last("LIMIT " + max));
        List<AgentRunVO> list = new ArrayList<>();
        for (AgentRun r : runs) {
            list.add(toVO(r, false));
        }
        return list;
    }

    @Override
    public AgentRunVO getRun(Long userId, String runId) {
        if (runId == null || runId.isBlank()) {
            return null;
        }
        AgentRun r = agentRunMapper.selectOne(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AgentRun>()
                        .eq(AgentRun::getRunId, runId)
                        .eq(AgentRun::getUserId, userId)
                        .eq(AgentRun::getDr, com.example.aitools.common.Constants.DR_NORMAL)
                        .last("LIMIT 1"));
        return r == null ? null : toVO(r, true);
    }

    private AgentRunVO toVO(AgentRun r, boolean withSteps) {
        AgentRunVO vo = new AgentRunVO();
        vo.setRunId(r.getRunId());
        vo.setGoal(r.getGoal());
        vo.setStatus(r.getStatus());
        vo.setStatusLabel(AgentRunStatusEnum.labelOf(r.getStatus() == null ? 0 : r.getStatus()));
        vo.setFinalOutput(r.getFinalOutput());
        vo.setStepCount(r.getStepCount());
        vo.setDuration(r.getDuration());
        vo.setErrorMsg(r.getErrorMsg());
        vo.setCreateTime(r.getCreateTime() == null ? null : r.getCreateTime().format(FMT));
        vo.setFinishedAt(r.getFinishedAt() == null ? null : r.getFinishedAt().format(FMT));
        if (withSteps) {
            vo.setSteps(com.example.aitools.agent.AgentStepsCodec.fromJson(r.getSteps()));
        }
        return vo;
    }



    /**
     * 解析工具入参。
     * <p>
     * <b>附件只能引用 ID</b>：模型不知道服务器本地路径，也不该知道。
     * 它给 {@code args.file = "file_1"}，这里换成真实的文件标识；
     * 给不出对应的附件 → 报错并回灌，让模型改用别的做法。
     */
    /** 用户要求的总页数（"做一份 8 页…"）；没说就返回 null，不做校验 */
    static Integer pageRequirement(String goal) {
        if (goal == null) {
            return null;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{1,2})\\s*页").matcher(goal);
        if (!m.find()) {
            return null;
        }
        int n = Integer.parseInt(m.group(1));
        return n >= 1 && n <= 60 ? n : null;
    }

    /**
     * 页数验收：用户要求 N 页而成稿只有 M 页时，返回打回原因；否则 null。
     */
    static String pageShortfall(Integer expectedPages, String toolCode, String toolOutput) {
        if (expectedPages == null || !AgentToolCatalog.TOOL_PPTX_BUILD.equals(toolCode)) {
            return null;
        }
        Integer got = pagesIn(toolOutput);
        if (got == null) {
            // 回执里没有「共 N 页」：验收实际不可用，但直接拒会影响既有渲染器，先告警
            log.warn("[agent] 页数验收不可用：回执中没有「共 N 页」tool={} expected={}", toolCode, expectedPages);
            return null;
        }
        if (got >= expectedPages) {
            return null;
        }
        return "页数不足 —— 要求 " + expectedPages + " 页，成稿只有 " + got
                + " 页。请一页一个观点补齐到 " + expectedPages + " 页（或删掉过长的单页内容）后重新调用 pptx-build";
    }

    /** 从 pptx-build 的回执里取「共 N 页」 */
    static Integer pagesIn(String toolOutput) {
        if (toolOutput == null) {
            return null;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("共\\s*(\\d+)\\s*页").matcher(toolOutput);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }




    /** files 可能是数组、JSON 数组字符串或逗号串，统一拆成引用列表 */
    private static List<String> refsOf(Object v) {
        List<String> out = new java.util.ArrayList<>();
        if (v == null) {
            return out;
        }
        if (v instanceof java.util.Collection<?> col) {
            for (Object o : col) {
                if (o != null && !String.valueOf(o).isBlank()) {
                    out.add(String.valueOf(o).trim());
                }
            }
            return out;
        }
        String s = String.valueOf(v).trim();
        if (s.startsWith("[")) {
            try {
                for (com.fasterxml.jackson.databind.JsonNode n : MAPPER.readTree(s)) {
                    if (!n.asText("").isBlank()) {
                        out.add(n.asText().trim());
                    }
                }
                return out;
            } catch (Exception e) {
                throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                        "files 不是合法数组：" + s);
            }
        }
        for (String part : s.split("[,，]")) {
            if (!part.isBlank()) {
                out.add(part.trim());
            }
        }
        return out;
    }

    /** 任意参数对象 → JSON 字符串（办公工具用） */
    private static String toJson(Object v) {
        try {
            return MAPPER.writeValueAsString(v);
        } catch (Exception e) {
            return String.valueOf(v);
        }
    }


    /**
     * 把一份产物并入本轮的产物列表：**同名只留最后一份**。
     * <p>
     * 模型有时会把同一个构建工具（如 pptx-build）连调两次：第一次已成功、第二次只是改了内容，
     * 两次都推文件帧会在界面上出现两张同名的下载卡。这里按文件名合并，后到的覆盖先到的。
     */
    static void mergeRunFile(List<Map<String, Object>> files, String url, String name, Long size) {
        if (files == null) {
            return;
        }
        files.removeIf(o -> name != null && name.equals(o.get("name")));
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("url", url);
        item.put("name", name);
        item.put("size", size);
        files.add(item);
    }

    private String resolveInput(AgentToolCatalog.AgentTool tool, AgentAction action,
                                List<AgentAttachment> attachments, List<AgentAttachment> generatedAttachments,
                                String fallbackText) {
        Map<String, Object> args = action.getArgs() == null ? Map.of() : action.getArgs();
        List<AgentAttachment> allAttachments = new ArrayList<>();
        if (attachments != null) allAttachments.addAll(attachments);
        if (generatedAttachments != null) allAttachments.addAll(generatedAttachments);

        if (tool.needsFile()) {
            String fileRef = str(args.get("file"));
            if (fileRef == null) {
                fileRef = str(args.get("filename"));
            }
            if (fileRef == null) {
                fileRef = str(args.get("path"));
            }
            if (fileRef == null) {
                // pdf-merge 这类多文件工具：模型常只传 files=[a,b]，取第一个当主输入
                List<String> fromFiles = refsOf(args.get("files"));
                if (!fromFiles.isEmpty()) {
                    fileRef = fromFiles.get(0);
                }
            }
            if (fileRef == null) {
                throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                        "工具 " + tool.getCode() + " 需要文件参数（args.file）");
            }
            AgentAttachment att = findAttachment(fileRef, allAttachments);
            if (att == null) {
                throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                        "附件不存在：" + fileRef + "（可用附件：" + describeAttachmentIds(allAttachments) + "）");
            }
            return att.getFileRef();
        }

        // web-search：参数是 query，不是通用 text
        if (AgentToolCatalog.TOOL_WEB_SEARCH.equals(tool.getCode())) {
            String query = str(args.get("query"));
            if (query == null || query.isBlank()) {
                query = str(args.get("text"));
            }
            if (query != null && !query.isBlank()) {
                return query;
            }
            throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                    "工具 web-search 需要搜索词（args.query）");
        }

        // web-read：参数是 url
        if (AgentToolCatalog.TOOL_WEB_READ.equals(tool.getCode())) {
            String url = str(args.get("url"));
            if (url == null || url.isBlank()) {
                url = str(args.get("text"));
            }
            if (url != null && !url.isBlank()) {
                return url;
            }
            throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                    "工具 web-read 需要网页 URL（args.url）");
        }

        // read-skill：参数是技能编码（args.skill），不是「要处理的文字」
        if (AgentToolCatalog.TOOL_READ_SKILL.equals(tool.getCode())) {
            String name = str(args.get("skill"));
            if (name == null || name.isBlank()) {
                name = str(args.get("text"));
            }
            if (name != null && !name.isBlank()) {
                return name;
            }
            throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                    "工具 read-skill 需要技能编码（args.skill）");
        }

        // pptx-build：输入是 deck JSON，空串要当成「没给」，别掉进通用的「需要文字参数」
        if (AgentToolCatalog.TOOL_PPTX_BUILD.equals(tool.getCode())) {
            String deck = str(args.get("deck"));
            if (deck == null || deck.isBlank()) {
                deck = str(args.get("deckJson"));
            }
            if (deck != null && deck.isBlank()) {
                deck = null;
            }
            if (deck != null) {
                return deck;
            }
            if (fallbackText != null && fallbackText.trim().startsWith("{")) {
                return fallbackText;
            }
            throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                    "工具 pptx-build 的 deck 是空的：请把完整 deck 对象放进 args.deck（含 theme 与 slides 数组），"
                            + "不要传空字符串");
        }

        // 文本工具：优先用模型给的 text；没给就用上一步的工具结果（模型说「总结一下」时不用重复喂原文）
        String text = str(args.get("text"));
        if (text != null && !text.isBlank()) {
            return text;
        }
        // 上一轮是报错就别当内容喂回去（否则「工具执行失败：…」会被当成 deck 再解析一次）
        if (fallbackText != null && !fallbackText.isBlank()
                && !fallbackText.startsWith("工具执行失败")
                && !fallbackText.startsWith("deck JSON")
                && !fallbackText.startsWith("渲染失败")) {
            return fallbackText;
        }
        throw ErrorFactory.of(com.example.aitools.common.ResultCode.PARAM_ERROR,
                "工具 " + tool.getCode() + " 需要文字参数（args.text）");
    }

    /**
     * 按 ID 或文件名找附件。
     */
    private AgentAttachment findAttachment(String ref, List<AgentAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return null;
        }
        for (AgentAttachment a : attachments) {
            if (a.getId() != null && a.getId().equalsIgnoreCase(ref)) {
                return a;
            }
        }
        for (AgentAttachment a : attachments) {
            if (a.getFileName() != null && a.getFileName().equalsIgnoreCase(ref)) {
                return a;
            }
        }
        for (AgentAttachment a : attachments) {
            if (a.getFileRef() != null && a.getFileRef().equals(ref)) {
                return a;
            }
        }
        return null;
    }

    private String describeAttachmentIds(List<AgentAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return "无";
        }
        List<String> ids = new ArrayList<>();
        for (AgentAttachment a : attachments) {
            ids.add(a.getId());
        }
        return String.join(", ", ids);
    }

    /**
     * 解析调用凭据：用户显式选了模型就按 modelCode 查，否则走默认三级回退。
     */
    private ResolvedCredential resolveCred(Long userId, String modelCode) {
        try {
            if (modelCode != null && !modelCode.isBlank()) {
                credentialResolver.requireCapability(modelCode, "text");
                return credentialResolver.resolveByModelCode(userId, modelCode, null);
            }
            // 未选模型：环境变量里配了智能体专用 key 就直接用（OpenCode Go 套餐）
            if (agentAiConfig != null && agentAiConfig.isEnabled()) {
                return new ResolvedCredential(
                        agentAiConfig.getApiKey(),
                        agentAiConfig.getApiUrl(),
                        agentAiConfig.getModel(),
                        "opencode",
                        "env_default");
            }
            return credentialResolver.resolve(userId, "text", null);
        } catch (BusinessException e) {
            // 模型不存在 / 能力不匹配 / 凭据无效 —— 归到智能体自己的错误码，
            // 前端才能给出「所选模型不可用，请重新选择」而不是笼统的参数错误
            throw ErrorFactory.of(com.example.aitools.common.ResultCode.AGENT_MODEL_UNAVAILABLE,
                    e.getMessage() == null ? "所选模型不可用，请重新选择" : e.getMessage());
        }
    }

    private Map<String, String> message(String role, String content) {
        Map<String, String> m = new HashMap<>();
        m.put("role", role);
        m.put("content", content == null ? "" : content);
        return m;
    }

    private String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    /** 过程帧：{@code --- [内容] ---}（与项目现有 SSE 标记格式一致） */
    /** 压缩后保留的最近原文条数 */
    private static final int CTX_KEEP_RECENT = 6;
    /** 未压缩消息数达到该值时强制压缩 */
    private static final int CTX_MAX_UNCOMPRESSED = 20;

    /**
     * 上下文压缩：占比 ≥60% 或 未压缩消息 ≥20 条时，把较早的消息压成摘要。
     * <p>
     * 保留最近 {@value #CTX_KEEP_RECENT} 条原文保证连贯；摘要写回会话，后续注入时替代原文。
     */
    private void maybeCompressContext(Long userId, com.example.aitools.entity.AgentSession session,
                                      ResolvedCredential cred) {
        int total = session.getMessageCount() == null ? 0 : session.getMessageCount();
        int summarized = session.getSummarizedSeq() == null ? 0 : session.getSummarizedSeq();
        int uncompressed = total - summarized;
        if (uncompressed <= CTX_KEEP_RECENT) {
            return;
        }
        List<com.example.aitools.vo.AgentMessageVO> all =
                agentSessionService.messages(userId, session.getSessionId(), 500);

        // 估算整个会话（摘要 + 全部消息）的占用
        int tokens = com.example.aitools.common.TokenEstimator.estimate(session.getSummary());
        for (com.example.aitools.vo.AgentMessageVO m : all) {
            tokens += com.example.aitools.common.TokenEstimator.estimate(m.getContent());
        }
        int percent = (int) Math.round(tokens * 100.0 / Constants.AGENT_CONTEXT_WINDOW_TOKENS);
        boolean need = percent >= Constants.AGENT_CONTEXT_WARN_PERCENT || uncompressed >= CTX_MAX_UNCOMPRESSED;
        if (!need) {
            return;
        }

        int cutoff = total - CTX_KEEP_RECENT;
        if (cutoff <= summarized) {
            return;
        }

        StringBuilder transcript = new StringBuilder();
        if (session.getSummary() != null && !session.getSummary().isBlank()) {
            transcript.append("[此前摘要]\n").append(session.getSummary()).append("\n\n");
        }
        for (com.example.aitools.vo.AgentMessageVO m : all) {
            if (m.getSeq() == null || m.getSeq() <= summarized || m.getSeq() > cutoff) {
                continue;
            }
            transcript.append("user".equals(m.getRole()) ? "用户：" : "助手：")
                    .append(m.getContent() == null ? "" : m.getContent()).append('\n');
        }
        if (transcript.length() == 0) {
            return;
        }
        try {
            String summary = aiClient.chat(
                    "你负责压缩对话上下文。把给定对话压缩成不超过 300 字的中文摘要，"
                            + "保留用户目标、已确认的事实、关键结论与待办；不要编造，不要输出多余说明。",
                    transcript.toString(), cred, agentAiConfig.getTimeoutSeconds());
            agentSessionService.updateSummary(session, summary == null ? "" : summary.trim(), cutoff);
            log.info("[agent] 上下文已压缩 sessionId={} 压缩到 seq={} 摘要长度={}（占比 {}%）",
                    session.getSessionId(), cutoff,
                    summary == null ? 0 : summary.length(), percent);
        } catch (Exception e) {
            // 压缩失败不影响本次运行：退化为携带全量历史
            log.warn("[agent] 上下文压缩失败，本次按全量历史执行 sessionId={}: {}",
                    session.getSessionId(), e.getMessage());
        }
    }

    /** 新建会话并返回 */
    private com.example.aitools.entity.AgentSession createAndGetSession(Long userId) {
        com.example.aitools.vo.AgentSessionVO vo = agentSessionService.create(userId);
        return agentSessionService.requireSession(userId, vo.getSessionId());
    }

    /** 把历史消息注入上下文：摘要（若有） + summarizedSeq 之后的历史原文 */
    private void appendHistoryContext(List<Map<String, String>> messages, Long userId,
                                      com.example.aitools.entity.AgentSession session, int currentGoalSeq) {
        if (session.getSummary() != null && !session.getSummary().isBlank()) {
            messages.add(message("system", "【本会话此前对话摘要】\n" + session.getSummary()));
        }
        List<com.example.aitools.vo.AgentMessageVO> history =
                agentSessionService.messages(userId, session.getSessionId(), 50);
        int summarized = session.getSummarizedSeq() == null ? 0 : session.getSummarizedSeq();
        for (com.example.aitools.vo.AgentMessageVO h : history) {
            if (h.getSeq() == null || h.getSeq() <= summarized) continue;
            // 本次目标单独作为最后一条 user 消息加入，这里排除
            if (h.getSeq() >= currentGoalSeq) continue;
            String content = h.getContent();
            if ("user".equals(h.getRole())) {
                content = appendHistoryFiles(content, h.getMeta());
            }
            messages.add(message(h.getRole(), content));
        }
    }

    /** 会话里最后一条用户消息（重新生成时复用它的目标与附件） */
    private com.example.aitools.vo.AgentMessageVO findLastUserMessage(
            Long userId, com.example.aitools.entity.AgentSession session) {
        List<com.example.aitools.vo.AgentMessageVO> list =
                agentSessionService.messages(userId, session.getSessionId(), 50);
        for (int i = list.size() - 1; i >= 0; i--) {
            if ("user".equals(list.get(i).getRole())) {
                return list.get(i);
            }
        }
        return null;
    }

    /** 从 user 消息的 meta.files 还原附件（file_1 / file_2 … 顺序与当初一致） */
    private List<AgentAttachment> attachmentsFromMeta(String meta) {
        List<AgentAttachment> out = new ArrayList<>();
        if (meta == null || meta.isBlank()) {
            return out;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode files =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(meta).path("files");
            if (!files.isArray()) {
                return out;
            }
            int i = 0;
            for (com.fasterxml.jackson.databind.JsonNode f : files) {
                String url = f.path("url").asText("");
                if (url.isBlank()) {
                    continue;
                }
                String name = f.path("name").asText("附件" + (i + 1));
                // 会话里存的是当初的签名 URL，早就过期了；恢复时重签
                String fresh = fileStorageService.signUrl(url);
                if (fresh != null && fresh.startsWith("http")) {
                    url = fresh;
                }
                out.add(new AgentAttachment("file_" + (i + 1), name, url, null));
                i++;
            }
        } catch (Exception e) {
            log.warn("[agent] 从消息 meta 还原附件失败: {}", e.getMessage());
        }
        return out;
    }

    /** 把 file_1 这类内部 ID 换成真实文件名（仅用于展示给用户看） */
    private String humanizeFileRefs(String text, List<AgentAttachment> attachments) {
        if (text == null || attachments == null || attachments.isEmpty()) {
            return text;
        }
        String out = text;
        for (AgentAttachment a : attachments) {
            if (a.getId() == null || a.getFileName() == null) {
                continue;
            }
            out = out.replaceAll("\\b" + java.util.regex.Pattern.quote(a.getId()) + "\\b",
                    java.util.regex.Matcher.quoteReplacement(a.getFileName()));
        }
        return out;
    }
    /** user 消息的 meta：记录本次附件，供历史回放展示 */
    /**
     * 本轮 user 消息：把附件清单**贴在用户原话后面**。
     * 只放 system 提示词里，模型经常视而不见 → 明明带了图却回答“没有收到文件”。
     */
    private String buildUserTurn(String goal, List<AgentAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return goal;
        }
        StringBuilder sb = new StringBuilder(goal == null ? "" : goal);
        sb.append("\n\n【本条消息附带的附件】\n");
        for (AgentAttachment a : attachments) {
            sb.append("- ").append(a.getId()).append("：").append(a.getFileName())
                    .append("（").append(kindOf(a.getFileName())).append("）\n");
        }
        sb.append("（以上附件已收到，不要回答“没有收到文件/图片”；需要读取时用上面的附件 ID 调用对应工具。）");
        return sb.toString();
    }

    /** 历史 user 消息补一句附件名，便于多轮追问“那张图” */
    private String appendHistoryFiles(String content, String meta) {
        if (meta == null || meta.isBlank()) {
            return content;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode files =
                    new com.fasterxml.jackson.databind.ObjectMapper().readTree(meta).path("files");
            if (!files.isArray() || files.isEmpty()) {
                return content;
            }
            StringBuilder names = new StringBuilder();
            for (com.fasterxml.jackson.databind.JsonNode f : files) {
                if (names.length() > 0) {
                    names.append("、");
                }
                names.append(f.path("name").asText("附件"));
            }
            return (content == null ? "" : content) + "\n（附件：" + names + "）";
        } catch (Exception e) {
            return content;
        }
    }

    /** 按扩展名粗判附件类型（只用于给模型看的描述） */
    private String kindOf(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.matches(".*\\.(png|jpg|jpeg|bmp|webp|gif)$")) {
            return "图片";
        }
        if (n.matches(".*\\.(mp3|wav|m4a|aac|amr|flac|ogg)$")) {
            return "音频";
        }
        return "文档";
    }

    private String buildUserMeta(List<AgentAttachment> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return null;
        }
        List<Map<String, Object>> files = new ArrayList<>();
        for (AgentAttachment a : attachments) {
            Map<String, Object> f = new HashMap<>();
            f.put("name", a.getFileName());
            f.put("url", a.getFileRef());
            files.add(f);
        }
        Map<String, Object> meta = new HashMap<>();
        meta.put("files", files);
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(meta);
        } catch (Exception e) {
            return null;
        }
    }

    /** assistant 消息的 meta（运行信息，供回放展示） */
    private String buildAssistantMeta(String runId, long durationMs,
                                      List<com.example.aitools.agent.dto.AgentStep> steps,
                                      List<String> images) {
        return buildAssistantMeta(runId, durationMs, steps, images, null);
    }

    private String buildAssistantMeta(String runId, long durationMs,
                                      List<com.example.aitools.agent.dto.AgentStep> steps,
                                      List<String> images,
                                      List<Map<String, Object>> files) {
        Map<String, Object> meta = new HashMap<>();
        meta.put("runId", runId);
        meta.put("duration", durationMs);
        if (images != null && !images.isEmpty()) meta.put("images", images);
        if (files != null && !files.isEmpty()) meta.put("files", files);
        // 步骤落库：重新打开会话时据此回放任务规划
        if (steps != null) meta.put("steps", steps);
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(meta);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 打印当前上下文的估算占用。
     * <p>
     * 只读不改：不做任何裁剪，避免影响执行语义。
     * 占比超过 {@link Constants#AGENT_CONTEXT_WARN_PERCENT} 时打 WARN，提示需要考虑压缩策略。
     */
    private int logContextUsage(String runId, int step, List<Map<String, String>> messages) {
        int tokens = com.example.aitools.common.TokenEstimator.estimateMessages(messages);
        int window = Constants.AGENT_CONTEXT_WINDOW_TOKENS;
        int percent = window <= 0 ? 0 : (int) Math.round(tokens * 100.0 / window);
        log.info("[agent] 上下文占用 runId={} step={} messages={} ≈{} tokens（窗口 {}k 的 {}%）",
                runId, step, messages.size(), tokens, window / 1000, percent);
        if (percent >= Constants.AGENT_CONTEXT_WARN_PERCENT) {
            log.warn("[agent] 上下文占比 {}% 已达阈值 {}%，建议启用摘要压缩或滑动窗口 runId={}",
                    percent, Constants.AGENT_CONTEXT_WARN_PERCENT, runId);
        }
        return tokens;
    }

    private String frame(String prefix, String content) {
        String body = content == null ? "" : content.replace("\r", " ").replace("\n", " ");
        return "--- [" + prefix + (body.isEmpty() ? "" : ":" + body) + "] ---";
    }
}
