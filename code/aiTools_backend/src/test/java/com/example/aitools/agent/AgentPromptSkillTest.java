package com.example.aitools.agent;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 用户指定技能：软指定要进系统提示词；不指定时不能出现这一段。 */
class AgentPromptSkillTest {

    private final AgentPromptBuilder builder = new AgentPromptBuilder();

    @Test
    void preferredSkillIsInjected() {
        String p = builder.buildSystemPrompt(List.of(), List.of(), null, "- pptx-generate：生成演示文稿", "pptx-generate");
        assertTrue(p.contains("【本轮用户指定技能】"), "缺少指定技能段落");
        assertTrue(p.contains("pptx-generate"));
        assertTrue(p.contains("read-skill"));
        assertTrue(p.contains("明显不匹配"), "软指定要留改换的余地");
    }

    @Test
    void noSkillMeansNoBlock() {
        String p = builder.buildSystemPrompt(List.of(), List.of(), null, "- pptx-generate：生成演示文稿");
        assertFalse(p.contains("【本轮用户指定技能】"));
        // 未注册 web-search 时，提示词不能再要求模型去调联网工具
        assertFalse(p.contains("【联网检索】"));
        // 相对时间必须按服务端当前日期换算
        assertTrue(p.contains(LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()));
    }
}
