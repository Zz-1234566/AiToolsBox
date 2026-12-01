package com.example.aitools.ai;

import lombok.Getter;

/**
 * AI 服务调用异常（带可分类的错误码与是否可重试）。
 *
 * <p><b>为什么需要它</b>：以前 AI 客户端把所有失败都包成
 * {@code RuntimeException("AI 服务调用失败，请稍后重试")}，上层无法区分
 * 「超时」「上游不可用」「返回空内容」，前端只能显示笼统的「系统繁忙」，
 * 用户也不知道重试有没有用。这里把分类信息随异常带出去，由
 * {@code StreamHelper#userMessageOf} 统一转成用户可读文案。
 */
@Getter
public class AiServiceException extends RuntimeException {

    /** 错误码：超时 */
    public static final String CODE_TIMEOUT = "AI_TIMEOUT";
    /** 错误码：网络/连接失败 */
    public static final String CODE_NETWORK = "AI_NETWORK";
    /** 错误码：上游返回 4xx/5xx 等 */
    public static final String CODE_UPSTREAM = "AI_UPSTREAM";
    /** 错误码：上游返回空内容 */
    public static final String CODE_EMPTY = "AI_EMPTY_RESPONSE";
    /** 错误码：其他未归类失败 */
    public static final String CODE_FAILED = "AI_FAILED";

    private final String code;
    /** 是否值得让用户重试（超时/上游抖动为 true；参数或配置错误为 false） */
    private final boolean retryable;

    public AiServiceException(String code, boolean retryable, String message) {
        super(message);
        this.code = code;
        this.retryable = retryable;
    }

    public AiServiceException(String code, boolean retryable, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.retryable = retryable;
    }
}
