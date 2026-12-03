package com.example.aitools.workflow.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.aitools.common.WorkflowRunStatusEnum;
import com.example.aitools.service.notification.NotificationDispatcher;
import com.example.aitools.service.notification.NotificationMessage;
import com.example.aitools.workflow.entity.Workflow;
import com.example.aitools.workflow.entity.WorkflowRun;
import com.example.aitools.workflow.mapper.WorkflowMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 工作流运行终态通知。
 *
 * <p>正常运行、节点重跑、启动/心跳回收都走这里，保证标题/正文与去重键一致。
 * 同一次运行只发一条，重复收尾由 dedupe_key 幂等。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorkflowRunNotifier {

    private final WorkflowMapper workflowMapper;
    private final NotificationDispatcher notificationDispatcher;

    public void notifyFinished(WorkflowRun run, int status, int successCount, int failCount,
                               Integer duration, String errorMsg) {
        try {
            Workflow wf = workflowMapper.selectOne(new LambdaQueryWrapper<Workflow>()
                    .eq(Workflow::getWorkflowId, run.getWorkflowId())
                    .last("LIMIT 1"));
            String name = wf == null ? "工作流" : wf.getName();
            String title;
            if (status == WorkflowRunStatusEnum.COMPLETED.getCode()) {
                title = "工作流「" + name + "」已完成";
            } else if (status == WorkflowRunStatusEnum.PARTIAL.getCode()) {
                title = "工作流「" + name + "」部分完成";
            } else if (status == WorkflowRunStatusEnum.CANCELLED.getCode()) {
                title = "工作流「" + name + "」已取消";
            } else {
                title = "工作流「" + name + "」运行失败";
            }
            StringBuilder content = new StringBuilder();
            content.append("成功 ").append(successCount).append(" 个，失败 ").append(failCount).append(" 个");
            if (duration != null && duration > 0) {
                content.append("，耗时 ").append(duration / 1000).append(" 秒");
            }
            if (errorMsg != null && !errorMsg.isBlank()) {
                content.append("。").append(errorMsg.length() > 200 ? errorMsg.substring(0, 200) : errorMsg);
            }
            notificationDispatcher.send(NotificationMessage.builder()
                    .userId(run.getUserId())
                    .type("workflow")
                    .title(title)
                    .content(content.toString())
                    .linkType("workflow")
                    .linkId(run.getRunId())
                    .dedupeKey("workflow:" + run.getRunId())
                    .expireTime(LocalDateTime.now().plusDays(30))
                    .build());
        } catch (Exception e) {
            log.warn("[workflow] 运行通知发送失败 runId={}: {}", run.getRunId(), e.getMessage());
        }
    }
}
