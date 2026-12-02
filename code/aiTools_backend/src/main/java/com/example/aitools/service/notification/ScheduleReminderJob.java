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

    private final ScheduleReminderMapper reminderMapper;
    private final ScheduleMapper scheduleMapper;
    private final NotificationDispatcher dispatcher;

    @Scheduled(initialDelay = 30_000, fixedDelayString = "${notification.reminder.scan-interval-ms:60000}")
    public void scan() {
        try {
            List<ScheduleReminder> due = reminderMapper.selectList(
                    new LambdaQueryWrapper<ScheduleReminder>()
                            .eq(ScheduleReminder::getSent, 0)
                            .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                            .le(ScheduleReminder::getNotifyTime, LocalDateTime.now())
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
        if (!claim(reminder.getId())) {
            return;
        }
        String time = schedule.getStartTime() == null ? "" : schedule.getStartTime().format(TIME_FMT);
        String content = (schedule.getDescription() == null || schedule.getDescription().isBlank())
                ? "日程时间：" + time
                : schedule.getDescription();
        dispatcher.send(NotificationMessage.builder()
                .userId(reminder.getUserId())
                .type("schedule_reminder")
                .title("日程提醒：" + schedule.getTitle())
                .content(content)
                .linkType("schedule")
                .linkId(String.valueOf(schedule.getId()))
                .expireTime(LocalDateTime.now().plusDays(30))
                .build());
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
