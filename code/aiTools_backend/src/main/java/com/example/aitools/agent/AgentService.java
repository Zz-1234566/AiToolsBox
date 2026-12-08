package com.example.aitools.agent;

import com.example.aitools.vo.AgentRunVO;

import java.util.List;
import java.util.function.Consumer;

/**
 * 智能体服务。
 *
 * <p>智能体与工作流的分工：工作流是**用户预先编排**的 DAG，
 * 智能体是**LLM 运行时决策**的循环 —— 用户只给目标，模型自己决定调哪个工具、调几次。
 */
public interface AgentService {

    /**
     * 跑一次智能体。
     *
     * <p>通过 {@code onFrame} 回调推送过程帧（格式见各帧常量），
     * 便于 Controller 直接接到 SSE 上。
     * <p>
     * <b>运行记录会自动落库</b>（{@code sys_agent_run}）：开始时建一条「运行中」，
     * 结束时更新为成功 / 失败 / 已取消（含每一步的明细）。
     *
     * @param userId      发起用户
     * @param sessionId   会话ID（可为空：为空时自动新建会话，并通过 {@code FRAME_SESSION} 下发）
     * @param goal        用户目标
     * @param attachments 附件（可为空）
     * @param modelCode   用户选定的模型编码（BYOK）；为空走默认凭据
     * @param onFrame     过程帧回调
     * @return 本次运行的 runId
     */
    String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
               String modelCode, Consumer<String> onFrame);

    /**
     * 跑一次智能体（支持重新生成）。
     *
     * @param regenerate true=重新生成：不新增 user 消息，复用会话最后一条用户消息及其附件
     */
    String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
               String modelCode, boolean regenerate, Consumer<String> onFrame);

    /**
     * 跑一次智能体（支持重新生成 + 用户指定技能）。
     *
     * @param skillCode 用户手动选择的技能编码；为空 = 由模型自行判断
     */
    String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
               String modelCode, String skillCode, boolean regenerate, Consumer<String> onFrame);

    /**
     * 同 {@link #run} 的 8 参版本，额外带用户选定的主题。
     *
     * @param themeCode 用户选定的视觉主题（03–08）；为空 = 模型自选
     */
    String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
               String modelCode, String skillCode, String themeCode, boolean regenerate,
               Consumer<String> onFrame);

    /**
     * 同 {@link #run} 的 9 参版本，额外带文档样式。
     *
     * @param docStyleCode 用户选定的文档样式（academic/official/business/technical）；为空 = 默认学术论文
     */
    String run(Long userId, String sessionId, String goal, List<AgentAttachment> attachments,
               String modelCode, String skillCode, String themeCode, String docStyleCode,
               boolean regenerate, Consumer<String> onFrame);

    /**
     * 取消一次正在运行的智能体。
     *
     * @param userId 用户 ID（只能取消自己的）
     * @param runId  运行 ID（由首帧 {@code FRAME_RUN} 下发）
     * @return true = 已发出取消信号；false = 该运行不存在或已结束
     */
    boolean cancel(Long userId, String runId);

    /**
     * 带原因的取消：超时由传输层触发，终态应为「失败（运行超时）」而不是「用户已取消」。
     *
     * @param reason {@link #CANCEL_REASON_USER} 或 {@link #CANCEL_REASON_TIMEOUT}
     * @return true = 已发出取消信号；false = 该运行不存在或已结束
     */
    boolean cancel(Long userId, String runId, String reason);

    /** 取消原因：用户主动取消 → 终态 CANCELLED */
    String CANCEL_REASON_USER = "USER";

    /** 取消原因：SSE 超时 → 终态 FAILED（运行超时） */
    String CANCEL_REASON_TIMEOUT = "TIMEOUT";

    /**
     * 我最近的智能体运行记录（不含步骤明细，避免列表响应体膨胀）。
     *
     * @param userId 用户 ID
     * @param limit  条数上限
     */
    List<AgentRunVO> listRuns(Long userId, int limit);

    /**
     * 运行详情（含步骤明细）。
     *
     * @param userId 用户 ID（只能看自己的）
     * @param runId  运行 ID
     * @return 详情；找不到返回 null
     */
    AgentRunVO getRun(Long userId, String runId);

    // ==================== 过程帧格式 ====================
    // 约定与项目现有 SSE 标记一致：`--- [内容] ---`，前端按内容前缀分发。

    /** 帧前缀：开始思考（前端据此插入进行中的步骤并本地计时） */
    String FRAME_THOUGHT_START = "思考开始";
    /** 帧前缀：模型的思考（携带思考文本） */
    String FRAME_THOUGHT = "思考";
    /** 帧前缀：本轮思考耗时（毫秒） */
    String FRAME_THOUGHT_COST = "思考耗时";
    /** 帧前缀：工具开始执行（紧接着前端可就地计时） */
    String FRAME_TOOL_START = "工具开始";
    /** 帧前缀：工具执行结束（携带最终耗时） */
    String FRAME_TOOL = "工具";
    /** 帧前缀：工具结果结束（结果正文是普通 chunk，不带标记） */
    String FRAME_TOOL_END = "工具结果结束";
    /** 帧前缀：最终答案开始（之后的普通 chunk 是答案正文） */
    String FRAME_ANSWER = "答案";
    /** 帧前缀：全部完成 */
    String FRAME_DONE = "完成";
    /** 帧前缀：本次运行的 runId（**第一帧**，前端据此才能调取消） */
    String FRAME_RUN = "运行";
    /** 帧前缀：本次运行所属的会话ID（紧随 runId 下发，前端据此记录/刷新侧边栏） */
    String FRAME_SESSION = "会话";
    /** 帧前缀：上下文占用（格式 {tokens}:{window}，前端换算成百分比展示） */
    String FRAME_CONTEXT = "上下文";
    /** 帧前缀：图片产物（值为可访问 URL，前端渲染预览与下载） */
    String FRAME_IMAGE = "图片";
    /** 文件产物帧：url|文件名 */
    String FRAME_FILE = "文件";
}
