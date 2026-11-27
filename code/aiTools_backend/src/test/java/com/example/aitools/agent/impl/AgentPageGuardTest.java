package com.example.aitools.agent.impl;

import com.example.aitools.agent.AgentToolCatalog;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 页数验收：用户说「N 页」就必须出 N 页，少了要打回。 */
class AgentPageGuardTest {

    @Test
    void parsesPageRequirementFromGoal() {
        assertEquals(10, AgentServiceImpl.pageRequirement("做一份10页开题汇报PPT"));
        assertEquals(6, AgentServiceImpl.pageRequirement("帮我做 6 页产品介绍"));
        assertNull(AgentServiceImpl.pageRequirement("做个PPT"), "没写页数就不该校验");
        assertNull(AgentServiceImpl.pageRequirement(null));
    }

    @Test
    void rejectsFewerPagesThanAsked() {
        String why = AgentServiceImpl.pageShortfall(10, AgentToolCatalog.TOOL_PPTX_BUILD,
                "演示文稿已生成：a.pptx（共 5 页，37 字节）");
        assertNotNull(why);
        assertTrue(why.contains("要求 10 页") && why.contains("5 页"), why);
    }

    @Test
    void passesWhenPageCountMatchesOrExceeds() {
        assertNull(AgentServiceImpl.pageShortfall(6, AgentToolCatalog.TOOL_PPTX_BUILD,
                "演示文稿已生成：a.pptx（共 6 页，37 字节）"));
        assertNull(AgentServiceImpl.pageShortfall(6, AgentToolCatalog.TOOL_PPTX_BUILD,
                "演示文稿已生成：a.pptx（共 8 页，37 字节）"));
    }

    @Test
    void ignoresOtherToolsAndMissingRequirement() {
        assertNull(AgentServiceImpl.pageShortfall(null, AgentToolCatalog.TOOL_PPTX_BUILD, "共 5 页"));
        assertNull(AgentServiceImpl.pageShortfall(10, "doc-render", "共 5 页"));
        assertNull(AgentServiceImpl.pageShortfall(10, AgentToolCatalog.TOOL_PPTX_BUILD, "没有页数信息"));
    }
}
