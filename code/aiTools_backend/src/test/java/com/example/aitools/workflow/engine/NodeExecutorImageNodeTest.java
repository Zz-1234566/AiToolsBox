package com.example.aitools.workflow.engine;

import com.example.aitools.ai.AiClient;
import com.example.aitools.config.FileConfig;
import com.example.aitools.dto.FileUploadResponse;
import com.example.aitools.dto.SegmentResult;
import com.example.aitools.mapper.AiToolMapper;
import com.example.aitools.service.AiPromptTemplateService;
import com.example.aitools.service.FileStorageService;
import com.example.aitools.service.HistoryService;
import com.example.aitools.service.OcrService;
import com.example.aitools.service.SegmentationService;
import com.example.aitools.service.TranscribeService;
import com.example.aitools.service.document.DocumentParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * image 输入节点必须按工具编码分派。
 *
 * <p>旧实现只按 input_type 分派，抠图/换底节点实际跑的是 OCR（付费文本接口），
 * 用户拿到的结果与声明的 image 产物完全不符。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NodeExecutorImageNodeTest {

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
    void setUp() throws Exception {
        executor = new NodeExecutor(transcribeService, documentParser, ocrService, aiClient,
                aiPromptTemplateService, aiToolMapper, historyService, fileConfig,
                segmentationService, fileStorageService);
        when(fileConfig.getUploadDir()).thenReturn(uploadRoot.toString());
        Path dir = Files.createDirectories(uploadRoot.resolve("file/1"));
        Files.write(dir.resolve("a.png"), new byte[]{1, 2, 3});
        FileUploadResponse up = new FileUploadResponse();
        up.setFileUrl("/uploads/ai-bg/result.png");
        when(fileStorageService.store(any(), anyString(), anyString(), anyString())).thenReturn(up);
        when(segmentationService.removeBackgroundTransparent(any()))
                .thenReturn(new SegmentResult(new byte[]{9}, 1, 1, "image/png"));
        when(segmentationService.removeBackground(any(), anyString()))
                .thenReturn(new SegmentResult(new byte[]{8}, 1, 1, "image/png"));
    }

    @Test
    @DisplayName("image-bg-remover：走抠图，不走 OCR")
    void bgRemoverUsesSegmentation() {
        String out = executor.runImageNode("image-bg-remover", "/uploads/file/1/a.png", Map.of());

        verify(segmentationService).removeBackgroundTransparent(any());
        verify(ocrService, never()).recognizeText(any());
        assertTrue(out.contains("背景已去除"), out);
        assertTrue(out.contains("/uploads/ai-bg/result.png"), out);
    }

    @Test
    @DisplayName("id-photo-bg-change：带上 backgroundColor")
    void idPhotoUsesColor() {
        executor.runImageNode("id-photo-bg-change", "/uploads/file/1/a.png",
                Map.of("backgroundColor", "red"));

        verify(segmentationService).removeBackground(any(), org.mockito.ArgumentMatchers.eq("red"));
        verify(ocrService, never()).recognizeText(any());
    }

    @Test
    @DisplayName("其他 image 工具（OCR 识别）仍走 OCR")
    void otherImageToolsStillOcr() {
        when(ocrService.recognizeText(any())).thenReturn("识别文字");

        String out = executor.runImageNode("ocr-recognize", "/uploads/file/1/a.png", Map.of());

        assertTrue(out.contains("识别文字"), out);
    }
}
