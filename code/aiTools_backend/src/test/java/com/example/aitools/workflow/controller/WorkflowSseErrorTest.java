package com.example.aitools.workflow.controller;

import com.example.aitools.common.ResultCode;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.utils.AuthUtil;
import com.example.aitools.workflow.dto.WorkflowResumeRequest;
import com.example.aitools.workflow.dto.WorkflowRunRequest;
import com.example.aitools.workflow.service.WorkflowService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * 工作流 SSE 端点的校验错误契约。
 *
 * <p>本端点 produces=text/event-stream，异常若冒泡到 GlobalExceptionHandler，
 * 返回的 Result 无法按该媒体类型写出 → 客户端只拿到 406 空响应。
 * 这里锁住「校验失败必须变成可读的 error 帧」。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkflowSseErrorTest {

    @Mock private WorkflowService workflowService;
    @Mock private AuthUtil authUtil;
    @Mock private HttpServletRequest request;

    private WorkflowController controller;

    @BeforeEach
    void setUp() {
        controller = new WorkflowController(workflowService, authUtil);
        when(authUtil.getUserIdFromRequest(request)).thenReturn(1L);
    }

    @Test
    @DisplayName("run/stream 校验失败：返回 SSE error 帧而不是抛异常")
    void runStreamValidationErrorBecomesFrame() {
        doThrow(new BusinessException(ResultCode.WORKFLOW_INVALID.getCode(),
                "存在起始节点未填写输入，请先填写或上传"))
                .when(workflowService).runStream(anyLong(), anyString(), any(), any(), any());

        Object out = controller.runStream("wf1", new WorkflowRunRequest(), request);

        assertTrue(out instanceof ResponseEntity, "必须是带 body 的响应");
        @SuppressWarnings("unchecked")
        ResponseEntity<String> resp = (ResponseEntity<String>) out;
        assertEquals(200, resp.getStatusCode().value());
        assertNotNull(resp.getHeaders().getContentType());
        assertTrue(resp.getHeaders().getContentType().isCompatibleWith(MediaType.TEXT_EVENT_STREAM));
        assertTrue(resp.getBody().startsWith("data:"), resp.getBody());
        assertTrue(resp.getBody().contains("存在起始节点未填写输入"), resp.getBody());
        assertTrue(resp.getBody().contains("\"type\":\"error\""), resp.getBody());
    }

    @Test
    @DisplayName("run/resume 校验失败：同样返回 error 帧")
    void resumeValidationErrorBecomesFrame() {
        doThrow(new BusinessException(ResultCode.WORKFLOW_INVALID.getCode(), "该运行没有节点结果"))
                .when(workflowService).runStreamResume(anyLong(), anyString(), any(), any(), any());

        Object out = controller.runResume("wf1", new WorkflowResumeRequest(), request);

        @SuppressWarnings("unchecked")
        ResponseEntity<String> resp = (ResponseEntity<String>) out;
        assertTrue(resp.getBody().contains("该运行没有节点结果"), resp.getBody());
    }

    @Test
    @DisplayName("错误文案含引号/换行时仍是合法 JSON")
    void errorFrameJsonEscapes() throws Exception {
        String json = WorkflowController.errorFrameJson("他说\"别跑\"\n第二行");

        com.fasterxml.jackson.databind.JsonNode node =
                new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
        assertEquals("error", node.get("type").asText());
        assertEquals("他说\"别跑\"\n第二行", node.get("message").asText());
    }
}
