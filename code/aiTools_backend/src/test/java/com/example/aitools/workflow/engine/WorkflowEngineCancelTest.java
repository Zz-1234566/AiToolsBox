package com.example.aitools.workflow.engine;

import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.service.HistoryService;
import com.example.aitools.workflow.dto.WorkflowNode;
import com.example.aitools.workflow.engine.WorkflowValidator.Plan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 取消信号必须在执行前生效。
 *
 * <p>SSE 超时后前端已经停止等待；若引擎仍继续调用模型/工具，就是「前端说超时、后端还在计费」。
 */
@ExtendWith(MockitoExtension.class)
class WorkflowEngineCancelTest {

    @Mock private NodeExecutor nodeExecutor;
    @Mock private HistoryService historyService;
    @Mock private AiToolMapper aiToolMapper;

    @Test
    @DisplayName("文件循环开始前取消：直接抛 CancelledException，不执行任何节点")
    void cancelledBeforeFirstFileStopsImmediately() {
        WorkflowEngine engine = new WorkflowEngine(nodeExecutor, historyService, aiToolMapper);

        WorkflowNode n1 = new WorkflowNode();
        n1.setNodeId("n1");
        n1.setNodeRef("doc-to-text");
        n1.setName("n1");

        Plan plan = new Plan();
        plan.levels.add(List.of(n1));
        plan.nodeMap.put("n1", n1);

        assertThrows(WorkflowEngine.WorkflowCancelledException.class, () ->
                engine.executeWithProgress(plan,
                        Map.of("n1", List.of("https://example.com/uploads/a.txt")),
                        null, null, "run1", null, null, () -> true));

        verifyNoInteractions(nodeExecutor, historyService, aiToolMapper);
    }

    @Test
    @DisplayName("未取消时不抛异常路径由既有测试覆盖；这里只验证 false 不会误触发")
    void notCancelledDoesNotThrowImmediately() {
        WorkflowEngine engine = new WorkflowEngine(nodeExecutor, historyService, mock(AiToolMapper.class));
        WorkflowNode n1 = new WorkflowNode();
        n1.setNodeId("n1");
        n1.setNodeRef("doc-to-text");
        n1.setName("n1");
        Plan plan = new Plan();
        plan.levels.add(List.of(n1));
        plan.nodeMap.put("n1", n1);

        // 空输入 → 引擎走「没有源节点输入」的早退分支，不触碰 nodeExecutor
        engine.executeWithProgress(plan, Map.of(), null, null, "run1", null, null, () -> false);
    }
}
