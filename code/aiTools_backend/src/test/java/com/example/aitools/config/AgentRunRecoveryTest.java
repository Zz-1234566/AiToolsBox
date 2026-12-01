package com.example.aitools.config;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.entity.AgentRun;
import com.example.aitools.mapper.AgentRunMapper;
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
 * 智能体悬挂运行回收。
 *
 * <p>只按 create_time 判断会把跑得久的正常任务误杀；这里锁住「按心跳 + 状态」的判据，
 * 以及启动收尾的「全部 RUNNING 置失败」。
 */
@ExtendWith(MockitoExtension.class)
class AgentRunRecoveryTest {

    @Mock private AgentRunMapper agentRunMapper;
    private AgentRunRecovery recovery;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                AgentRun.class);
    }

    @BeforeEach
    void setUp() {
        recovery = new AgentRunRecovery(agentRunMapper);
        ReflectionTestUtils.setField(recovery, "heartbeatTimeoutMinutes", 15L);
    }

    @Test
    @DisplayName("周期回收：限定 RUNNING，且按心跳超时（兼容 heartbeat 为空的老数据）")
    void staleScanTargetsHeartbeat() {
        recovery.recoverStaleRuns();

        Wrapper<AgentRun> w = capturedWrapper();
        String sql = w.getSqlSegment().toUpperCase();
        assertTrue(sql.contains("STATUS"), sql);
        assertTrue(sql.contains("HEARTBEAT_AT"), "必须按心跳判断，不能只看创建时间：" + sql);
        assertTrue(sql.contains("IS NULL"), "迁移前的老数据要能兜底：" + sql);
        java.util.Map<String, Object> params =
                ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) w).getParamNameValuePairs();
        boolean hasCutoff = params.values().stream()
                .filter(LocalDateTime.class::isInstance)
                .map(LocalDateTime.class::cast)
                .anyMatch(t -> t.isBefore(LocalDateTime.now().minusMinutes(10)));
        assertTrue(hasCutoff, "应有 15 分钟前的超时阈值，实际参数=" + params);
    }

    @Test
    @DisplayName("启动收尾：所有 RUNNING 一律置失败")
    void startupMarksAllRunningFailed() {
        recovery.run(null);

        String sql = capturedWrapper().getSqlSegment().toUpperCase();
        assertTrue(sql.contains("STATUS"), sql);
        assertTrue(!sql.contains("HEARTBEAT_AT"), "启动收尾不需要心跳条件：" + sql);
    }

    @SuppressWarnings("unchecked")
    private Wrapper<AgentRun> capturedWrapper() {
        ArgumentCaptor<Wrapper<AgentRun>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(agentRunMapper).update(any(), captor.capture());
        return captor.getValue();
    }
}
