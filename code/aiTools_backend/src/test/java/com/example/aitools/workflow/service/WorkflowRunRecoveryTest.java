package com.example.aitools.workflow.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.workflow.entity.WorkflowRun;
import com.example.aitools.workflow.mapper.WorkflowRunMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

/**
 * 工作流悬挂运行回收。
 *
 * <p>旧实现既没有启动收尾也没有周期回收：进程重启或线程僵死后 status=1 永久残留，
 * 前端只能永远「运行中」。
 */
@ExtendWith(MockitoExtension.class)
class WorkflowRunRecoveryTest {

    @Mock private WorkflowRunMapper workflowRunMapper;
    private WorkflowRunRecovery recovery;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                WorkflowRun.class);
    }

    @BeforeEach
    void setUp() {
        recovery = new WorkflowRunRecovery(workflowRunMapper);
        ReflectionTestUtils.setField(recovery, "heartbeatTimeoutMinutes", 30L);
    }

    @Test
    @DisplayName("周期回收：限定 RUNNING + 心跳超时（兼容 heartbeat 为空）")
    void staleScanTargetsHeartbeat() {
        recovery.recoverStaleRuns();

        Wrapper<WorkflowRun> w = captured();
        String sql = w.getSqlSegment().toUpperCase();
        assertTrue(sql.contains("STATUS"), sql);
        assertTrue(sql.contains("HEARTBEAT_AT"), sql);
        assertTrue(sql.contains("IS NULL"), sql);
        boolean hasCutoff = ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) w)
                .getParamNameValuePairs().values().stream()
                .filter(LocalDateTime.class::isInstance)
                .map(LocalDateTime.class::cast)
                .anyMatch(t -> t.isBefore(LocalDateTime.now().minusMinutes(20)));
        assertTrue(hasCutoff, "应有 30 分钟前的超时阈值");
    }

    @Test
    @DisplayName("启动收尾：所有 RUNNING 一律置失败")
    void startupMarksRunningFailed() {
        recovery.run(null);

        String sql = captured().getSqlSegment().toUpperCase();
        assertTrue(sql.contains("STATUS"), sql);
        assertTrue(!sql.contains("HEARTBEAT_AT"), "启动收尾不需要心跳条件：" + sql);
    }

    @SuppressWarnings("unchecked")
    private Wrapper<WorkflowRun> captured() {
        ArgumentCaptor<Wrapper<WorkflowRun>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(workflowRunMapper).update(any(), captor.capture());
        return captor.getValue();
    }
}
