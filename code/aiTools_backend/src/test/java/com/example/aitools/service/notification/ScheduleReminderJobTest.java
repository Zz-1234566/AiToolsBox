package com.example.aitools.service.notification;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.entity.Schedule;
import com.example.aitools.entity.ScheduleReminder;
import com.example.aitools.mapper.ScheduleMapper;
import com.example.aitools.mapper.ScheduleReminderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ScheduleReminderJobTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Schedule.class);
        TableInfoHelper.initTableInfo(assistant, ScheduleReminder.class);
    }

    @Test
    @DisplayName("重复日程提醒使用本次 occurrence 时间，而不是首次开始时间")
    void usesOccurrenceTimeInContent() {
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        NotificationDispatcher dispatcher = mock(NotificationDispatcher.class);
        ScheduleReminder reminder = reminder(10L, LocalDateTime.of(2026, 1, 3, 8, 45));
        Schedule schedule = schedule(LocalDateTime.of(2026, 1, 1, 9, 0));
        schedule.setDescription("带备注");
        when(reminderMapper.selectList(any())).thenReturn(List.of(reminder));
        when(scheduleMapper.selectById(1L)).thenReturn(schedule);
        when(dispatcher.send(any())).thenReturn(true);
        when(reminderMapper.update(any(), any())).thenReturn(1);

        job(reminderMapper, scheduleMapper, dispatcher).scan();

        ArgumentCaptor<NotificationMessage> captor = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(dispatcher).send(captor.capture());
        NotificationMessage message = captor.getValue();
        assertEquals("日程时间：01-03 09:00｜带备注", message.getContent());
        assertEquals("schedule_reminder:1:2026-01-03T08:45", message.getDedupeKey());
        assertEquals("1@2026-01-03", message.getLinkId());

        InOrder order = inOrder(dispatcher, reminderMapper);
        order.verify(dispatcher).send(any());
        order.verify(reminderMapper).update(isNull(), any());
    }

    @Test
    @DisplayName("同一次 occurrence 的重复提醒行共享 dedupeKey，不会发两条通知")
    void duplicateReminderRowsShareDedupeKey() {
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        NotificationDispatcher dispatcher = mock(NotificationDispatcher.class);
        LocalDateTime notifyTime = LocalDateTime.of(2026, 1, 3, 8, 45);
        when(reminderMapper.selectList(any()))
                .thenReturn(List.of(reminder(10L, notifyTime), reminder(11L, notifyTime)));
        when(scheduleMapper.selectById(1L)).thenReturn(schedule(LocalDateTime.of(2026, 1, 1, 9, 0)));
        when(dispatcher.send(any())).thenReturn(true);
        when(reminderMapper.update(any(), any())).thenReturn(1);

        job(reminderMapper, scheduleMapper, dispatcher).scan();

        ArgumentCaptor<NotificationMessage> captor = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(dispatcher, org.mockito.Mockito.times(2)).send(captor.capture());
        assertEquals(captor.getAllValues().get(0).getDedupeKey(), captor.getAllValues().get(1).getDedupeKey());
    }

    @Test
    @DisplayName("通知发送失败 → 记录首次失败时间但不抢占 sent，下一轮可重试")
    void keepsUnsentWhenDispatchFails() {
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        NotificationDispatcher dispatcher = mock(NotificationDispatcher.class);
        when(reminderMapper.selectList(any()))
                .thenReturn(List.of(reminder(11L, LocalDateTime.of(2026, 1, 3, 8, 45))));
        when(scheduleMapper.selectById(1L)).thenReturn(schedule(LocalDateTime.of(2026, 1, 1, 9, 0)));
        when(dispatcher.send(any())).thenReturn(false);
        when(reminderMapper.update(any(), any())).thenReturn(1);

        job(reminderMapper, scheduleMapper, dispatcher).scan();

        // 只记录一次失败时间；如果又调了 claim，会变成两次 update。
        verify(reminderMapper, org.mockito.Mockito.times(1)).update(isNull(), any());
    }

    @Test
    @DisplayName("超过重试窗口 → 置 sent=2 终态，不再发送")
    void stopsRetryAfterWindow() {
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        NotificationDispatcher dispatcher = mock(NotificationDispatcher.class);
        ScheduleReminder stale = reminder(12L, LocalDateTime.now().minusHours(8));
        stale.setSentTime(LocalDateTime.now().minusHours(7));
        when(reminderMapper.selectList(any())).thenReturn(List.of(stale));
        when(scheduleMapper.selectById(1L)).thenReturn(schedule(LocalDateTime.now().minusDays(1)));

        new ScheduleReminderJob(reminderMapper, scheduleMapper, dispatcher).scan();

        verify(dispatcher, never()).send(any());
        verify(reminderMapper).update(isNull(), any());
    }

    private ScheduleReminderJob job(ScheduleReminderMapper reminderMapper, ScheduleMapper scheduleMapper,
                                    NotificationDispatcher dispatcher) {
        ScheduleReminderJob job = new ScheduleReminderJob(reminderMapper, scheduleMapper, dispatcher);
        ReflectionTestUtils.setField(job, "retryWindowHours", 100000L);
        return job;
    }

    private ScheduleReminder reminder(Long id, LocalDateTime notifyTime) {
        ScheduleReminder r = new ScheduleReminder();
        r.setId(id);
        r.setUserId(2L);
        r.setScheduleId(1L);
        r.setNotifyTime(notifyTime);
        r.setSent(0);
        r.setDr(0);
        return r;
    }

    private Schedule schedule(LocalDateTime start) {
        Schedule s = new Schedule();
        s.setId(1L);
        s.setUserId(2L);
        s.setTitle("周会");
        s.setStartTime(start);
        s.setRemindBeforeMinutes(15);
        s.setStatus(1);
        s.setDr(0);
        return s;
    }
}
