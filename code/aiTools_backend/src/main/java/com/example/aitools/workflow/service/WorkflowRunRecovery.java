package com.example.aitools.workflow.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.common.WorkflowRunStatusEnum;
import com.example.aitools.workflow.entity.WorkflowRun;
import com.example.aitools.workflow.mapper.WorkflowRunMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 工作流「悬挂运行」恢复。
 *
 * <p><b>两类场景</b>：
 * <ul>
 *   <li><b>启动收尾</b>：进程重启/崩溃后库里遗留的 RUNNING 永远不会被推进；</li>
 *   <li><b>周期回收</b>：进程没重启但线程僵死时，按 {@code heartbeat_at} 判断「很久没动」再收尾。
 *       只看 {@code create_time} 会误杀多文件长任务。</li>
 * </ul>
 *
 * <p><b>多实例</b>：更新条件带 {@code status = RUNNING}，重复执行幂等。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowRunRecovery implements ApplicationRunner {

    private static final String STARTUP_REASON = "服务重启导致本次运行中断，请重新运行";
    private static final String STALE_REASON = "运行心跳超时，已自动收尾，请重新运行";

    private final WorkflowRunMapper workflowRunMapper;
    private final WorkflowRunNotifier workflowRunNotifier;

    /**
     * 心跳超时阈值（分钟）：默认 30。
     * <p>须大于单次多文件运行的最长耗时；SSE 超时 10 分钟，30 分钟留足余量。
     */
    @Value("${workflow.recovery.heartbeat-timeout-minutes:30}")
    private long heartbeatTimeoutMinutes;

    @Override
    public void run(ApplicationArguments args) {
        recoverOnStartup();
    }

    private void recoverOnStartup() {
        try {
            List<WorkflowRun> runs = workflowRunMapper.selectList(new LambdaQueryWrapper<WorkflowRun>()
                    .eq(WorkflowRun::getStatus, WorkflowRunStatusEnum.RUNNING.getCode()));
            int n = 0;
            for (WorkflowRun run : runs) {
                if (failRun(run, STARTUP_REASON, null)) {
                    n++;
                }
            }
            if (n > 0) {
                log.info("[WorkflowRunRecovery] 启动收尾 {} 条遗留「运行中」记录", n);
            }
        } catch (Exception e) {
            log.warn("[WorkflowRunRecovery] 启动收尾失败（不影响启动）: {}", e.getMessage());
        }
    }

    /** 周期回收：心跳超时的 RUNNING 置失败（兼容 heartbeat 为空的老数据，按创建时间判断） */
    @Scheduled(fixedDelayString = "${workflow.recovery.scan-interval-ms:300000}",
            initialDelayString = "${workflow.recovery.initial-delay-ms:60000}")
    public void recoverStaleRuns() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(Math.max(heartbeatTimeoutMinutes, 1));
        try {
            List<WorkflowRun> runs = workflowRunMapper.selectList(new LambdaQueryWrapper<WorkflowRun>()
                    .eq(WorkflowRun::getStatus, WorkflowRunStatusEnum.RUNNING.getCode())
                    .and(q -> q.lt(WorkflowRun::getHeartbeatAt, cutoff)
                            .or(x -> x.isNull(WorkflowRun::getHeartbeatAt)
                                    .lt(WorkflowRun::getCreateTime, cutoff))));
            int n = 0;
            for (WorkflowRun run : runs) {
                if (failRun(run, STALE_REASON, cutoff)) {
                    n++;
                }
            }
            if (n > 0) {
                log.warn("[WorkflowRunRecovery] 回收 {} 条心跳超时（>{} 分钟）的运行记录", n, heartbeatTimeoutMinutes);
            }
        } catch (Exception e) {
            log.warn("[WorkflowRunRecovery] 周期回收失败: {}", e.getMessage());
        }
    }

    /**
     * 条件更新为失败并通知；只有真正把 RUNNING 改成 FAILED 的那次才发通知。
     * 周期回收把超时条件也带上，避免与刚刷新心跳的运行线程抢写。
     */
    private boolean failRun(WorkflowRun run, String reason, LocalDateTime cutoff) {
        LambdaUpdateWrapper<WorkflowRun> w = new LambdaUpdateWrapper<>();
        w.eq(WorkflowRun::getRunId, run.getRunId())
                .eq(WorkflowRun::getStatus, WorkflowRunStatusEnum.RUNNING.getCode());
        if (cutoff != null) {
            w.and(q -> q.lt(WorkflowRun::getHeartbeatAt, cutoff)
                    .or(x -> x.isNull(WorkflowRun::getHeartbeatAt)
                            .lt(WorkflowRun::getCreateTime, cutoff)));
        }
        w.set(WorkflowRun::getStatus, WorkflowRunStatusEnum.FAILED.getCode())
                .set(WorkflowRun::getErrorMsg, reason)
                .set(WorkflowRun::getFinishedAt, LocalDateTime.now());
        int updated = workflowRunMapper.update(null, w);
        if (updated <= 0) {
            return false;
        }
        int successCount = run.getSuccessCount() == null ? 0 : run.getSuccessCount();
        int failCount = run.getFailCount() == null ? 0 : run.getFailCount();
        workflowRunNotifier.notifyFinished(run, WorkflowRunStatusEnum.FAILED.getCode(),
                successCount, failCount, run.getDuration(), reason);
        return true;
    }
}
