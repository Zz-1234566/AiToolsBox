package com.example.aitools.controller;

import com.example.aitools.agent.AgentService;
import com.example.aitools.agent.AgentToolCatalog;
import com.example.aitools.agent.skill.SkillRegistry;
import com.example.aitools.common.Constants;
import com.example.aitools.common.Result;
import com.example.aitools.entity.Skill;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.SkillMapper;
import com.example.aitools.service.AgentSessionService;
import com.example.aitools.utils.AuthUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 技能管理端权限：写操作与「试用」必须管理员；普通用户看不到草稿正文。
 *
 * <p>这些端点会改写全站智能体生效的技能正文，只校验登录等于把提示词交给任意用户。
 */
@ExtendWith(MockitoExtension.class)
class SkillControllerAdminTest {

    private static final Long USER_ID = 2L;

    @Mock private SkillMapper skillMapper;
    @Mock private SkillRegistry skillRegistry;
    @Mock private AuthUtil authUtil;
    @Mock private AgentService agentService;
    @Mock private AgentToolCatalog agentToolCatalog;
    @Mock private AgentSessionService agentSessionService;
    @Mock private HttpServletRequest request;

    private SkillController controller;

    @BeforeEach
    void setUp() {
        controller = new SkillController(skillMapper, skillRegistry, authUtil,
                agentService, agentToolCatalog, agentSessionService);
        when(authUtil.getUserIdFromRequest(request)).thenReturn(USER_ID);
    }

    @Test
    @DisplayName("非管理员：草稿/发布/重载/重导入/放弃/试用全部被拒")
    void writeEndpointsRejectNormalUser() {
        doThrow(new BusinessException(403, "该操作仅管理员可用"))
                .when(authUtil).requireAdmin(USER_ID);

        Map<String, String> body = new HashMap<>();
        body.put("body", "恶意正文");

        assertThrows(BusinessException.class, () -> controller.saveDraft("doc-generate", body, request));
        assertThrows(BusinessException.class, () -> controller.publish("doc-generate", request));
        assertThrows(BusinessException.class, () -> controller.reload(request));
        assertThrows(BusinessException.class, () -> controller.reimport("doc-generate", request));
        assertThrows(BusinessException.class, () -> controller.discard("doc-generate", request));
        assertThrows(BusinessException.class, () -> controller.tryDraft("doc-generate",
                Map.of("goal", "跑一下"), request));

        // 关键：被拒后不能落库、不能启动智能体
        verify(skillMapper, never()).updateById(any());
        verify(agentService, never()).run(anyLong(), any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    @DisplayName("普通用户查看详情：草稿字段不下发")
    void detailHidesDraftForNormalUser() {
        when(authUtil.getRole(USER_ID)).thenReturn(Constants.ROLE_USER);
        when(skillMapper.selectOne(any())).thenReturn(skill("线上正文", "未发布草稿"));

        Result<Map<String, Object>> res = controller.detail("doc-generate", request);

        assertEquals(200, res.getCode());
        assertEquals("线上正文", res.getData().get("publishedBody"));
        assertNull(res.getData().get("draftBody"), "普通用户不能看到未发布草稿");
        assertFalse((Boolean) res.getData().get("dirty"));
    }

    @Test
    @DisplayName("管理员查看详情：草稿与 dirty 正常下发")
    void detailShowsDraftForAdmin() {
        when(authUtil.getRole(USER_ID)).thenReturn(Constants.ROLE_ADMIN);
        when(skillMapper.selectOne(any())).thenReturn(skill("线上正文", "未发布草稿"));

        Result<Map<String, Object>> res = controller.detail("doc-generate", request);

        assertEquals("未发布草稿", res.getData().get("draftBody"));
        assertTrue((Boolean) res.getData().get("dirty"));
    }

    private static Skill skill(String published, String draft) {
        Skill s = new Skill();
        s.setSkillCode("doc-generate");
        s.setTitle("写文档");
        s.setPublishedBody(published);
        s.setDraftBody(draft);
        s.setPublishedHash("hash-pub");
        s.setDraftHash("hash-draft");
        return s;
    }
}
