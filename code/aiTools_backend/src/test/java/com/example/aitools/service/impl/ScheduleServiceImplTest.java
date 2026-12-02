package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.aitools.dto.ScheduleSaveRequest;
import com.example.aitools.entity.Schedule;
import com.example.aitools.entity.ScheduleReminder;
import com.example.aitools.mapper.ScheduleMapper;
import com.example.aitools.mapper.ScheduleReminderMapper;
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
}
