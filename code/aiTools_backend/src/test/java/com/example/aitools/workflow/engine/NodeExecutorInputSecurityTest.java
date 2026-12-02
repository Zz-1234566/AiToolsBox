package com.example.aitools.workflow.engine;

import com.example.aitools.ai.AiClient;
import com.example.aitools.config.FileConfig;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.service.AiPromptTemplateService;
import com.example.aitools.service.HistoryService;
import com.example.aitools.service.OcrService;
import com.example.aitools.service.FileStorageService;
import com.example.aitools.service.SegmentationService;
import com.example.aitools.service.TranscribeService;
import com.example.aitools.service.document.DocumentParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

/**
 * 工作流节点输入的信任边界。
 *
 * <p>输入是用户请求里可控的字符串。旧实现把它直接当本地路径读 / 当任意 URL 下载，
 * 等于「任意文件读取 + SSRF」。这里锁住：只接受本站上传目录、本站 /uploads 地址、
 * 对象存储域名；其余一律拒绝。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NodeExecutorInputSecurityTest {

    @Mock private TranscribeService transcribeService;
    @Mock private DocumentParser documentParser;
    @Mock private OcrService ocrService;
    @Mock private AiClient aiClient;
    @Mock private AiPromptTemplateService aiPromptTemplateService;
    @Mock private AiToolMapper aiToolMapper;
    @Mock private HistoryService historyService;
    @Mock private FileConfig fileConfig;
    @Mock private SegmentationService segmentationService;
    @Mock private FileStorageService fileStorageService;

    @TempDir Path uploadRoot;

    private NodeExecutor executor;

    @BeforeEach
    void setUp() {
        executor = new NodeExecutor(transcribeService, documentParser, ocrService, aiClient,
                aiPromptTemplateService, aiToolMapper, historyService, fileConfig,
                segmentationService, fileStorageService);
        when(fileConfig.getUploadDir()).thenReturn(uploadRoot.toString());
    }

    @Test
    @DisplayName("本地绝对路径 / file: / 穿越 / 非白名单域名 / 元数据地址全部拒绝")
    void rejectsUntrustedInputs() {
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("C:\\Windows\\win.ini", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("/etc/passwd", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("file:/etc/passwd", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("/uploads/../../etc/passwd", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("https://evil.example.com/a.pdf", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("http://127.0.0.1:8080/api/workflow/list", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("http://169.254.169.254/latest/meta-data", "x"));
        assertThrows(BusinessException.class,
                () -> executor.toMultipartFile("http://169.254.169.254/uploads/a.pdf", "x"));
    }

    @Test
    @DisplayName("本站 /uploads 相对地址可读，且不能越出上传目录")
    void readsUploadedFileWithinRoot() throws Exception {
        Path dir = Files.createDirectories(uploadRoot.resolve("file/1"));
        Files.writeString(dir.resolve("a.txt"), "hello", StandardCharsets.UTF_8);

        MultipartFile mf = executor.toMultipartFile("/uploads/file/1/a.txt", "x");

        assertEquals("hello", new String(mf.getBytes(), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("data URL 仍可用（内部可信路径），超过大小上限拒绝")
    void dataUrlStillWorks() {
        String small = "data:text/plain;base64," + java.util.Base64.getEncoder()
                .encodeToString("ok".getBytes(StandardCharsets.UTF_8));
        MultipartFile mf = executor.toMultipartFile(small, "x");
        assertEquals(2, mf.getSize());

        byte[] big = new byte[(int) (20 * 1024 * 1024) + 16];
        String huge = "data:application/octet-stream;base64,"
                + java.util.Base64.getEncoder().encodeToString(big);
        assertThrows(BusinessException.class, () -> executor.toMultipartFile(huge, "x"));
    }
}
