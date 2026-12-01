package com.example.aitools.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 智能体附件地址的信任边界。
 *
 * <p>附件地址最终会进入 {@code NodeExecutor#toMultipartFile}，它既接受本地绝对路径
 * 也接受 http URL；客户端可控的地址若不校验，本地存储部署下可读任意文件或打内网。
 */
class AgentAttachmentUrlTest {

    @Test
    @DisplayName("本站存储地址：/uploads/ 与公网 http(s) 放行")
    void acceptsStorageUrls() {
        assertTrue(AgentController.isSafeAttachmentUrl("/uploads/file/1/abc.pdf"));
        assertTrue(AgentController.isSafeAttachmentUrl(
                "https://bucket-1250000000.cos.ap-shanghai.myqcloud.com/file/1/abc.pdf?sign=x"));
    }

    @Test
    @DisplayName("本地绝对路径 / file: / 反斜杠 / 目录穿越一律拒绝")
    void rejectsLocalPaths() {
        assertFalse(AgentController.isSafeAttachmentUrl("C:/Windows/win.ini"));
        assertFalse(AgentController.isSafeAttachmentUrl("C:\\\\Users\\\\a\\\\secret.txt"));
        assertFalse(AgentController.isSafeAttachmentUrl("file:/etc/passwd"));
        assertFalse(AgentController.isSafeAttachmentUrl("/uploads/../../etc/passwd"));
        assertFalse(AgentController.isSafeAttachmentUrl("\\\\server\\share\\a.txt"));
    }

    @Test
    @DisplayName("内网 / 回环地址拒绝（SSRF）")
    void rejectsInternalHosts() {
        assertFalse(AgentController.isSafeAttachmentUrl("http://127.0.0.1:8080/api/x"));
        assertFalse(AgentController.isSafeAttachmentUrl("http://localhost/x"));
        assertFalse(AgentController.isSafeAttachmentUrl("http://10.14.0.4/x"));
        assertFalse(AgentController.isSafeAttachmentUrl("http://192.168.1.10/x"));
        assertFalse(AgentController.isSafeAttachmentUrl("http://172.20.1.1/x"));
        assertFalse(AgentController.isSafeAttachmentUrl("http://[::1]/x"));
        assertFalse(AgentController.isSafeAttachmentUrl("http://169.254.169.254/latest/meta-data"));
    }
}
