package com.example.aitools.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 工作流必须走独立线程池。
 *
 * <p>复用工具 SSE 池（core 8 / max 32 但要首字延迟）时，几条多文件工作流就能把
 * 普通工具挤到排队；排队期间不产生任何帧，前端只能干等。
 */
class WorkflowExecutorConfigTest {

    @Test
    @DisplayName("workflowExecutor：core 2 / max 4 / queue 20，与工具池隔离")
    void workflowExecutorHasDedicatedPool() {
        ExecutorService es = new ExecutorConfig().workflowExecutor();
        try {
            assertInstanceOf(ThreadPoolExecutor.class, es);
            ThreadPoolExecutor pool = (ThreadPoolExecutor) es;
            assertEquals(2, pool.getCorePoolSize());
            assertEquals(4, pool.getMaximumPoolSize());
            assertEquals(20, pool.getQueue().remainingCapacity());
            assertTrue(pool.getThreadFactory().newThread(() -> {}).getName().startsWith("workflow-run-"),
                    "线程名前缀应可区分，便于排查");
        } finally {
            es.shutdownNow();
        }
    }
}
