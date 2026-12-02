package com.example.aitools.service.impl;

import com.example.aitools.config.CosConfig;
import com.example.aitools.dto.FindAccountRequest;
import com.example.aitools.dto.LoginRequest;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.UserMapper;
import com.example.aitools.service.CodeService;
import com.example.aitools.service.TokenBlacklistService;
import com.example.aitools.utils.JwtUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 登录/找回账号安全回归：失败锁定、账号枚举防护、找回账号必须验证邮箱验证码。
 */
class UserServiceImplSecurityTest {

    private final UserMapper userMapper = mock(UserMapper.class);
    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final CodeService codeService = mock(CodeService.class);
    private final CosConfig cosConfig = mock(CosConfig.class);
    private final TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);

    private UserServiceImpl service() {
        when(redis.opsForValue()).thenReturn(ops);
        return new UserServiceImpl(userMapper, jwtUtil, codeService, cosConfig, blacklist, redis);
    }

    private static LoginRequest login(String account, String password) {
        LoginRequest r = new LoginRequest();
        r.setAccount(account);
        r.setPassword(password);
        return r;
    }

    @Test
    @DisplayName("失败达到 5 次 → 直接拒绝登录")
    void lockedAccountIsRejected() {
        when(ops.get("aitoolbox:login:fail:acc")).thenReturn("5");
        BusinessException e = assertThrows(BusinessException.class,
                () -> service().login(login("acc", "pwd")));
        assertTrue(e.getMessage().contains("登录失败次数过多"));
    }

    @Test
    @DisplayName("账号不存在 → 与密码错误同一文案，且记录失败次数")
    void unknownAccountUsesGenericMessage() {
        when(ops.get(any())).thenReturn(null);
        when(userMapper.selectOne(any())).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service().login(login("ghost", "pwd")));
        assertTrue(e.getMessage().contains("账号或密码错误"));
        verify(ops).increment("aitoolbox:login:fail:ghost");
    }

    @Test
    @DisplayName("找回账号：验证码错误 → 拒绝，不泄露账号信息")
    void findAccountRequiresEmailCode() {
        when(codeService.verify(eq(com.example.aitools.common.Constants.CODE_TYPE_FIND_ACCOUNT),
                eq("a@b.com"), eq("000000"))).thenReturn(false);
        FindAccountRequest req = new FindAccountRequest();
        req.setEmail("a@b.com");
        req.setCode("000000");

        assertThrows(BusinessException.class, () -> service().findAccount(req));
    }
}
