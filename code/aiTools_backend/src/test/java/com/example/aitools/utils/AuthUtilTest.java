package com.example.aitools.utils;

import com.example.aitools.entity.User;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.UserMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 认证工具安全回归：
 * 1) attribute 缺失时不能回退解析 header（否则登出/改密后的旧 token 绕过吊销）；
 * 2) 管理员角色比较大小写一致，避免与 AdminController 行为分叉。
 */
class AuthUtilTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final AuthUtil authUtil = new AuthUtil(userMapper);

    @Test
    @DisplayName("attribute 缺失 + 带合法格式 header → 仍然 401（不回退解析）")
    void missingAttributeDoesNotFallBackToHeader() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer any-token");

        assertThrows(BusinessException.class, () -> authUtil.getUserIdFromRequest(request));
    }

    @Test
    @DisplayName("attribute 存在 → 直接返回 userId")
    void readsUserIdFromAttribute() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(com.example.aitools.common.Constants.REQ_ATTR_USER_ID, 42L);

        assertEquals(42L, authUtil.getUserIdFromRequest(request));
    }

    @Test
    @DisplayName("角色 ADMIN 也视为管理员（大小写不敏感）")
    void requireAdminIsCaseInsensitive() {
        User admin = new User();
        admin.setId(1L);
        admin.setRole("ADMIN");
        when(userMapper.selectById(1L)).thenReturn(admin);

        assertDoesNotThrow(() -> authUtil.requireAdmin(1L));
    }
}
