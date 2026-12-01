package com.example.aitools.service.impl;

import com.example.aitools.common.ResultCode;
import com.example.aitools.dto.DocToTextResponse;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.service.AiPromptTemplateService;
import com.example.aitools.service.HistoryService;
import com.example.aitools.service.OcrService;
import com.example.aitools.service.document.DocumentParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.multipart.MultipartFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 文档转文本的降级语义。
 *
 * <p>docx 内嵌图片 OCR 只是「增强项」：OCR 未启用（默认 ocr.enabled=false）或额度不可用时，
 * 已经抽到的文字层不能被这次失败拖垮 —— 旧实现直接抛错，导致默认部署下 docx 全不可用。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DocToTextServiceImplTest {

    private static final Long USER_ID = 1L;
    private static final Long HISTORY_ID = 9L;

    @Mock private DocumentParser documentParser;
    @Mock private OcrService ocrService;
    @Mock private HistoryService historyService;
    @Mock private AiPromptTemplateService promptTemplateService;

    private DocToTextServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DocToTextServiceImpl(documentParser, ocrService, historyService, promptTemplateService);
        when(promptTemplateService.findToolIdByCode(any())).thenReturn(1L);
        when(historyService.createPendingHistory(anyLong(), any(), any(), anyString(), anyString()))
                .thenReturn(HISTORY_ID);
    }

    @Test
    @DisplayName("docx：OCR 不可用时仍返回文字层，并记成功历史")
    void docxKeepsTextLayerWhenOcrUnavailable() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("a.docx");
        when(documentParser.parse(file)).thenReturn("正文内容");
        when(ocrService.recognizeDocxImages(any(), anyInt()))
                .thenThrow(new BusinessException(ResultCode.SERVICE_UNAVAILABLE.getCode(), "识别能力未启用"));

        DocToTextResponse res = service.toText(USER_ID, file);

        assertEquals("正文内容", res.getText());
        assertEquals("text-layer", res.getMethod());
        verify(historyService).completeHistory(eq(HISTORY_ID), contains("正文内容"), anyInt());
    }

    @Test
    @DisplayName("docx：OCR 有结果时两段拼接")
    void docxMergesOcrText() {
        MultipartFile file = mock(MultipartFile.class);
        when(file.isEmpty()).thenReturn(false);
        when(file.getOriginalFilename()).thenReturn("a.docx");
        when(documentParser.parse(file)).thenReturn("正文");
        when(ocrService.recognizeDocxImages(any(), anyInt())).thenReturn("图内文字");

        DocToTextResponse res = service.toText(USER_ID, file);

        assertEquals(true, res.getText().contains("正文") && res.getText().contains("图内文字"));
    }
}
