package com.example.aitools.common;

import com.example.aitools.ai.AiServiceException;
import com.example.aitools.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SSE 错误帧文案映射：用户看到的必须是能判断「要不要重试」的句子，
 * 而不是笼统的「系统繁忙」。
 */
class StreamHelperErrorMessageTest {

    @Test
    @DisplayName("AI 分类异常：原文透出（超时 / 连接失败 / 上游不可用）")
    void aiServiceExceptionMessageIsUserFacing() {
        assertEquals("模型响应超时，请稍后重试", StreamHelper.userMessageOf(
                new AiServiceException(AiServiceException.CODE_TIMEOUT, true, "模型响应超时，请稍后重试")));
        assertEquals("模型服务连接失败，请稍后重试", StreamHelper.userMessageOf(
                new AiServiceException(AiServiceException.CODE_NETWORK, true, "模型服务连接失败，请稍后重试")));
        assertEquals("模型未返回内容，请稍后重试", StreamHelper.userMessageOf(
                new AiServiceException(AiServiceException.CODE_EMPTY, true, "模型未返回内容，请稍后重试")));
    }

    @Test
    @DisplayName("业务异常透出自身文案；未知异常才落到通用兜底")
    void businessAndUnknown() {
        assertEquals("会话不存在", StreamHelper.userMessageOf(new BusinessException(40001, "会话不存在")));
        assertEquals(ResultCode.SYSTEM_ERROR.getMessage(),
                StreamHelper.userMessageOf(new IllegalStateException("db down")));
    }
}
