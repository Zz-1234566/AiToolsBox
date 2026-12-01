package com.example.aitools.workflow.service.impl;

import com.example.aitools.workflow.dto.WorkflowNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 节点重跑的范围：只允许「该节点 + 它的后代」。
 *
 * <p>旧实现按「层」截断执行计划，分叉拓扑下会把同层兄弟分支一起重跑 ——
 * 用户以为只重跑一个节点，实际又调了一遍 AI（重复计费），
 * 兄弟分支的上游不在预置产物里时还会写成假失败。
 */
class WorkflowDescendantsTest {

    @Test
    @DisplayName("分叉：只含自身与后代，不含兄弟分支与上游")
    void excludesSiblingsAndUpstream() {
        List<WorkflowNode> nodes = List.of(
                node("n1"),
                node("n2", "n1"),
                node("n3", "n1"),        // n2 的兄弟分支
                node("n4", "n2", "n3"),
                node("n5", "n2"));

        Set<String> ids = WorkflowServiceImpl.descendantsOf("n2", nodes);

        assertTrue(ids.contains("n2"));
        assertTrue(ids.contains("n4"), "汇合节点是 n2 的后代");
        assertTrue(ids.contains("n5"), "直接下游");
        assertFalse(ids.contains("n3"), "同层兄弟分支不能被带上");
        assertFalse(ids.contains("n1"), "上游不执行，不能进重跑计划");
    }

    @Test
    @DisplayName("链式：从中间节点重跑包含其后的全部节点")
    void includesWholeTail() {
        List<WorkflowNode> nodes = List.of(
                node("a"), node("b", "a"), node("c", "b"), node("d", "c"));

        assertEquals(Set.of("b", "c", "d"), WorkflowServiceImpl.descendantsOf("b", nodes));
    }

    @Test
    @DisplayName("叶子节点：只重跑自己")
    void leafOnly() {
        List<WorkflowNode> nodes = List.of(node("a"), node("b", "a"));
        assertEquals(Set.of("b"), WorkflowServiceImpl.descendantsOf("b", nodes));
    }

    private static WorkflowNode node(String id, String... deps) {
        WorkflowNode n = new WorkflowNode();
        n.setNodeId(id);
        n.setNodeRef("doc-to-text");
        n.setName(id);
        n.setDeps(deps.length == 0 ? null : List.of(deps));
        return n;
    }
}
