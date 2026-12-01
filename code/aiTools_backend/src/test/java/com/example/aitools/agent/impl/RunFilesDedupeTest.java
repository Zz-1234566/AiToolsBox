package com.example.aitools.agent.impl;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 同名产物合并：模型重复调同一个构建工具时，本轮产物列表只能留一条。
 */
class RunFilesDedupeTest {

    @Test
    void sameNameKeepsOnlyLatest() {
        List<Map<String, Object>> files = new ArrayList<>();
        AgentServiceImpl.mergeRunFile(files, "u1", "周报.pptx", 100L);
        AgentServiceImpl.mergeRunFile(files, "u2", "周报.pptx", 200L);
        assertEquals(1, files.size());
        assertEquals("u2", files.get(0).get("url"));
        assertEquals(200L, files.get(0).get("size"));
    }

    @Test
    void differentNamesAllKept() {
        List<Map<String, Object>> files = new ArrayList<>();
        AgentServiceImpl.mergeRunFile(files, "u1", "周报.pptx", 100L);
        AgentServiceImpl.mergeRunFile(files, "u2", "附件.zip", 50L);
        assertEquals(2, files.size());
    }
}
