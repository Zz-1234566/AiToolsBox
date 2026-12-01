package com.example.aitools.agent.skill;

import com.example.aitools.entity.Skill;
import com.example.aitools.mapper.SkillMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 技能读取的状态语义。
 *
 * <p>管理员在后台停用技能后，系统提示里看不到它，但旧实现仍能用 skillCode 指定、
 * 或被 read-skill 读出正文 —— 禁用形同虚设。这里锁住「停用即读不到」。
 */
@ExtendWith(MockitoExtension.class)
class SkillRegistryStatusTest {

    private static final String CODE = "doc-generate";

    @Mock private SkillMapper skillMapper;

    private SkillRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new SkillRegistry(skillMapper);
        registry.load();
    }

    @Test
    @DisplayName("库中停用的技能：get 返回 null（即使文件里存在）")
    void disabledSkillIsNotReadable() {
        when(skillMapper.selectOne(any())).thenReturn(row(0, null));

        assertNull(registry.get(CODE, 1L), "停用技能不能再被读取");
        assertNull(registry.get(CODE), "不带用户的重载同样要拦");
    }

    @Test
    @DisplayName("库里已发布正文：优先于文件版本")
    void publishedBodyWins() {
        when(skillMapper.selectOne(any())).thenReturn(row(1, "线上正文"));

        SkillRegistry.Skill s = registry.get(CODE, 1L);

        assertNotNull(s);
        assertEquals("线上正文", s.getBody());
    }

    @Test
    @DisplayName("读库异常：回退文件版本，不抛异常")
    void dbFailureFallsBackToFile() {
        when(skillMapper.selectOne(any())).thenThrow(new RuntimeException("db down"));

        SkillRegistry.Skill s = registry.get(CODE, 1L);

        assertNotNull(s, "库挂了也要能读文件版");
        assertNotNull(s.getBody());
    }

    private static Skill row(int status, String publishedBody) {
        Skill s = new Skill();
        s.setSkillCode(CODE);
        s.setStatus(status);
        s.setPublishedBody(publishedBody);
        s.setVersion("2");
        return s;
    }
}
