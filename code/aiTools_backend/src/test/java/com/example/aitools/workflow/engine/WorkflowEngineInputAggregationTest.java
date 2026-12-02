package com.example.aitools.workflow.engine;

import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.service.HistoryService;
import com.example.aitools.workflow.dto.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 流式路径的多上游汇聚语义。
 *
 * <p>旧实现命中第一个非空 dep 就返回，其余上游产物被静默丢弃；
 * 同步路径却合并全部 dep —— 同一工作流两个接口结果不同。
 */
@ExtendWith(MockitoExtension.class)
class WorkflowEngineInputAggregationTest {

    @Mock private NodeExecutor nodeExecutor;
    @Mock private HistoryService historyService;
    @Mock private AiToolMapper aiToolMapper;

    @Test
    @DisplayName("多上游：合并全部 dep 的当前文件产物")
    void mergesAllDeps() {
        WorkflowEngine engine = new WorkflowEngine(nodeExecutor, historyService, aiToolMapper);
        WorkflowNode node = nodeWithDeps("n3", "n1", "n2");

        String input = engine.inputForFile(node, 0, Map.of(),
                Map.of("n1", List.of("来自 n1"), "n2", List.of("来自 n2")));

        assertEquals("来自 n1\n\n来自 n2", input);
    }

    @Test
    @DisplayName("单上游：保持原样，不加分隔")
    void singleDepUnchanged() {
        WorkflowEngine engine = new WorkflowEngine(nodeExecutor, historyService, aiToolMapper);

        String input = engine.inputForFile(nodeWithDeps("n2", "n1"), 0, Map.of(),
                Map.of("n1", List.of("只有一段")));

        assertEquals("只有一段", input);
    }

    @Test
    @DisplayName("上游产物为空 → null（由上层报「缺少可用输入」）")
    void emptyDepsYieldNull() {
        WorkflowEngine engine = new WorkflowEngine(nodeExecutor, historyService, aiToolMapper);

        assertNull(engine.inputForFile(nodeWithDeps("n3", "n1", "n2"), 0, Map.of(),
                Map.of("n1", List.of("   "), "n2", List.of())));
    }

    private static WorkflowNode nodeWithDeps(String id, String... deps) {
        WorkflowNode n = new WorkflowNode();
        n.setNodeId(id);
        n.setNodeRef("doc-to-text");
        n.setName(id);
        n.setDeps(List.of(deps));
        return n;
    }
}
