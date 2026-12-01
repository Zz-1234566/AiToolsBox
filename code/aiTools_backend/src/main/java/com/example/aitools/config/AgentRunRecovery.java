package com.example.aitools.config;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.common.AgentRunStatusEnum;
import com.example.aitools.entity.AgentRun;
import com.example.aitools.mapper.AgentRunMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 智能体「悬挂运行」恢复。
 *
 * <p><b>两类场景</b>：
 * <ul>
 *   <li><b>启动收尾</b>：进程重启/崩溃后，库里遗留的 RUNNING 永远不会被推进，
 *       启动时统一置失败，避免前端一直转圈；</li>
 *   <li><b>周期回收</b>：进程没重启但某次运行的线程僵死（工具卡住、DB 抖动导致收尾写失败），
 *       记录会一直停在 RUNNING。按 {@code heartbeat_at} 判断「很久没动」再收尾 ——
 *       只看 {@code create_time} 会误杀跑得久的正常任务。</li>
 * </ul>
 *
 * <p><b>多实例</b>：本实现是单实例语义。多实例下多个节点可能扫到同一条，
 * 但更新条件带 {@code status = RUNNING}，只有第一个节点生效，重复执行不会产生脏数据。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentRunRecovery implements ApplicationRunner {

    private static final String STARTUP_REASON = "服务重启导致本次运行中断，请重新发送";
    private static final String STALE_REASON = "运行心跳超时，已自动收尾，请重新发送";

    private final AgentRunMapper agentRunMapper;

    /**
     * 心跳超时阈值（分钟）：超过即判定该运行已僵死。
     * <p>必须大于「单次运行最长时长」（SSE 超时 10 分钟），默认 15 分钟。
     */
    @Value("${agent.recovery.heartbeat-timeout-minutes:15}")
    private long heartbeatTimeoutMinutes;

    @Override
    public void run(ApplicationArguments args) {
        recoverOnStartup();
    }

    /** 启动收尾：所有遗留 RUNNING 都是上一次进程留下的，直接置失败 */
    private void recoverOnStartup() {
        try {
            LambdaUpdateWrapper<AgentRun> w = new LambdaUpdateWrapper<>();
            w.eq(AgentRun::getStatus, AgentRunStatusEnum.RUNNING.getCode())
                    .set(AgentRun::getStatus, AgentRunStatusEnum.FAILED.getCode())
                    .set(AgentRun::getErrorMsg, STARTUP_REASON)
                    .set(AgentRun::getFinishedAt, LocalDateTime.now());
            int n = agentRunMapper.update(null, w);
            if (n > 0) {
                log.info("[AgentRunRecovery] 启动收尾 {} 条遗留「运行中」记录", n);
            }
        } catch (Exception e) {
            log.warn("[AgentRunRecovery] 启动收尾失败（不影响启动）: {}", e.getMessage());
        }
    }

    /**
     * 周期回收：心跳超时的 RUNNING 置失败。
     * <p>兼容迁移前的老数据（heartbeat_at 为空）：此时退回按 create_time 判断。
     */
    @Scheduled(fixedDelayString = "${agent.recovery.scan-interval-ms:300000}",
            initialDelayString = "${agent.recovery.initial-delay-ms:60000}")
    public void recoverStaleRuns() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(Math.max(heartbeatTimeoutMinutes, 1));
        try {
            LambdaUpdateWrapper<AgentRun> w = new LambdaUpdateWrapper<>();
            w.eq(AgentRun::getStatus, AgentRunStatusEnum.RUNNING.getCode())
                    .and(q -> q.lt(AgentRun::getHeartbeatAt, cutoff)
                            .or()
                            .isNull(AgentRun::getHeartbeatAt)
                            .lt(AgentRun::getCreateTime, cutoff))
                    .set(AgentRun::getStatus, AgentRunStatusEnum.FAILED.getCode())
                    .set(AgentRun::getErrorMsg, STALE_REASON)
                    .set(AgentRun::getFinishedAt, LocalDateTime.now());
            int n = agentRunMapper.update(null, w);
            if (n > 0) {
                log.warn("[AgentRunRecovery] 回收 {} 条心跳超时（>{} 分钟）的运行记录", n, heartbeatTimeoutMinutes);
            }
        } catch (Exception e) {
            // 扫描失败不能影响业务；下一轮会再试
            log.warn("[AgentRunRecovery] 周期回收失败: {}", e.getMessage());
        }
    }
}
