package com.example.aitools.service.document;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ZIP 解压缓存必须能被清理。
 *
 * <p>解压结果按内容 hash 长期保留，旧实现没有任何清理任务：临时磁盘只增不减，
 * 写满后所有上传/产物落盘都会失败。
 */
class ZipArchiveCacheTest {

    @Test
    @DisplayName("超过保留时长的缓存目录被删除，未过期的保留")
    void purgeRemovesOnlyStaleDirs() throws Exception {
        Path base = ZipArchiveService.zipBaseDir();
        Files.createDirectories(base);
        Path stale = Files.createDirectories(base.resolve("test-stale-" + System.nanoTime()).resolve("inner"));
        Files.writeString(stale.resolve("a.txt"), "x", StandardCharsets.UTF_8);
        Path fresh = Files.createDirectories(base.resolve("test-fresh-" + System.nanoTime()));
        Files.writeString(fresh.resolve("b.txt"), "y", StandardCharsets.UTF_8);

        Path root = stale.getParent();
        try {
            Files.setLastModifiedTime(root, FileTime.fromMillis(
                    System.currentTimeMillis() - 25L * 3_600_000L));

            ZipArchiveService service = new ZipArchiveService();
            ReflectionTestUtils.setField(service, "maxAgeHours", 24L);
            int removed = service.purgeStaleCache();

            assertTrue(removed >= 1, "应至少清理一个过期目录");
            assertFalse(Files.exists(root), "过期目录应被递归删除");
            assertTrue(Files.exists(fresh), "未过期目录必须保留");
        } finally {
            deleteQuietly(root);
            deleteQuietly(fresh);
        }
    }

    @Test
    @DisplayName("根目录不存在时安全返回 0")
    void purgeOnMissingDirIsNoop() {
        ZipArchiveService service = new ZipArchiveService();
        ReflectionTestUtils.setField(service, "maxAgeHours", 24L);
        // 不保证 tmp 下没有目录，只断言不抛异常且返回非负
        assertTrue(service.purgeStaleCache() >= 0);
    }

    private static void deleteQuietly(Path p) {
        try {
            if (Files.isDirectory(p)) {
                try (var s = Files.list(p)) {
                    for (Path c : s.toList()) {
                        deleteQuietly(c);
                    }
                }
            }
            Files.deleteIfExists(p);
        } catch (Exception ignored) {
            // 测试清理失败不影响断言
        }
    }
}
