package com.example.aitools.workflow.engine;

import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.common.WorkflowRunStatusEnum;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.workflow.dto.WorkflowNode;
import com.example.aitools.workflow.dto.WorkflowNodeResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;

/**
 * 工作流执行引擎：拓扑分层 + 同层并行 + 数组传递 + 状态机推进。
 * <p>
 * <b>执行模型</b>
 * <pre>
 *   按 deps 拓扑分层：level(节点) = max(上游 level) + 1，源节点 level = 1
 *   同层节点并行执行（上限 Constants.WORKFLOW_MAX_PARALLEL）
 *   上层全部完成才进入下层
 *   单节点输入 = 所有上游输出的「数组拼接」（保持逐项独立，不合并字符串）
 * </pre>
 * <b>数组语义</b>：上游各自输出 N 项，下游收到的是「各项之和」的数组，逐项独立处理，输出等长数组。
 * 例：n1 出 1 项 + n2 出 1 项 → n3 收 2 项 → n3 出 2 项。
 * <p>
 * <b>失败策略</b>：某节点失败 → 其下游标记为「未执行」，其余分支继续跑。整体状态按成功/失败节点数判定。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowEngine {

    private final NodeExecutor nodeExecutor;
    private final com.example.aitools.service.HistoryService historyService;
    private final com.example.aitools.mapper.AiToolMapper aiToolMapper;

    /** 按 toolCode 查工具 id；查不到返回 null（历史记录的 tool_id 允许为空，不阻断流程） */
    private Long workflowToolId(String toolCode) {
        try {
            com.example.aitools.entity.AiTool t = aiToolMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<com.example.aitools.entity.AiTool>()
                            .eq(com.example.aitools.entity.AiTool::getToolCode, toolCode)
                            .eq(com.example.aitools.entity.AiTool::getDr, Constants.DR_NORMAL)
                            .last("LIMIT 1"));
            return t == null ? null : t.getId();
        } catch (Exception e) {
            return null;
        }
    }

    /** 写历史前的输入截断，避免超长文本写库失败 */
    private String truncateForHistory(String input) {
        if (input == null) {
            return null;
        }
        int max = Constants.AI_INPUT_MAX_LENGTH;
        return input.length() <= max ? input : input.substring(0, max);
    }

    /**
     * 取某节点原始文件名数组的第 i 项；取不到（数组为空 / 越界 / 该项为空白）时返回 null。
     * <p>
     * 返回 null 而不是空串，是为了让调用方能区分「有名字」与「没名字」，
     * 从而决定是写原始名还是回落到写 input 本身。
     */
    private String firstNameAt(List<String> names, int i) {
        if (names == null || i < 0 || i >= names.size()) {
            return null;
        }
        String n = names.get(i);
        return (n != null && !n.isBlank()) ? n : null;
    }

    /** 节点级结果状态（复用 WorkflowRunStatusEnum 的编码：2成功 / 4失败） */
    private static final int NODE_SUCCESS = 2;
    private static final int NODE_FAILED = 4;

    /**
     * 执行入口（同步阻塞，调用方负责放到线程池）。
     *
     * @param plan           已校验的执行计划
     * @param sourceInputs   源节点输入：nodeId → 输入数组（文本内容 或 文件路径/dataURL）
     * @param userId         发起用户；为 null 时节点执行不写工具历史
     * @param runId          本次运行 ID（用于把工具历史关联到工作流）；为 null 时按单工具记录
     * @return 执行汇总
     */
    public ExecutionResult execute(WorkflowValidator.Plan plan, Map<String, List<String>> sourceInputs) {
        return execute(plan, sourceInputs, null, null);
    }

    public ExecutionResult execute(WorkflowValidator.Plan plan, Map<String, List<String>> sourceInputs,
                                   Long userId, String runId) {
        return execute(plan, sourceInputs, userId, runId, null);
    }

    /**
     * 执行入口（带源节点输入文件的原始文件名）。
     *
     * @param inputFileNames nodeId → 原始文件名数组，与 sourceInputs 同序；可为 null（老数据/老前端）
     */
    public ExecutionResult execute(WorkflowValidator.Plan plan, Map<String, List<String>> sourceInputs,
                                   Long userId, String runId, Map<String, List<String>> inputFileNames) {
        long start = System.currentTimeMillis();

        Map<String, List<String>> outputsByNode = new HashMap<>(); // 已成功节点的输出
        Map<String, WorkflowNodeResult> results = new LinkedHashMap<>();
        Set<String> failedNodes = new HashSet<>();

        ExecutorService pool = Executors.newFixedThreadPool(
                Math.min(Constants.WORKFLOW_MAX_PARALLEL, Math.max(1, plan.depth())),
                r -> {
                    Thread t = new Thread(r);
                    t.setName("workflow-node-" + t.getId());
                    t.setDaemon(true);
                    return t;
                });
        try {
            for (List<WorkflowNode> level : plan.levels) {
                // 记录每个 Future 对应的 nodeId：Future 级异常（Error/OOM/线程池拒绝）时
                // 必须把该节点记为失败，否则它会从 results 中完全消失，
                // 导致 success=0 且 fail=0 → decideStatus(0,0) 返回 COMPLETED（静默假成功）
                List<Map.Entry<String, Future<LevelTask>>> futures = new ArrayList<>(level.size());
                for (WorkflowNode node : level) {
                    // 上游有失败 → 本节点不执行
                    boolean upstreamFailed = node.getDeps().stream().anyMatch(failedNodes::contains);
                    if (upstreamFailed) {
                        WorkflowNodeResult r = new WorkflowNodeResult();
                        r.setStatus(NODE_FAILED);
                        r.setInputs(new ArrayList<>());
                        r.setOutputs(new ArrayList<>());
                        r.setCostMs(0);
                        r.setErrorMsg("上游节点失败，本节点未执行");
                        results.put(node.getNodeId(), r);
                        failedNodes.add(node.getNodeId());
                        continue;
                    }
                    String nodeId = node.getNodeId();
                    try {
                        futures.add(Map.entry(nodeId, pool.submit(() -> runNode(node, sourceInputs, outputsByNode, userId, runId, inputFileNames))));
                    } catch (Exception e) {
                        // 提交失败（线程池饱和/关闭）：同样要记为失败，不能丢
                        log.error("[workflow] 节点提交失败 nodeId={}", nodeId, e);
                        results.put(nodeId, failedResult("节点提交失败，请重试"));
                        failedNodes.add(nodeId);
                    }
                }
                // 等待本层全部完成后再进入下一层
                for (Map.Entry<String, Future<LevelTask>> entry : futures) {
                    String nodeId = entry.getKey();
                    LevelTask t;
                    try {
                        t = entry.getValue().get();
                    } catch (Exception e) {
                        // 关键：不能 continue 跳过——必须落一条失败结果，避免静默假成功
                        log.error("[workflow] 节点任务异常 nodeId={}", nodeId, e);
                        results.put(nodeId, failedResult("节点执行异常，请重试"));
                        failedNodes.add(nodeId);
                        continue;
                    }
                    results.put(t.nodeId, t.result);
                    if (t.result.getStatus() != null && t.result.getStatus() == NODE_SUCCESS) {
                        outputsByNode.put(t.nodeId, t.result.getOutputs());
                    } else {
                        failedNodes.add(t.nodeId);
                    }
                }
            }
        } finally {
            pool.shutdown();
        }

        int success = (int) results.values().stream().filter(r -> Objects.equals(r.getStatus(), NODE_SUCCESS)).count();
        int fail = results.size() - success;
        ExecutionResult er = new ExecutionResult();
        er.nodeResults = results;
        er.successCount = success;
        er.failCount = fail;
        er.depth = plan.depth();
        er.duration = (int) (System.currentTimeMillis() - start);
        er.status = decideStatus(success, fail);
        return er;
    }

    // ==================== 流式执行（按文件串行，逐节点上报）====================

    /**
     * 工作流进度监听：用于把执行过程实时推送给前端（SSE）。
     * <p>所有回调都在业务线程内同步调用，实现方需自行保证线程安全与异常不影响主流程。
     */
    public interface ProgressListener {
        /** 某个文件开始执行 */
        void onFileStart(int fileIndex, int fileTotal);

        /** 某个节点开始执行 */
        void onNodeStart(String nodeId, String nodeRef, int fileIndex, int fileTotal);

        /** 文本节点流式片段 */
        void onNodeChunk(String nodeId, int fileIndex, String chunk);

        /** 某个节点执行完成（ok=false 时 errMsg 为用户可读文案） */
        void onNodeDone(String nodeId, int fileIndex, boolean ok, String output, String errMsg);

        /** 某个文件完整链路跑完 */
        void onFileDone(int fileIndex, int fileTotal, boolean ok);
    }

    /**
     * 流式执行：<b>按文件（源节点输入项）逐个跑完整链路</b>，每个节点完成后即回调上报。
     * <p>
     * 与 {@link #execute} 的区别：
     * <ul>
     *   <li>进度粒度：以「源节点输入项」为单位，一个文件跑完 n1→n2… 全链路后才处理下一个</li>
     *   <li>实时上报：每个节点开始/片段/完成都会回调，便于前端边跑边展示</li>
     *   <li>并行度：文件之间串行（牺牲并行换取可见性）；单文件内仍按拓扑分层执行</li>
     * </ul>
     *
     * @param plan         执行计划
     * @param sourceInputs 源节点输入（nodeId → 输入数组）
     * @param listener     进度监听（可为 null）
     * @return 汇总结果（nodeResults 中每个节点的 outputs 按文件顺序拼接）
     */
    public ExecutionResult executeWithProgress(WorkflowValidator.Plan plan,
                                               Map<String, List<String>> sourceInputs,
                                               ProgressListener listener) {
        return executeWithProgress(plan, sourceInputs, listener, null, null);
    }

    /**
     * 流式执行（带工具历史写入）。上下文参数语义同 {@link #execute}。
     */
    public ExecutionResult executeWithProgress(WorkflowValidator.Plan plan,
                                               Map<String, List<String>> sourceInputs,
                                               ProgressListener listener,
                                               Long userId, String runId) {
        return executeWithProgress(plan, sourceInputs, listener, userId, runId, null);
    }

    /**
     * 流式执行（带工具历史写入 + 源节点输入文件原始名）。
     *
     * @param inputFileNames nodeId → 原始文件名数组，与 sourceInputs 同序；可为 null（老数据/老前端）
     */
    public ExecutionResult executeWithProgress(WorkflowValidator.Plan plan,
                                               Map<String, List<String>> sourceInputs,
                                               ProgressListener listener,
                                               Long userId, String runId,
                                               Map<String, List<String>> inputFileNames) {
        return executeWithProgress(plan, sourceInputs, listener, userId, runId, inputFileNames, null);
    }

    /**
     * 流式执行（带工具历史写入 + 源节点输入文件原始名 + <b>预置产物</b>）。
     *
     * @param inputFileNames nodeId → 原始文件名数组，与 sourceInputs 同序；可为 null（老数据/老前端）
     * @param preset         预置产物（<b>节点重跑</b>场景）；普通运行为 null
     */
    public ExecutionResult executeWithProgress(WorkflowValidator.Plan plan,
                                               Map<String, List<String>> sourceInputs,
                                               ProgressListener listener,
                                               Long userId, String runId,
                                               Map<String, List<String>> inputFileNames,
                                               PresetOutputs preset) {
        return executeWithProgress(plan, sourceInputs, listener, userId, runId,
                inputFileNames, preset, () -> false);
    }

    /**
     * 流式执行（带取消信号）。
     * <p>
     * {@code cancelled} 在每个文件、每个节点执行前检查：SSE 超时后由上层置位，
     * 线程在最近的检查点停止，避免「前端已超时、后端还在跑并计费」。
     *
     * @throws WorkflowCancelledException 取消信号被置位时抛出，由调用方落「已取消/超时」终态
     */
    public ExecutionResult executeWithProgress(WorkflowValidator.Plan plan,
                                               Map<String, List<String>> sourceInputs,
                                               ProgressListener listener,
                                               Long userId, String runId,
                                               Map<String, List<String>> inputFileNames,
                                               PresetOutputs preset,
                                               java.util.function.BooleanSupplier cancelled) {
        long start = System.currentTimeMillis();

        // 汇总容器：nodeId -> WorkflowNodeResult（outputs 按文件顺序累加）
        Map<String, WorkflowNodeResult> results = new LinkedHashMap<>();

        // 【节点重跑】预置节点（上游、已跑过、不再执行）的上一轮结果先入汇总容器，
        // 这样新 run 的 node_results 是**自包含**的 —— 前端展示整条链时不会缺上游节点。
        if (preset != null && preset.results != null) {
            for (Map.Entry<String, WorkflowNodeResult> e : preset.results.entrySet()) {
                WorkflowNodeResult old = e.getValue();
                if (old == null) continue;
                WorkflowNodeResult copy = new WorkflowNodeResult();
                copy.setStatus(old.getStatus());
                copy.setInputs(old.getInputs() == null ? new ArrayList<>() : new ArrayList<>(old.getInputs()));
                copy.setOutputs(old.getOutputs() == null ? new ArrayList<>() : new ArrayList<>(old.getOutputs()));
                copy.setCostMs(old.getCostMs());
                copy.setErrorMsg(old.getErrorMsg());
                results.put(e.getKey(), copy);
            }
        }

        // 1) 找到源节点与其输入数组长度（= 文件数）
        List<WorkflowNode> sourceNodes = plan.levels.isEmpty() ? new ArrayList<>()
                : plan.levels.get(0);
        List<WorkflowNode> allNodes = new ArrayList<>();
        for (List<WorkflowNode> lv : plan.levels) allNodes.addAll(lv);

        int fileTotal = 0;
        for (WorkflowNode n : allNodes) {
            if (n.getDeps() == null || n.getDeps().isEmpty()) {
                List<String> in = sourceInputs == null ? null : sourceInputs.get(n.getNodeId());
                fileTotal = Math.max(fileTotal, in == null ? 0 : in.size());
            }
        }
        // 【节点重跑】预置场景：源节点不在本轮执行计划里（计划已从重跑节点所在层截断），
        // 文件数要按**预置节点的输出条数**算，否则 fileTotal=0 会直接判失败。
        if (fileTotal == 0 && preset != null && preset.outputs != null) {
            for (List<String> arr : preset.outputs.values()) {
                if (arr != null) fileTotal = Math.max(fileTotal, arr.size());
            }
        }
        // 无源节点输入 → 直接返回失败汇总（与 execute 的校验语义一致）
        if (fileTotal == 0) {
            ExecutionResult er = new ExecutionResult();
            er.nodeResults = results;
            er.successCount = 0;
            er.failCount = allNodes.size();
            er.depth = plan.depth();
            er.duration = (int) (System.currentTimeMillis() - start);
            er.status = decideStatus(0, allNodes.size());
            return er;
        }

        // 2) 逐文件串行：每个文件独立构建 outputsByNode，跑完整条链
        for (int fi = 0; fi < fileTotal; fi++) {
            if (cancelled != null && cancelled.getAsBoolean()) {
                throw new WorkflowCancelledException();
            }
            if (listener != null) listener.onFileStart(fi, fileTotal);

            Map<String, List<String>> outputsByNode = new HashMap<>();
            // 【节点重跑】把「上游节点本文件的产物」预置进 outputsByNode：
            // 流式路径的 outputsByNode 是**每个文件重建**的（长度恒为 1），
            // inputForFile 取的是 out.get(0) —— 所以这里只放**当前文件**那一项。
            if (preset != null && preset.outputs != null) {
                for (Map.Entry<String, List<String>> e : preset.outputs.entrySet()) {
                    List<String> arr = e.getValue();
                    if (arr != null && fi < arr.size()) {
                        List<String> one = new ArrayList<>(1);
                        one.add(arr.get(fi));
                        outputsByNode.put(e.getKey(), one);
                    }
                }
            }
            Set<String> failedNodes = new HashSet<>();
            boolean fileOk = true;

            for (List<WorkflowNode> level : plan.levels) {
                for (WorkflowNode node : level) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        throw new WorkflowCancelledException();
                    }
                    String nodeId = node.getNodeId();
                    WorkflowNodeResult agg = results.computeIfAbsent(nodeId, k -> {
                        WorkflowNodeResult nr = new WorkflowNodeResult();
                        nr.setStatus(NODE_SUCCESS);
                        nr.setInputs(new ArrayList<>());
                        nr.setOutputs(new ArrayList<>());
                        nr.setCostMs(0);
                        return nr;
                    });

                    // 上游失败 → 本节点不执行（该文件内）
                    boolean upstreamFailed = node.getDeps() != null
                            && node.getDeps().stream().anyMatch(failedNodes::contains);
                    if (upstreamFailed) {
                        failedNodes.add(nodeId);
                        agg.setStatus(NODE_FAILED);
                        if (agg.getErrorMsg() == null) agg.setErrorMsg("上游节点失败，本节点未执行");
                        fileOk = false;
                        // 帧对称：未被执行的节点也必须先发 node_start 再发 node_done。
                        // 否则前端只收到一个「凭空出现的 done」（没有对应 start），
                        // node_start 与 node_done 数量不等，客户端无法配对
                        // （实测：1 个 start 对 2 个 done）。
                        if (listener != null) listener.onNodeStart(nodeId, node.getNodeRef(), fi, fileTotal);
                        if (listener != null) listener.onNodeDone(nodeId, fi, false, null, "上游节点失败，本节点未执行");
                        continue;
                    }

                    // 取该文件在本节点的输入
                    // - 源节点：取 sourceInputs 的第 fi 项（每个文件对应一个输入）
                    // - 非源节点：outputsByNode 在文件循环内只存「当前文件」的输出，故取索引 0
                    String input = inputForFile(node, fi, sourceInputs, outputsByNode);
                    // 同上：node_start 必须早于任何「不执行」的判定，
                    // 否则「缺少可用输入」分支同样会发出无 start 的 done。
                    if (listener != null) listener.onNodeStart(nodeId, node.getNodeRef(), fi, fileTotal);

                    if (input == null || input.isBlank()) {
                        failedNodes.add(nodeId);
                        agg.setStatus(NODE_FAILED);
                        if (agg.getErrorMsg() == null) agg.setErrorMsg("节点缺少可用输入");
                        fileOk = false;
                        if (listener != null) listener.onNodeDone(nodeId, fi, false, null, "节点缺少可用输入");
                        continue;
                    }

                    long t0 = System.currentTimeMillis();
                    // 写工具历史（sourceType=2 + runId + nodeId），使工具使用历史可反查来源工作流
                    Long historyId = null;
                    if (userId != null) {
                        try {
                            // 源节点写原始文件名（fi 与 inputFileNames[nodeId] 同序）；
                            // 非源节点 input 是上游文本产物，套名字不对，故传 null 回落到写 input 本身
                            boolean isSrc = (node.getDeps() == null || node.getDeps().isEmpty());
                            String origName = (isSrc && inputFileNames != null)
                                    ? firstNameAt(inputFileNames.get(nodeId), fi) : null;
                            String historyInput = (origName != null) ? origName : truncateForHistory(input);
                            historyId = historyService.createWorkflowNodeHistory(userId,
                                    workflowToolId(node.getNodeRef()), null, node.getNodeRef(),
                                    historyInput, runId, nodeId,
                                    node.getName() != null ? node.getName() : node.getNodeRef());
                        } catch (Exception he) {
                            log.warn("[workflow] 写工具历史失败 nodeId={}", nodeId, he);
                        }
                    }
                    try {
                        final int fileIdx = fi;
                        String out = nodeExecutor.executeStreaming(node.getNodeRef(), input, node.getParams(),
                                chunk -> {
                                    if (listener != null) listener.onNodeChunk(nodeId, fileIdx, chunk);
                                });
                        agg.getInputs().add(input);
                        agg.getOutputs().add(out == null ? "" : out);
                        agg.setCostMs(agg.getCostMs() + (int) (System.currentTimeMillis() - t0));
                        outputsByNode.computeIfAbsent(nodeId, k -> new ArrayList<>()).add(out == null ? "" : out);
                        if (historyId != null) {
                            historyService.completeHistory(historyId, out,
                                    (int) (System.currentTimeMillis() - t0));
                        }
                        if (listener != null) listener.onNodeDone(nodeId, fi, true, out, null);
                    } catch (Exception e) {
                        String userMsg = (e instanceof BusinessException)
                                ? e.getMessage() : ResultCode.WORKFLOW_NODE_FAILED.getMessage();
                        log.warn("[workflow] 流式执行节点失败 nodeId={} fileIndex={}: {}", nodeId, fi, userMsg);
                        if (!(e instanceof BusinessException)) log.error("[workflow] 节点异常", e);
                        if (historyId != null) {
                            try {
                                historyService.failHistory(historyId, userMsg);
                            } catch (Exception he) {
                                log.warn("[workflow] 标记工具历史失败 nodeId={}", nodeId, he);
                            }
                        }
                        failedNodes.add(nodeId);
                        agg.setStatus(NODE_FAILED);
                        if (agg.getErrorMsg() == null) agg.setErrorMsg(userMsg);
                        fileOk = false;
                        if (listener != null) listener.onNodeDone(nodeId, fi, false, null, userMsg);
                    }
                }
            }
            if (listener != null) listener.onFileDone(fi, fileTotal, fileOk);
        }

        // 3) 汇总（success/fail 以节点为单位统计，与 execute 语义一致）
        int success = (int) results.values().stream()
                .filter(r -> Objects.equals(r.getStatus(), NODE_SUCCESS)).count();
        int fail = results.size() - success;
        ExecutionResult er = new ExecutionResult();
        er.nodeResults = results;
        er.successCount = success;
        er.failCount = fail;
        er.depth = plan.depth();
        er.duration = (int) (System.currentTimeMillis() - start);
        er.status = decideStatus(success, fail);
        return er;
    }

    /**
     * 预置产物（<b>节点重跑</b>场景专用）。
     *
     * <p><b>用途</b>：重跑某个节点时，它的上游节点**不重新执行**，
     * 而是直接复用上一轮跑出来的产物作为输入。
     *
     * <p><b>数据结构</b>：
     * <ul>
     *   <li>{@link #outputs}：nodeId → 该节点**按文件顺序**的输出数组
     *       （长度 = 文件数，第 i 项 = 第 i 个文件的产物）——
     *       与 {@code node_results[nodeId].outputs} 的落库结构一致；</li>
     *   <li>{@link #results}：nodeId → 上一轮该节点的完整结果（状态/输入/耗时/错误），
     *       用于让新 run 的 node_results 自包含（前端展示整条链时不缺上游节点）。</li>
     * </ul>
     *
     * <p><b>注意</b>：流式执行路径里 {@code outputsByNode} 是**每个文件重建**的
     * （长度恒为 1），所以引擎在文件循环内只取 preset.outputs 的**当前文件那一项**。
     */
    public static class PresetOutputs {
        /** nodeId → 该节点按文件顺序的输出数组 */
        public final Map<String, List<String>> outputs = new LinkedHashMap<>();
        /** nodeId → 上一轮该节点的结果 */
        public final Map<String, WorkflowNodeResult> results = new LinkedHashMap<>();
    }

    /**
     * 取某文件在某节点的输入：
     * - 源节点 → sourceInputs 的第 fileIndex 项（每个文件对应一个输入）
     * - 非源节点 → 上游输出的<b>第 0 项</b>。
     *   <p>原因：流式执行时 outputsByNode 在「文件循环」内重建，只保存当前文件产生的输出，
     *   因此数组长度恒为 1，必须取索引 0；用全局 fileIndex 会越界导致下游拿不到输入。
     */
    String inputForFile(WorkflowNode node, int fileIndex,
                                Map<String, List<String>> sourceInputs,
                                Map<String, List<String>> outputsByNode) {
        if (node.getDeps() == null || node.getDeps().isEmpty()) {
            List<String> src = sourceInputs == null ? null : sourceInputs.get(node.getNodeId());
            return (src == null || fileIndex >= src.size()) ? null : src.get(fileIndex);
        }
        // 多上游汇聚：把所有 dep 在当前文件的产物合并，而不是只取第一个。
        // 旧实现命中第一个非空 dep 就 return，b 的产物被静默丢弃，与同步路径（collectInputs）
        // 「合并全部 dep」的语义不一致 —— 同一工作流两个接口结果不同。
        List<String> parts = new ArrayList<>();
        for (String dep : node.getDeps()) {
            List<String> out = outputsByNode.get(dep);
            if (out != null && !out.isEmpty() && out.get(0) != null && !out.get(0).isBlank()) {
                parts.add(out.get(0));
            }
        }
        return parts.isEmpty() ? null : String.join("\n\n", parts);
    }

    /** 执行单个节点：算输入数组 → 调 NodeExecutor → 组装结果 */
    private LevelTask runNode(WorkflowNode node,
                              Map<String, List<String>> sourceInputs,
                              Map<String, List<String>> outputsByNode,
                              Long userId, String runId,
                              Map<String, List<String>> inputFileNames) {
        WorkflowNodeResult r = new WorkflowNodeResult();
        String nodeId = node.getNodeId();
        long start = System.currentTimeMillis();
        try {
            List<String> inputs = collectInputs(node, sourceInputs, outputsByNode);
            if (inputs.isEmpty()) {
                throw new BusinessException(ResultCode.WORKFLOW_NODE_FAILED.getCode(), "节点没有可用输入，请检查上游节点");
            }
            r.setStatus(NODE_SUCCESS);
            r.setInputs(inputs);
            // 原始名只在源节点成立：非源节点的输入是上游文本产物，
            // 按 nodeId 取到的名字与 inputs 无对应关系，乱套比不套更糟（故传 null）。
            List<String> names = (node.getDeps() == null || node.getDeps().isEmpty())
                    ? (inputFileNames == null ? null : inputFileNames.get(node.getNodeId()))
                    : null;
            List<String> outputs = nodeExecutor.execute(node.getNodeRef(), inputs, node.getParams(),
                    userId, runId, node.getNodeId(), node.getName(), names);
            r.setOutputs(outputs);
            r.setCostMs((int) (System.currentTimeMillis() - start));
            return new LevelTask(nodeId, r);
        } catch (Exception e) {
            // 错误信息脱敏：业务异常本身就是面向用户的文案；
            // 其他异常（IO/HTTP/SDK）的 message 含服务器路径、上游地址等，只进日志
            String userMsg;
            if (e instanceof BusinessException) {
                userMsg = e.getMessage();
                log.warn("[workflow] 节点 {} 执行失败: {}", nodeId, userMsg);
            } else {
                userMsg = ResultCode.WORKFLOW_NODE_FAILED.getMessage();
                log.error("[workflow] 节点 {} 执行异常", nodeId, e);
            }
            r.setStatus(NODE_FAILED);
            r.setInputs(new ArrayList<>());
            r.setOutputs(new ArrayList<>());
            r.setCostMs((int) (System.currentTimeMillis() - start));
            r.setErrorMsg(userMsg);
            return new LevelTask(nodeId, r);
        }
    }

    /**
     * 汇总节点输入：
     * - 源节点（deps 空）→ 取运行时输入 sourceInputs
     * - 有上游 → 按 deps 顺序，把各上游输出数组依次拼接成一个数组（数组语义，不合并为单个字符串）
     */
    private List<String> collectInputs(WorkflowNode node,
                                       Map<String, List<String>> sourceInputs,
                                       Map<String, List<String>> outputsByNode) {
        if (node.getDeps() == null || node.getDeps().isEmpty()) {
            List<String> src = sourceInputs == null ? null : sourceInputs.get(node.getNodeId());
            return src == null ? new ArrayList<>() : new ArrayList<>(src);
        }
        List<String> merged = new ArrayList<>();
        for (String dep : node.getDeps()) {
            List<String> depOut = outputsByNode.get(dep);
            if (depOut != null) merged.addAll(depOut);
        }
        return merged;
    }

    /** 构造一条失败的节点结果（用于 Future 级异常/提交失败等兜底场景） */
    private WorkflowNodeResult failedResult(String errorMsg) {
        WorkflowNodeResult r = new WorkflowNodeResult();
        r.setStatus(NODE_FAILED);
        r.setInputs(new ArrayList<>());
        r.setOutputs(new ArrayList<>());
        r.setCostMs(0);
        r.setErrorMsg(errorMsg);
        return r;
    }

    private int decideStatus(int success, int fail) {
        // 兜底：一个节点都没有结果（如计划为空/全部异常丢失）不能算成功
        if (success == 0 && fail == 0) return WorkflowRunStatusEnum.FAILED.getCode();
        if (fail == 0) return WorkflowRunStatusEnum.COMPLETED.getCode();
        if (success == 0) return WorkflowRunStatusEnum.FAILED.getCode();
        return WorkflowRunStatusEnum.PARTIAL.getCode();
    }

    /** 单节点任务载体 */
    private static class LevelTask {
        final String nodeId;
        final WorkflowNodeResult result;

        LevelTask(String nodeId, WorkflowNodeResult result) {
            this.nodeId = nodeId;
            this.result = result;
        }
    }

    /** 执行汇总 */
    public static class ExecutionResult {
        public Map<String, WorkflowNodeResult> nodeResults;
        public int successCount;
        public int failCount;
        public int depth;
        public int duration;
        public int status;
    }

    /** 运行被取消（SSE 超时等）：由上层落终态，不按节点失败处理 */
    public static class WorkflowCancelledException extends RuntimeException {
        public WorkflowCancelledException() {
            super("运行已取消");
        }
    }
}
