package com.example.aitools.service.notification;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.common.Constants;
import com.example.aitools.entity.Schedule;
import com.example.aitools.entity.ScheduleReminder;
import com.example.aitools.mapper.ScheduleMapper;
import com.example.aitools.mapper.ScheduleReminderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 日程到点提醒扫描。
 * <p>每分钟取一批到期提醒，先用条件更新 {@code sent 0→1} 抢占，
 * 抢占成功才发通知，保证多实例 / 重启不会重复发送。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduleReminderJob {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final int BATCH_SIZE = 200;
    /** 失败后的重试间隔，避免永久失败时每分钟重试。 */
    private static final int RETRY_BACKOFF_MINUTES = 5;

    private final ScheduleReminderMapper reminderMapper;
    private final ScheduleMapper scheduleMapper;
    private final NotificationDispatcher dispatcher;

    /** 超过该时长仍未发送成功的提醒置为终态，避免永久失败无限重试。 */
    @Value("${notification.reminder.retry-window-hours:6}")
    private long retryWindowHours = 6;

    @Scheduled(initialDelay = 30_000, fixedDelayString = "${notification.reminder.scan-interval-ms:60000}")
    public void scan() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<ScheduleReminder> due = reminderMapper.selectList(
                    new LambdaQueryWrapper<ScheduleReminder>()
                            .eq(ScheduleReminder::getSent, 0)
                            .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                            .le(ScheduleReminder::getNotifyTime, now)
                            // sent_time 在失败时记录首次失败时间；用它做 5 分钟退避。
                            .and(q -> q.isNull(ScheduleReminder::getSentTime)
                                    .or()
                                    .lt(ScheduleReminder::getSentTime, now.minusMinutes(RETRY_BACKOFF_MINUTES)))
                            .orderByAsc(ScheduleReminder::getNotifyTime)
                            .last("LIMIT " + BATCH_SIZE));
            for (ScheduleReminder reminder : due) {
                process(reminder);
            }
        } catch (Exception e) {
            log.error("[schedule-reminder] 扫描失败", e);
        }
    }

    private void process(ScheduleReminder reminder) {
        Schedule schedule = scheduleMapper.selectById(reminder.getScheduleId());
        if (schedule == null || schedule.getStatus() == null || schedule.getStatus() != 1
                || (schedule.getDr() != null && schedule.getDr() != Constants.DR_NORMAL)) {
            claim(reminder.getId());
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (reminder.getSentTime() != null
                && reminder.getSentTime().isBefore(now.minusHours(Math.max(retryWindowHours, 1)))) {
            markDead(reminder.getId());
            log.warn("[schedule-reminder] 超过重试窗口，停止投递 reminderId={}", reminder.getId());
            return;
        }
        int before = schedule.getRemindBeforeMinutes() == null ? 0 : schedule.getRemindBeforeMinutes();
        LocalDateTime occurrence = reminder.getNotifyTime().plusMinutes(before);
        String time = occurrence.format(TIME_FMT);
        String content = "日程时间：" + time;
        if (schedule.getDescription() != null && !schedule.getDescription().isBlank()) {
            content += "｜" + schedule.getDescription();
        }
        boolean sent = dispatcher.send(NotificationMessage.builder()
                .userId(reminder.getUserId())
                .type("schedule_reminder")
                .title("日程提醒：" + schedule.getTitle())
                .content(content)
                .linkType("schedule")
                .linkId(schedule.getId() + "@" + occurrence.toLocalDate())
                .dedupeKey("schedule_reminder:" + reminder.getScheduleId() + ":" + reminder.getNotifyTime())
                .expireTime(LocalDateTime.now().plusDays(30))
                .build());
        if (!sent) {
            // 通知没落库时保留 sent=0，并记录首次失败时间，用于限制无限重试。
            recordFailure(reminder.getId(), now);
            log.warn("[schedule-reminder] 提醒发送失败，稍后重试 reminderId={}", reminder.getId());
            return;
        }
        claim(reminder.getId());
    }

    /** 记录首次失败时间；后续重试不覆盖，保证窗口从第一次失败开始算。 */
    private void recordFailure(Long reminderId, LocalDateTime now) {
        LambdaUpdateWrapper<ScheduleReminder> w = new LambdaUpdateWrapper<>();
        w.eq(ScheduleReminder::getId, reminderId)
                .eq(ScheduleReminder::getSent, 0)
                .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                .isNull(ScheduleReminder::getSentTime)
                .set(ScheduleReminder::getSentTime, now);
        reminderMapper.update(null, w);
    }

    /** 重试窗口耗尽：置终态 sent=2，扫描不再选中。 */
    private void markDead(Long reminderId) {
        LambdaUpdateWrapper<ScheduleReminder> w = new LambdaUpdateWrapper<>();
        w.eq(ScheduleReminder::getId, reminderId)
                .eq(ScheduleReminder::getSent, 0)
                .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                .set(ScheduleReminder::getSent, 2)
                .set(ScheduleReminder::getSentTime, LocalDateTime.now());
        reminderMapper.update(null, w);
    }

    /** 条件更新抢占：只有 sent=0 的那一次会成功 */
    private boolean claim(Long reminderId) {
        LambdaUpdateWrapper<ScheduleReminder> w = new LambdaUpdateWrapper<>();
        w.eq(ScheduleReminder::getId, reminderId)
                .eq(ScheduleReminder::getSent, 0)
                .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                .set(ScheduleReminder::getSent, 1)
                .set(ScheduleReminder::getSentTime, LocalDateTime.now());
        return reminderMapper.update(null, w) == 1;
    }
}
