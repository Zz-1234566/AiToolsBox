package com.example.aitools.service.convert;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 转换结果缓存必须有界。
 *
 * <p>旧实现是 Controller 里的 static Map：只增不减、只在下一次转换时惰性过期。
 * 高并发转换 20MB 文件时堆占用线性增长，可能 OOM。
 */
class FileConvertCacheTest {

    @Test
    @DisplayName("条目数超限：淘汰最旧，保留在 maxEntries 以内")
    void evictsWhenEntryCountExceedsLimit() {
        FileConvertCache cache = new FileConvertCache();
        ReflectionTestUtils.setField(cache, "maxEntries", 10);
        ReflectionTestUtils.setField(cache, "maxTotalBytes", 100L * 1024 * 1024);

        for (int i = 0; i < 25; i++) {
            cache.put("t" + i, "f" + i, ("x" + i).getBytes(StandardCharsets.UTF_8));
        }

        assertEquals(10, cache.size());
        assertNull(cache.get("t0"), "最旧的应被淘汰");
        assertNotNull(cache.get("t24"), "最新的应保留");
    }

    @Test
    @DisplayName("总字节超限：按创建时间淘汰直到低于上限")
    void evictsWhenBytesExceedLimit() {
        FileConvertCache cache = new FileConvertCache();
        ReflectionTestUtils.setField(cache, "maxEntries", 100);
        ReflectionTestUtils.setField(cache, "maxTotalBytes", 3000L);

        for (int i = 0; i < 10; i++) {
            cache.put("t" + i, "f" + i, new byte[1000]);
        }

        assertTrue(cache.bytes() <= 3000L, "总字节必须被限制，实际 " + cache.bytes());
        assertTrue(cache.size() <= 3);
    }

    @Test
    @DisplayName("过期条目：读取即失效，定时清理也能移除")
    void expiredEntriesAreRemoved() {
        FileConvertCache cache = new FileConvertCache();
        ReflectionTestUtils.setField(cache, "ttlSeconds", 0L);

        cache.put("t1", "a.pdf", new byte[10]);

        assertNull(cache.get("t1"), "过期后不能再下载");
        // 定时清理对已过期（但未被读取）的条目同样生效
        ReflectionTestUtils.setField(cache, "ttlSeconds", 600L);
        cache.put("t2", "b.pdf", new byte[10]);
        ReflectionTestUtils.setField(cache, "ttlSeconds", 0L);
        cache.purgeExpired();
        assertEquals(0, cache.size());
    }
}
