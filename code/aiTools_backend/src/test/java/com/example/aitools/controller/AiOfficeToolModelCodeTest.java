package com.example.aitools.controller;

import com.example.aitools.dto.AiSummaryDTO;
import com.example.aitools.dto.AiWorkSummaryDTO;
import com.example.aitools.handler.HandlerFactory;
import com.example.aitools.service.AiOfficeToolService;
import com.example.aitools.service.BatchTaskService;
import com.example.aitools.service.BatchUploadService;
import com.example.aitools.service.ModelCredentialResolver;
import com.example.aitools.service.ToolOutputService;
import com.example.aitools.utils.AuthUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.web.multipart.MultipartFile;

import java.util.concurrent.Executor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户选中的模型必须真正到达底层调用。
 *
 * <p>此前周报 / 会议纪要 / 重点提取 / OCR 四个加工工具的控制器都不读 {@code modelCode}，
 * Jackson 静默忽略未知字段，用户以为在用自己选的模型，实际走系统默认 —— 且无任何提示。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiOfficeToolModelCodeTest {

    private static final Long USER_ID = 1L;
    private static final String MODEL = "my-model";

    @Mock private AiOfficeToolService service;
    @Mock private AuthUtil authUtil;
    @Mock private BatchTaskService batchTaskService;
    @Mock private BatchUploadService batchUploadService;
    @Mock private HandlerFactory handlerFactory;
    @Mock private ModelCredentialResolver credentialResolver;
    @Mock private ToolOutputService toolOutputService;
    @Mock private HttpServletRequest request;
    @Mock private MultipartFile file;

    private AiOfficeToolController controller;

    @BeforeEach
    void setUp() {
        Executor direct = Runnable::run;
        controller = new AiOfficeToolController(service, authUtil, batchTaskService, batchUploadService,
                handlerFactory, credentialResolver, toolOutputService, direct, direct);
        when(authUtil.getUserIdFromRequest(request)).thenReturn(USER_ID);
    }

    @Test
    @DisplayName("周报 / 会议纪要 / 重点提取：modelCode 与 apiKey 透传到 Service")
    void streamEndpointsPassModelCode() {
        AiWorkSummaryDTO dto = new AiWorkSummaryDTO();
        dto.setContent("内容");
        dto.setModelCode(MODEL);
        dto.setApiKey("k1");

        controller.weeklyReportStream(dto, request);
        controller.meetingMinutesStream(dto, request);
        controller.documentSummaryTextStream(dto, request);

        verify(credentialResolver, org.mockito.Mockito.times(3)).requireCapability(MODEL, "text");
        verify(service).aiWeeklyReportStream(eq(USER_ID), eq("内容"), any(), any(), any(),
                eq("k1"), eq(MODEL), any());
        verify(service).aiMeetingMinutesStream(eq(USER_ID), eq("内容"), any(), any(), any(),
                eq("k1"), eq(MODEL), any());
        verify(service).aiDocKeypointTextStream(eq(USER_ID), eq("内容"), any(), any(), any(),
                eq("k1"), eq(MODEL), any());
    }

    @Test
    @DisplayName("文件类：文档重点提取与 OCR 同样透传")
    void fileEndpointsPassModelCode() {
        AiSummaryDTO dto = new AiSummaryDTO();
        dto.setModelCode(MODEL);
        dto.setApiKey("k1");

        controller.documentSummaryStream(file, dto, request);
        controller.ocrRecognizeStream(file, dto, request);

        verify(credentialResolver, org.mockito.Mockito.times(2)).requireCapability(MODEL, "text");
        verify(service).aiDocumentSummaryStream(eq(USER_ID), eq(file), any(), any(), any(),
                eq("k1"), eq(MODEL), any());
        verify(service).aiOcrStream(eq(USER_ID), eq(file), any(), any(), any(),
                eq("k1"), eq(MODEL), any());
    }

    @Test
    @DisplayName("会议纪要 JSON 路由：handler 也收到 modelCode")
    void meetingJsonPassesModelCode() {
        AiWorkSummaryDTO dto = new AiWorkSummaryDTO();
        dto.setContent("内容");
        dto.setModelCode(MODEL);
        dto.setApiKey("k1");
        when(handlerFactory.get("json-single")).thenReturn(new StubJsonHandler());

        controller.meetingMinutesJson(dto, request);

        verify(credentialResolver).requireCapability(MODEL, "text");
    }

    /** 仅用于让 controller 调通，不关心返回值 */
    private static class StubJsonHandler implements com.example.aitools.handler.AiToolHandler {
        @Override
        public String handleSingleText(String toolCode, Long userId, String content,
                                       String promptFormat, String promptGenerate, Long promptId,
                                       java.util.function.Consumer<String> onChunk) {
            return "";
        }

        @Override
        public String handleSingleJson(String toolCode, Long userId, String content,
                                       String promptFormat, String promptGenerate, Long promptId) {
            return "[]";
        }

        @Override
        public String handleSingleJson(String toolCode, Long userId, String content,
                                       String promptFormat, String promptGenerate, Long promptId,
                                       String apiKey, String modelCode) {
            return "[]";
        }

        @Override
        public com.example.aitools.dto.BatchProcessResult handleBatchText(String toolCode, Long userId,
                                                                          java.util.List<com.example.aitools.dto.BatchFilePayload> files,
                                                                          String promptFormat, String promptGenerate, Long promptId,
                                                                          String batchId) {
            return null;
        }

        @Override
        public com.example.aitools.dto.BatchProcessResult handleBatchJson(String toolCode, Long userId,
                                                                          java.util.List<com.example.aitools.dto.BatchFilePayload> files,
                                                                          String promptFormat, String promptGenerate, Long promptId,
                                                                          String batchId) {
            return null;
        }
    }
}
