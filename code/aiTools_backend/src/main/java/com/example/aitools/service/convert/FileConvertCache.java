package com.example.aitools.service.convert;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 文件转换结果的短期下载缓存（token → 处理后的字节）。
 *
 * <p><b>为什么要单独成类</b>：旧实现是 Controller 里的 `static Map`，只存不清理 —
 * 过期条目只有在下一次转换时才惰性删除，且没有条目数/字节数上限。高并发转换 20MB 文件时，
 * 堆占用随「近 10 分钟转换量」线性增长，最坏 OOM 并波及其他模块。
 *
 * <p>现在：①写入时按 TTL 清理 + 超出条目/总字节时淘汰最旧；②定时清理过期条目，
 * 与是否有新转换无关；③下载后条目仍保留到 TTL（用户可能重复下载）。
 */
@Slf4j
@Component
public class FileConvertCache {

    /** 默认 10 分钟（可用 convert.cache.ttl-seconds 覆盖） */
    @Value("${convert.cache.ttl-seconds:600}")
    private long ttlSeconds = 600;

    /** 条目上限：50 个（转换结果平均 1–20MB） */
    @Value("${convert.cache.max-entries:50}")
    private int maxEntries = 50;

    /** 总字节上限：默认 200MB */
    @Value("${convert.cache.max-total-bytes:209715200}")
    private long maxTotalBytes = 200L * 1024 * 1024;

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();

    /** 写入序号：同一毫秒内写入多条时，淘汰顺序仍然稳定（FIFO） */
    private final java.util.concurrent.atomic.AtomicLong sequence = new java.util.concurrent.atomic.AtomicLong();

    /** 一条缓存记录（不可变） */
    public static final class Entry {
        private final String fileName;
        private final byte[] bytes;
        private final long createdAt;
        private final long seq;

        Entry(String fileName, byte[] bytes, long createdAt, long seq) {
            this.fileName = fileName;
            this.bytes = bytes;
            this.createdAt = createdAt;
            this.seq = seq;
        }

        public String getFileName() {
            return fileName;
        }

        public byte[] getBytes() {
            return bytes;
        }

        public long getCreatedAt() {
            return createdAt;
        }
    }

    /** 写入：先清过期，再按上限淘汰最旧 */
    public void put(String token, String fileName, byte[] bytes) {
        if (token == null || token.isBlank() || bytes == null) {
            return;
        }
        cache.put(token, new Entry(fileName, bytes,
                System.currentTimeMillis(), sequence.incrementAndGet()));
        purgeExpired();
        evictUntilWithinLimits();
    }

    /** 读取：过期即删除并返回 null */
    public Entry get(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Entry e = cache.get(token);
        if (e == null) {
            return null;
        }
        if (isExpired(e)) {
            cache.remove(token, e);
            return null;
        }
        return e;
    }

    public void remove(String token) {
        if (token != null) {
            cache.remove(token);
        }
    }

    /** 定时清理：不依赖是否有新转换（旧实现只在下次 /do 时惰性清理） */
    @Scheduled(fixedDelayString = "${convert.cache.cleanup-interval-ms:60000}")
    public void purgeExpired() {
        int before = cache.size();
        cache.entrySet().removeIf(e -> isExpired(e.getValue()));
        int removed = before - cache.size();
        if (removed > 0) {
            log.debug("[file-convert] 清理过期缓存 {} 条，剩余 {}", removed, cache.size());
        }
    }

    /** 超出条目/字节上限时，按创建时间从旧到新淘汰 */
    private void evictUntilWithinLimits() {
        if (cache.size() <= maxEntries && totalBytes() <= maxTotalBytes) {
            return;
        }
        List<Map.Entry<String, Entry>> entries = new ArrayList<>(cache.entrySet());
        // 先按写入序号（稳定 FIFO）；createdAt 仅用于展示/调试
        entries.sort(Comparator.comparingLong(e -> e.getValue().seq));
        int idx = 0;
        while (idx < entries.size()
                && (cache.size() > maxEntries || totalBytes() > maxTotalBytes)) {
            String key = entries.get(idx++).getKey();
            Entry removed = cache.remove(key);
            if (removed != null) {
                log.debug("[file-convert] 缓存达到上限，淘汰 token={} size={}", key, removed.bytes.length);
            }
        }
    }

    private boolean isExpired(Entry e) {
        return System.currentTimeMillis() - e.createdAt >= Math.max(ttlSeconds, 0) * 1000L;
    }

    private long totalBytes() {
        long total = 0;
        for (Entry e : cache.values()) {
            total += e.bytes.length;
        }
        return total;
    }

    /** 供单测断言 */
    int size() {
        return cache.size();
    }

    /** 供单测断言 */
    long bytes() {
        return totalBytes();
    }
}
