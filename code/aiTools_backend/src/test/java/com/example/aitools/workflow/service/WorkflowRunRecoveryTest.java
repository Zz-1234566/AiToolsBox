package com.example.aitools.workflow.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.common.WorkflowRunStatusEnum;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 工作流悬挂运行回收。
 *
 * <p>旧实现既没有启动收尾也没有周期回收：进程重启或线程僵死后 status=1 永久残留，
 * 前端只能永远「运行中」。
 */
@ExtendWith(MockitoExtension.class)
class WorkflowRunRecoveryTest {

    @Mock private WorkflowRunMapper workflowRunMapper;
    @Mock private WorkflowRunNotifier workflowRunNotifier;
    private WorkflowRunRecovery recovery;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                WorkflowRun.class);
    }

    @BeforeEach
    void setUp() {
        recovery = new WorkflowRunRecovery(workflowRunMapper, workflowRunNotifier);
        ReflectionTestUtils.setField(recovery, "heartbeatTimeoutMinutes", 30L);
    }

    @Test
    @DisplayName("周期回收：限定 RUNNING + 心跳超时，并逐条发失败通知")
    void staleScanTargetsHeartbeatAndNotifies() {
        WorkflowRun run = runningRun();
        when(workflowRunMapper.selectList(any())).thenReturn(List.of(run));
        when(workflowRunMapper.update(any(), any())).thenReturn(1);

        recovery.recoverStaleRuns();

        Wrapper<WorkflowRun> w = capturedUpdate();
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
        verify(workflowRunNotifier).notifyFinished(eq(run),
                eq(WorkflowRunStatusEnum.FAILED.getCode()), eq(2), eq(1), eq(3000),
                org.mockito.ArgumentMatchers.contains("心跳超时"));
    }

    @Test
    @DisplayName("启动收尾：所有 RUNNING 一律置失败并通知")
    void startupMarksRunningFailedAndNotifies() {
        WorkflowRun run = runningRun();
        when(workflowRunMapper.selectList(any())).thenReturn(List.of(run));
        when(workflowRunMapper.update(any(), any())).thenReturn(1);

        recovery.run(null);

        String sql = capturedUpdate().getSqlSegment().toUpperCase();
        assertTrue(sql.contains("STATUS"), sql);
        assertTrue(!sql.contains("HEARTBEAT_AT"), "启动收尾不需要心跳条件：" + sql);
        verify(workflowRunNotifier).notifyFinished(eq(run),
                eq(WorkflowRunStatusEnum.FAILED.getCode()), eq(2), eq(1), eq(3000),
                org.mockito.ArgumentMatchers.contains("服务重启"));
    }

    @Test
    @DisplayName("条件更新未命中（已被其它线程收尾）→ 不重复通知")
    void doesNotNotifyWhenUpdateMisses() {
        when(workflowRunMapper.selectList(any())).thenReturn(List.of(runningRun()));
        when(workflowRunMapper.update(any(), any())).thenReturn(0);

        recovery.recoverStaleRuns();

        verify(workflowRunNotifier, never()).notifyFinished(any(), anyInt(), anyInt(), anyInt(), any(), any());
    }

    private WorkflowRun runningRun() {
        WorkflowRun run = new WorkflowRun();
        run.setRunId("run-1");
        run.setWorkflowId("wf-1");
        run.setUserId(1L);
        run.setStatus(WorkflowRunStatusEnum.RUNNING.getCode());
        run.setSuccessCount(2);
        run.setFailCount(1);
        run.setDuration(3000);
        run.setCreateTime(LocalDateTime.now().minusHours(1));
        run.setHeartbeatAt(LocalDateTime.now().minusHours(1));
        return run;
    }

    @SuppressWarnings("unchecked")
    private Wrapper<WorkflowRun> capturedUpdate() {
        ArgumentCaptor<Wrapper<WorkflowRun>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(workflowRunMapper).update(isNull(), captor.capture());
        return captor.getValue();
    }
}
