package com.example.aitools.dto;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 注册入参校验测试。
 *
 * <p><b>为什么值得测</b>：注册接口此前没有任何长度/强度校验，
 * 1 位密码可注册、超长用户名会打到数据库变 500；这些约束必须在 DTO 层守住。
 */
class RegisterRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static RegisterRequest valid() {
        RegisterRequest r = new RegisterRequest();
        r.setUsername("tester");
        r.setEmail("tester@example.com");
        r.setPassword("secret123");
        r.setConfirmPassword("secret123");
        r.setCode("123456");
        return r;
    }

    @Test
    @DisplayName("合法入参 → 无校验错误")
    void validRequestPasses() {
        assertTrue(validator.validate(valid()).isEmpty());
    }

    @Test
    @DisplayName("1 位密码 / 21 位密码 → 拒绝")
    void passwordLengthRejected() {
        RegisterRequest shortPwd = valid();
        shortPwd.setPassword("1");
        shortPwd.setConfirmPassword("1");
        assertFalse(validator.validate(shortPwd).isEmpty());

        RegisterRequest longPwd = valid();
        String pwd = "a".repeat(21);
        longPwd.setPassword(pwd);
        longPwd.setConfirmPassword(pwd);
        assertFalse(validator.validate(longPwd).isEmpty());
    }

    @Test
    @DisplayName("超长用户名 / 邮箱 → 拒绝")
    void overlongFieldsRejected() {
        RegisterRequest longName = valid();
        longName.setUsername("a".repeat(33));
        Set<ConstraintViolation<RegisterRequest>> violations = validator.validate(longName);
        assertFalse(violations.isEmpty());

        RegisterRequest longEmail = valid();
        longEmail.setEmail("a".repeat(60) + "@example.com");
        assertFalse(validator.validate(longEmail).isEmpty());
    }
}
