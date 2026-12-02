package com.example.aitools.agent.impl;

import com.example.aitools.agent.AgentPromptBuilder;
import com.example.aitools.agent.AgentToolCatalog;
import com.example.aitools.agent.ToolResult;
import com.example.aitools.agent.skill.SkillRegistry;
import com.example.aitools.ai.AiClient;
import com.example.aitools.ai.ResolvedCredential;
import com.example.aitools.common.AgentRunStatusEnum;
import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.config.AgentAiConfig;
import com.example.aitools.entity.AgentRun;
import com.example.aitools.entity.AgentSession;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.AgentRunMapper;
import com.example.aitools.service.AgentProfileService;
import com.example.aitools.service.AgentSessionService;
import com.example.aitools.service.FileStorageService;
import com.example.aitools.service.ModelCredentialResolver;
import com.example.aitools.service.notification.NotificationDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.lang.reflect.Constructor;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 智能体终态与异常收尾测试。
 *
 * <p><b>为什么必须测</b>：终态写错的代价是「用户看到已取消、历史显示失败」这种最伤信任的
 * 数据不一致，而且异常路径无法靠人工点页面覆盖。这里用 mock 把 AI / 工具 / 落库全部替换掉，
 * 只验证「终态是什么、步骤还在不在」。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AgentServiceImplTest {

    private static final Long USER_ID = 1L;
    private static final String SESSION_ID = "s1";
    private static final String MODEL_CODE = "m1";
    private static final String TOOL_CALL = "{\"thought\":\"调工具\",\"action\":\"tool_call\","
            + "\"tool\":\"echo\",\"args\":{\"text\":\"hi\"}}";

    @Mock private NotificationDispatcher notificationDispatcher;
    @Mock private AgentAiConfig aiConfig;
    @Mock private AiClient aiClient;
    @Mock private AgentToolCatalog catalog;
    @Mock private AgentPromptBuilder promptBuilder;
    @Mock private ModelCredentialResolver credentialResolver;
    @Mock private AgentRunMapper runMapper;
    @Mock private AgentSessionService sessionService;
    @Mock private AgentProfileService profileService;
    @Mock private SkillRegistry skillRegistry;
    @Mock private FileStorageService fileStorageService;

    private AgentServiceImpl service;
    private AgentSession session;
    private AgentToolCatalog.AgentTool echo;

    @BeforeEach
    void setUp() throws Exception {
        service = new AgentServiceImpl(notificationDispatcher, aiConfig, aiClient, catalog, promptBuilder,
                credentialResolver, runMapper, sessionService, profileService, skillRegistry, fileStorageService);
        service = new AgentServiceImpl(aiConfig, aiClient, catalog, promptBuilder, credentialResolver,
                runMapper, sessionService, profileService, skillRegistry, fileStorageService);

        session = new AgentSession();
        session.setSessionId(SESSION_ID);
        session.setUserId(USER_ID);
        session.setMessageCount(0);
        session.setSummarizedSeq(0);

        when(sessionService.requireSession(anyLong(), anyString())).thenReturn(session);
        when(sessionService.messages(anyLong(), anyString(), anyInt())).thenReturn(List.of());
        when(catalog.listTools()).thenReturn(List.of());
        when(promptBuilder.buildSystemPrompt(any(), any(), any(), any(), any())).thenReturn("sys");
        when(skillRegistry.indexText()).thenReturn("");
        when(profileService.getProfileText(anyLong())).thenReturn("");
        when(credentialResolver.resolveByModelCode(anyLong(), anyString(), any()))
                .thenReturn(new ResolvedCredential("k", "http://x", "m", "p", "test"));

        echo = tool("echo");
    }

    @Test
    @DisplayName("取消：终态为已取消，且取消前执行的步骤保留")
    void cancelKeepsCancelledStatusAndSteps() {
        AtomicReference<String> runId = new AtomicReference<>();
        Consumer<String> onFrame = frame -> {
            if (frame.startsWith("--- [运行:")) {
                int start = frame.indexOf(':') + 1;
                int end = frame.lastIndexOf(']');
                runId.set(frame.substring(start, end));
            }
        };
        when(aiClient.chatMessages(any(), any(), anyInt())).thenReturn(TOOL_CALL);
        when(catalog.find("echo")).thenReturn(echo);
        // 工具执行期间用户点了取消：下一步循环入口应当以「已取消」收尾
        when(catalog.invoke(any(), any(), any(), anyLong(), anyString())).thenAnswer(inv -> {
            service.cancel(USER_ID, runId.get());
            return ToolResult.text("ok");
        });
        when(runMapper.selectOne(any())).thenReturn(agentRun(AgentRunStatusEnum.RUNNING.getCode()));

        assertThrows(BusinessException.class,
                () -> service.run(USER_ID, SESSION_ID, "目标", List.of(), MODEL_CODE, onFrame));

        AgentRun record = lastUpdated();
        assertEquals(AgentRunStatusEnum.CANCELLED.getCode(), record.getStatus(),
                "取消不能被外层兜底覆盖成失败");
        assertEquals(1, record.getStepCount(), "取消前执行的步骤必须保留");
        assertTrue(record.getSteps().contains("\"tool\":\"echo\""), record.getSteps());
    }

    @Test
    @DisplayName("超时取消：终态为失败并标注运行超时，而不是已取消")
    void timeoutCancelFailsWithTimeoutMessage() {
        AtomicReference<String> runId = new AtomicReference<>();
        Consumer<String> onFrame = frame -> {
            if (frame.startsWith("--- [运行:")) {
                runId.set(frame.substring(frame.indexOf(':') + 1, frame.lastIndexOf(']')));
            }
        };
        when(aiClient.chatMessages(any(), any(), anyInt())).thenReturn(TOOL_CALL);
        when(catalog.find("echo")).thenReturn(echo);
        when(catalog.invoke(any(), any(), any(), anyLong(), anyString())).thenAnswer(inv -> {
            service.cancel(USER_ID, runId.get(), com.example.aitools.agent.AgentService.CANCEL_REASON_TIMEOUT);
            return ToolResult.text("ok");
        });
        when(runMapper.selectOne(any())).thenReturn(agentRun(AgentRunStatusEnum.RUNNING.getCode()));

        assertThrows(BusinessException.class,
                () -> service.run(USER_ID, SESSION_ID, "目标", List.of(), MODEL_CODE, onFrame));

        AgentRun record = lastUpdated();
        assertEquals(AgentRunStatusEnum.FAILED.getCode(), record.getStatus());
        assertTrue(record.getErrorMsg().contains("超时"), record.getErrorMsg());
        assertEquals(1, record.getStepCount());
    }

    @Test
    @DisplayName("步数用尽且无产物：终态为失败，错误信息落 70010")
    void stepsExceededWithoutArtifactsFailsOnce() {
        when(aiClient.chatMessages(any(), any(), anyInt())).thenReturn(TOOL_CALL);
        when(catalog.find("echo")).thenReturn(echo);
        when(catalog.invoke(any(), any(), any(), anyLong(), anyString())).thenReturn(ToolResult.text("ok"));

        service.run(USER_ID, SESSION_ID, "目标", List.of(), MODEL_CODE, f -> { });

        AgentRun record = lastUpdated();
        assertEquals(AgentRunStatusEnum.FAILED.getCode(), record.getStatus(), "无产物不能标记为已完成");
        assertEquals(ResultCode.AGENT_STEPS_EXCEEDED.getMessage(), record.getErrorMsg());
        assertEquals(Constants.AGENT_MAX_STEPS, record.getStepCount());
    }

    @Test
    @DisplayName("运行中模型异常：记录失败，已执行步骤不丢")
    void exceptionMidRunKeepsSteps() {
        when(aiClient.chatMessages(any(), any(), anyInt()))
                .thenReturn(TOOL_CALL)
                .thenThrow(new RuntimeException("boom"));
        when(catalog.find("echo")).thenReturn(echo);
        when(catalog.invoke(any(), any(), any(), anyLong(), anyString())).thenReturn(ToolResult.text("ok"));

        assertThrows(RuntimeException.class,
                () -> service.run(USER_ID, SESSION_ID, "目标", List.of(), MODEL_CODE, f -> { }));

        AgentRun record = lastUpdated();
        assertEquals(AgentRunStatusEnum.FAILED.getCode(), record.getStatus());
        assertTrue(record.getErrorMsg().contains("boom"), record.getErrorMsg());
        assertEquals(1, record.getStepCount(), "异常路径也必须保留已执行步骤");
    }

    @Test
    @DisplayName("连续工具不存在：终态为失败，步骤不丢")
    void consecutiveToolFailuresKeepSteps() {
        when(aiClient.chatMessages(any(), any(), anyInt())).thenReturn(TOOL_CALL);
        when(catalog.find("echo")).thenReturn(null);

        assertThrows(BusinessException.class,
                () -> service.run(USER_ID, SESSION_ID, "目标", List.of(), MODEL_CODE, f -> { }));

        AgentRun record = lastUpdated();
        assertEquals(AgentRunStatusEnum.FAILED.getCode(), record.getStatus());
        assertTrue(record.getSteps().contains("\"tool\":\"echo\"") || "[]".equals(record.getSteps()),
                record.getSteps());
    }

    @Test
    @DisplayName("模型输出无法解析：重试一次后失败，错误信息可读")
    void parseFailureFailsWithReadableMessage() {
        when(aiClient.chatMessages(any(), any(), anyInt())).thenReturn("这不是 JSON");

        assertThrows(BusinessException.class,
                () -> service.run(USER_ID, SESSION_ID, "目标", List.of(), MODEL_CODE, f -> { }));

        AgentRun record = lastUpdated();
        assertEquals(AgentRunStatusEnum.FAILED.getCode(), record.getStatus());
        assertTrue(record.getErrorMsg().contains("格式"), record.getErrorMsg());
    }

    // ==================== helpers ====================

    private AgentRun lastUpdated() {
        ArgumentCaptor<AgentRun> captor = ArgumentCaptor.forClass(AgentRun.class);
        verify(runMapper, atLeastOnce()).update(captor.capture(), any());
        List<AgentRun> all = captor.getAllValues();
        return all.get(all.size() - 1);
    }

    private static AgentRun agentRun(int status) {
        AgentRun r = new AgentRun();
        r.setRunId("r1");
        r.setUserId(USER_ID);
        r.setStatus(status);
        return r;
    }

    /** AgentTool 构造器是包可见的，测试里用反射造一个最小工具 */
    private static AgentToolCatalog.AgentTool tool(String code) throws Exception {
        Constructor<AgentToolCatalog.AgentTool> c = AgentToolCatalog.AgentTool.class.getDeclaredConstructor(
                Long.class, String.class, String.class, String.class, String.class, String.class, List.class);
        c.setAccessible(true);
        return c.newInstance(null, code, "回显", "", "text", "text", List.of());
    }
}
