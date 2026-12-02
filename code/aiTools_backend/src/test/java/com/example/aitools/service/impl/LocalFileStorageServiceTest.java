package com.example.aitools.service.impl;

import com.example.aitools.config.FileConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 本地存储 URL 归一化测试。
 *
 * <p><b>为什么值得测</b>：上传接口返回的是完整 URL（含 /uploads/），
 * 智能体附件/历史产物会把它再交给 signUrl；若不去重上传目录，
 * 会拼出 /uploads/uploads/...，本地模式下附件直接报「文件不存在」。
 */
class LocalFileStorageServiceTest {

    @TempDir
    Path tempDir;

    private LocalFileStorageService service(String publicBaseUrl) throws Exception {
        FileConfig config = new FileConfig();
        config.setUploadDir(tempDir.toString());
        config.setPublicBaseUrl(publicBaseUrl);
        LocalFileStorageService service = new LocalFileStorageService(config);
        service.init();
        return service;
    }

    @Test
    @DisplayName("完整本地 URL / 已带前缀路径 → 不重复拼 uploads/")
    void signUrlDoesNotDuplicateUploadsPrefix() throws Exception {
        LocalFileStorageService service = service("");

        assertEquals("/uploads/file/1/a.pdf", service.signUrl("/uploads/file/1/a.pdf"));
        assertEquals("/uploads/file/1/a.pdf",
                service.signUrl("http://127.0.0.1:8080/uploads/file/1/a.pdf"));
        assertEquals("/uploads/tool-output/a.png", service.signUrl("tool-output/a.png"));
    }

    @Test
    @DisplayName("delete 支持 key / 完整 URL，且不会越出 uploads 目录")
    void deleteRemovesStoredFile() throws Exception {
        LocalFileStorageService service = service("");
        var stored = service.store("hello".getBytes(), "a.txt", "text/plain", "tool-output");
        Path file = tempDir.resolve(stored.getCosKey());
        assertEquals(true, Files.exists(file));

        service.delete("http://127.0.0.1:8080/uploads/" + stored.getCosKey());
        assertFalse(Files.exists(file));
        // 目录穿越/非法 key 不删除任何文件，也不抛异常
        service.delete("../../etc/passwd");
    }

    @Test
    @DisplayName("配置对外基址 → 返回可直接访问的绝对 URL")
    void signUrlUsesPublicBaseUrl() throws Exception {
        LocalFileStorageService service = service("http://192.168.1.10:8080/");

        assertEquals("http://192.168.1.10:8080/uploads/file/1/a.pdf",
                service.signUrl("/uploads/file/1/a.pdf"));
    }
}
