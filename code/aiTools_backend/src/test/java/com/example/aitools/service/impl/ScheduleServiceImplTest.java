package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.dto.ScheduleSaveRequest;
import com.example.aitools.entity.Schedule;
import com.example.aitools.entity.ScheduleReminder;
import com.example.aitools.mapper.ScheduleMapper;
import com.example.aitools.mapper.ScheduleReminderMapper;
import com.example.aitools.vo.ScheduleVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 日程保存时提醒展开的回归：只生成未来提醒，且不生成已过期提醒。
 */
class ScheduleServiceImplTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Schedule.class);
        TableInfoHelper.initTableInfo(assistant, ScheduleReminder.class);
    }

    @Test
    @DisplayName("一次性日程 → 只生成一条提前提醒")
    void createsSingleReminder() {
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        when(scheduleMapper.selectOne(any())).thenReturn(null);
        when(reminderMapper.delete(any())).thenReturn(0);

        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, reminderMapper);
        ScheduleSaveRequest req = new ScheduleSaveRequest();
        req.setTitle("评审会");
        req.setStartTime(LocalDateTime.now().plusDays(2));
        req.setRemindBeforeMinutes(15);
        req.setRepeatType("none");
        service.save(1L, req);

        ArgumentCaptor<ScheduleReminder> captor = ArgumentCaptor.forClass(ScheduleReminder.class);
        verify(reminderMapper).insert(captor.capture());
        List<ScheduleReminder> inserted = captor.getAllValues();
        assertEquals(1, inserted.size());
        assertTrue(inserted.get(0).getNotifyTime().isAfter(LocalDateTime.now()));
    }

    @Test
    @DisplayName("提前提醒时间已过 → 不生成提醒")
    void skipsPastReminder() {
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        when(scheduleMapper.selectOne(any())).thenReturn(null);
        when(reminderMapper.delete(any())).thenReturn(0);

        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, reminderMapper);
        ScheduleSaveRequest req = new ScheduleSaveRequest();
        req.setTitle("过期提醒");
        req.setStartTime(LocalDateTime.now().plusMinutes(5));
        req.setRemindBeforeMinutes(15);
        service.save(1L, req);

        verify(reminderMapper, org.mockito.Mockito.never()).insert(any());
    }

    @Test
    @DisplayName("非重复多日日程跨过查询起点 → 仍在结果中")
    void keepsOngoingMultiDaySchedule() {
        Schedule schedule = schedule(9L, LocalDateTime.of(2026, 1, 1, 9, 0), "none");
        schedule.setEndTime(LocalDateTime.of(2026, 1, 10, 18, 0));
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        when(scheduleMapper.selectList(any())).thenReturn(List.of(schedule));
        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, mock(ScheduleReminderMapper.class));

        List<ScheduleVO> out = service.list(1L,
                LocalDateTime.of(2026, 1, 5, 0, 0),
                LocalDateTime.of(2026, 1, 6, 23, 59));

        assertEquals(1, out.size());
        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 0), out.get(0).getStartTime());
    }

    @Test
    @DisplayName("每日续期只删除未来提醒，保留已到期待发提醒")
    void replenishKeepsDueUnsentReminders() {
        Schedule schedule = schedule(8L, LocalDateTime.now().minusDays(10), "daily");
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        when(scheduleMapper.selectList(any())).thenReturn(List.of(schedule));
        when(reminderMapper.delete(any())).thenReturn(0);
        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, reminderMapper);

        service.replenishRepeatReminders();

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper<ScheduleReminder>> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(reminderMapper).delete(captor.capture());
        String sql = captor.getValue().getSqlSegment().toUpperCase();
        assertTrue(sql.contains("NOTIFY_TIME"), sql);
    }

    @Test
    @DisplayName("很久以前开始的每天重复 → 从当前时间续期，而不是只展开最初 90 天")
    void oldDailyScheduleGeneratesFutureReminders() {
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        ScheduleReminderMapper reminderMapper = mock(ScheduleReminderMapper.class);
        when(scheduleMapper.selectOne(any())).thenReturn(null);
        when(reminderMapper.delete(any())).thenReturn(0);

        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, reminderMapper);
        ScheduleSaveRequest req = new ScheduleSaveRequest();
        req.setTitle("每日站会");
        req.setStartTime(LocalDateTime.now().minusDays(100));
        req.setRemindBeforeMinutes(15);
        req.setRepeatType("daily");
        service.save(1L, req);

        ArgumentCaptor<ScheduleReminder> captor = ArgumentCaptor.forClass(ScheduleReminder.class);
        verify(reminderMapper, org.mockito.Mockito.atLeast(80)).insert(captor.capture());
        List<ScheduleReminder> inserted = captor.getAllValues();
        assertTrue(inserted.size() >= 89 && inserted.size() <= 91, "应覆盖未来约 90 天：" + inserted.size());
        assertTrue(inserted.get(0).getNotifyTime().isAfter(LocalDateTime.now()));
        assertTrue(inserted.get(inserted.size() - 1).getNotifyTime()
                .isAfter(LocalDateTime.now().plusDays(85)));
    }

    @Test
    @DisplayName("每天重复 → 查询区间内展开为多条 occurrence")
    void expandsDailyOccurrences() {
        Schedule schedule = schedule(1L, LocalDateTime.of(2026, 1, 1, 9, 0), "daily");
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        when(scheduleMapper.selectList(any())).thenReturn(List.of(schedule));
        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, mock(ScheduleReminderMapper.class));

        List<ScheduleVO> out = service.list(1L,
                LocalDateTime.of(2026, 1, 3, 0, 0),
                LocalDateTime.of(2026, 1, 5, 23, 59));

        assertEquals(3, out.size());
        assertEquals(LocalDateTime.of(2026, 1, 3, 9, 0), out.get(0).getStartTime());
        assertEquals(LocalDateTime.of(2026, 1, 4, 9, 0), out.get(1).getStartTime());
        assertEquals(LocalDateTime.of(2026, 1, 5, 9, 0), out.get(2).getStartTime());
        assertEquals(3, out.stream().map(ScheduleVO::getOccurrenceKey).distinct().count());
        assertEquals(LocalDateTime.of(2026, 1, 1, 9, 0), out.get(0).getSeriesStartTime());
        assertEquals(LocalDateTime.of(2026, 1, 3, 10, 0), out.get(0).getEndTime());
    }

    @Test
    @DisplayName("每月重复从原始日期加月份 → 31 号不会漂移成 28 号")
    void monthlyOccurrenceDoesNotDrift() {
        Schedule schedule = schedule(2L, LocalDateTime.of(2026, 1, 31, 9, 0), "monthly");
        ScheduleMapper scheduleMapper = mock(ScheduleMapper.class);
        when(scheduleMapper.selectList(any())).thenReturn(List.of(schedule));
        ScheduleServiceImpl service = new ScheduleServiceImpl(scheduleMapper, mock(ScheduleReminderMapper.class));

        List<ScheduleVO> out = service.list(2L,
                LocalDateTime.of(2026, 2, 1, 0, 0),
                LocalDateTime.of(2026, 4, 1, 0, 0));

        assertEquals(2, out.size());
        assertEquals(LocalDateTime.of(2026, 2, 28, 9, 0), out.get(0).getStartTime());
        assertEquals(LocalDateTime.of(2026, 3, 31, 9, 0), out.get(1).getStartTime());
    }

    private Schedule schedule(Long id, LocalDateTime start, String repeat) {
        Schedule s = new Schedule();
        s.setId(id);
        s.setUserId(1L);
        s.setTitle("重复日程");
        s.setStartTime(start);
        s.setEndTime(start.plusHours(1));
        s.setAllDay(0);
        s.setRemindBeforeMinutes(15);
        s.setRepeatType(repeat);
        s.setStatus(1);
        s.setDr(0);
        return s;
    }
}
