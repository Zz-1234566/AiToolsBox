package com.example.aitools.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentPromptIntentTest {

    private final AgentPromptBuilder builder = new AgentPromptBuilder();

    @Test
    @DisplayName("目标含 URL → 识别为读网页意图")
    void detectsUrl() {
        var intent = AgentPromptBuilder.detectWebIntent("帮我总结 https://example.com/a?x=1。");
        assertTrue(intent.hasUrl());
        assertEquals(List.of("https://example.com/a?x=1"), intent.urls());
        assertFalse(intent.recency());
    }

    @Test
    @DisplayName("目标含最新/年份 → 识别为实时搜索意图")
    void detectsRecency() {
        assertTrue(AgentPromptBuilder.detectWebIntent("查一下 2026 年最新 AI 政策").recency());
        assertTrue(AgentPromptBuilder.detectWebIntent("今天有什么新闻").recency());
        assertTrue(AgentPromptBuilder.detectWebIntent("明年广州医保政策").recency());
        assertTrue(AgentPromptBuilder.detectWebIntent("下个月有什么新规").recency());
        assertFalse(AgentPromptBuilder.detectWebIntent("你好，介绍一下你自己").recency());
        assertFalse(AgentPromptBuilder.detectWebIntent("帮我写一篇2000字的文章").recency());
    }

    @Test
    @DisplayName("中文紧贴 URL 时裁到可解析域名；合法括号保留")
    void trimsChineseSuffixFromUrl() {
        var intent = AgentPromptBuilder.detectWebIntent("总结https://example.com这篇文章");
        assertEquals(List.of("https://example.com"), intent.urls());

        var withParen = AgentPromptBuilder.detectWebIntent("看 https://example.com/Foo_(bar)");
        assertEquals(List.of("https://example.com/Foo_(bar)"), withParen.urls());
    }

    @Test
    @DisplayName("工具未注册时不注入联网意图块")
    void noHintWithoutTools() {
        assertEquals("", builder.buildWebIntentHint("查一下最新政策", List.of()));
    }
}
