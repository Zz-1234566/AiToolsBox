package com.example.aitools.dto;

import com.example.aitools.common.Constants;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文本输入的服务器端长度上限。
 *
 * <p>前端 textarea 有 maxlength，但接口可被直连：不设上限时，一次请求就能把几 MB 文本
 * 送进模型（白烧 token）并写进历史表。
 */
class AiWorkSummaryDtoValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("超过 2 万字拒绝，正常长度通过")
    void rejectsOverlongContent() {
        AiWorkSummaryDTO dto = new AiWorkSummaryDTO();
        dto.setContent("a".repeat(Constants.AI_INPUT_MAX_LENGTH + 1));
        assertFalse(validator.validate(dto).isEmpty(), "超长内容必须被拒绝");

        dto.setContent("a".repeat(Constants.AI_INPUT_MAX_LENGTH));
        assertTrue(validator.validate(dto).isEmpty(), "上限边界应通过");
    }

    @Test
    @DisplayName("空内容仍按 @NotBlank 拒绝")
    void rejectsBlankContent() {
        AiWorkSummaryDTO dto = new AiWorkSummaryDTO();
        dto.setContent("   ");
        assertFalse(validator.validate(dto).isEmpty());
    }
}
