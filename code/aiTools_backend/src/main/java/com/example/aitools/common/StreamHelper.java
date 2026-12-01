package com.example.aitools.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

/**
 * SSE 流式响应辅助：统一 emitter 创建、线程调度、chunk 转发、错误兜底。
 * 消除 Controller 端的 5 处重复模板代码（AGENTS.md 第 2 节禁止在 Controller 写业务）。
 */
@Slf4j
public final class StreamHelper {

    private StreamHelper() {}

    /**
     * 启动一个 SSE 流式任务：
     * - 创建 SseEmitter（超时由 {@link Constants#SSE_TIMEOUT_MS} 决定）
     * - 在指定 Executor 中异步执行业务逻辑
     * - 业务返回的每个 chunk 通过 emitter 推送给前端
     * - 业务抛异常 → completeWithError
     * - 业务正常完成 → complete
     *
     * @param executor  线程池（Controller 注入的 ThreadPoolTaskExecutor）
     * @param onChunk 业务逻辑的 chunk 消费函数（lambda 里调 service 的 *Stream 方法）
     * @return 已开始的 SseEmitter
     */
    public static SseEmitter stream(Executor executor, SseChunkTask onChunk) {
        return stream(executor, Constants.SSE_TIMEOUT_MS, null, onChunk);
    }

    /**
     * 带自定义超时与超时回调的流式任务。
     * <p>
     * <b>为什么需要重载</b>：智能体是长任务（几分钟），固定 120s 会让前端先超时、
     * 后端还在继续消耗 token。超时回调用来通知业务层自行取消，而不是只关掉 emitter。
     *
     * @param timeoutMs 本次流的超时时间（毫秒）
     * @param onTimeout 超时时先执行的业务回调（可为 null）：如置取消标志
     */
    public static SseEmitter stream(Executor executor, long timeoutMs, Runnable onTimeout,
                                    SseChunkTask onChunk) {
        SseEmitter emitter = new SseEmitter(timeoutMs);
        // 超时回调：AI 慢或线程池被占满时，给前端一个明确原因（否则只会看到裸断开）
        emitter.onTimeout(() -> {
            log.warn("SSE stream timeout after {}ms", timeoutMs);
            if (onTimeout != null) {
                // 先通知业务层（智能体据此取消），再关流：顺序反了会丢掉取消机会
                try {
                    onTimeout.run();
                } catch (Exception e) {
                    log.warn("SSE timeout hook failed", e);
                }
            }
            try {
                sendErrorFrame(emitter, "处理超时，请稍后重试");
                emitter.complete();
            } catch (Exception e) {
                log.warn("SSE timeout complete failed", e);
            }
        });
        // 带异常对象：SSE emitter 的错误往往带堆栈才有排查价值
        emitter.onError(t -> log.warn("SSE emitter error: {}", t == null ? "unknown" : t.getMessage(), t));
        try {
            executor.execute(() -> {
                try {
                    onChunk.run(emitter);
                    emitter.complete();
                } catch (Exception e) {
                    log.error("SSE stream error", e);
                    try {
                        // 关键：先发一帧用户可读的错误信息，再正常结束。
                        // 若直接 completeWithError，Spring 会异常中断 async request，
                        // 前端拿不到任何原因（HTTP 状态不可预测/空 body），只能显示"网络错误"。
                        sendErrorFrame(emitter, userMessageOf(e));
                        emitter.complete();
                    } catch (Exception ex) {
                        log.warn("SSE error frame send failed, fallback to completeWithError", ex);
                        try {
                            emitter.completeWithError(e);
                        } catch (Exception ignore) {
                            log.warn("SSE completeWithError failed (emitter already closed)", ignore);
                        }
                    }
                }
            });
        } catch (RejectedExecutionException e) {
            // 线程池饱和（AbortPolicy）：任务根本没开始，emitter 还开着，
            // 必须显式回一帧错误再 complete，否则前端只能看到流被静默掐断（白屏/无任何提示），
            // 请求线程也会一直挂着等这个 emitter 超时。
            log.error("SSE task rejected, stream pool saturated: {}", POOL_SATURATED_MESSAGE, e);
            completeWithBusyNotice(emitter);
            return emitter;
        }
        return emitter;
    }

    /** 线程池饱和时给用户看的原因：短句、不含 ']'（见 sendErrorFrame 的 marker 约束） */
    private static final String POOL_SATURATED_MESSAGE = "当前服务繁忙，请稍后重试";

    /**
     * 池饱和时收尾：发一帧用户可读的错误 + 正常 complete。
     * <p>complete 失败也不能抛出——此时请求线程必须尽快返回，不能被 emitter 拖住。
     */
    private static void completeWithBusyNotice(SseEmitter emitter) {
        try {
            sendErrorFrame(emitter, POOL_SATURATED_MESSAGE);
            emitter.complete();
        } catch (Exception e) {
            log.warn("SSE busy-notice send failed, fallback to completeWithError", e);
            try {
                emitter.complete();
            } catch (Exception ignore) {
                log.warn("SSE complete failed (emitter already closed)", ignore);
            }
        }
    }

    /**
     * 发送面向用户的错误帧。
     * <p>约定：{@code --- [ERROR:文案] ---}，与 B2 批量标记同格式（前端按 marker 解析）。
     * <p>注意：文案中不能出现 {@code ]}，否则会破坏前端 marker 正则
     * {@code /^---\s*\[(.+?)\]\s*---$/} 的匹配（非贪婪 + 右括号冲突）。
     */
    private static void sendErrorFrame(SseEmitter emitter, String userMessage) throws IOException {
        String safe = userMessage == null ? "" : userMessage.replace("]", " ");
        emitter.send(SseEmitter.event().data("--- [ERROR:" + safe + "] ---"));
    }

    /**
     * 提取给用户看的错误文案：业务异常用其可读文案，其他异常统一通用文案。
     * <p>原始异常（含堆栈）已由调用处写入日志，不透给前端。
     */
    static String userMessageOf(Throwable e) {
        // AI 服务的分类错误（超时/上游不可用/空响应）直接给用户看，前端据此提示是否重试
        if (e instanceof com.example.aitools.ai.AiServiceException ai) {
            log.debug("AI 调用失败分类 code={} retryable={}", ai.getCode(), ai.isRetryable());
            return ai.getMessage();
        }
        if (e instanceof com.example.aitools.exception.BusinessException) {
            return e.getMessage();
        }
        return ResultCode.SYSTEM_ERROR.getMessage();
    }

    /**
     * 把业务 chunk 推送到 emitter
     */
    public static void sendChunk(SseEmitter emitter, String chunk) throws IOException {
        if (chunk == null) return;
        emitter.send(SseEmitter.event().data(chunk));
    }

    /**
     * 业务 lambda 签名：拿到 emitter，把每个 chunk 推出去
     */
    @FunctionalInterface
    public interface SseChunkTask {
        void run(SseEmitter emitter) throws Exception;
    }

    /**
     * 便捷 Consumer 形式：业务只关心 chunk，不直接用 emitter
     * 用于 service *Stream 方法的 Consumer<String> 回调
     */
    public static Consumer<String> asChunkConsumer(SseEmitter emitter) {
        return chunk -> {
            try {
                sendChunk(emitter, chunk);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        };
    }
}
