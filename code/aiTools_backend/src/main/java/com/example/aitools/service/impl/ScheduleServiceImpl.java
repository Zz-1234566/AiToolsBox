package com.example.aitools.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.aitools.common.Constants;
import com.example.aitools.common.ResultCode;
import com.example.aitools.dto.ScheduleSaveRequest;
import com.example.aitools.entity.Schedule;
import com.example.aitools.entity.ScheduleReminder;
import com.example.aitools.exception.BusinessException;
import com.example.aitools.mapper.ScheduleMapper;
import com.example.aitools.mapper.ScheduleReminderMapper;
import com.example.aitools.service.ScheduleService;
import com.example.aitools.vo.ScheduleVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleServiceImpl implements ScheduleService {

    /** 重复日程最多预先展开的天数 / 条数，避免无限生成 */
    private static final int REPEAT_HORIZON_DAYS = 90;
    private static final int MAX_REMINDERS = 60;

    private final ScheduleMapper scheduleMapper;
    private final ScheduleReminderMapper scheduleReminderMapper;

    @Override
    public List<ScheduleVO> list(Long userId, LocalDateTime from, LocalDateTime to) {
        LocalDateTime start = from == null ? LocalDateTime.now().minusMonths(1) : from;
        LocalDateTime end = to == null ? LocalDateTime.now().plusMonths(1) : to;
        LambdaQueryWrapper<Schedule> w = new LambdaQueryWrapper<>();
        w.eq(Schedule::getUserId, userId)
                .eq(Schedule::getDr, Constants.DR_NORMAL)
                .eq(Schedule::getStatus, 1)
                .le(Schedule::getStartTime, end)
                .and(q -> q.ge(Schedule::getEndTime, start)
                        .or(x -> x.isNull(Schedule::getEndTime).ge(Schedule::getStartTime, start)))
                .orderByAsc(Schedule::getStartTime)
                .orderByAsc(Schedule::getId);
        return scheduleMapper.selectList(w).stream().map(this::toVO).toList();
    }

    @Override
    public List<ScheduleVO> upcoming(Long userId, int limit) {
        int n = Math.min(Math.max(limit, 1), 20);
        LambdaQueryWrapper<Schedule> w = new LambdaQueryWrapper<>();
        w.eq(Schedule::getUserId, userId)
                .eq(Schedule::getDr, Constants.DR_NORMAL)
                .eq(Schedule::getStatus, 1)
                .ge(Schedule::getStartTime, LocalDateTime.now().minusMinutes(1))
                .orderByAsc(Schedule::getStartTime)
                .last("LIMIT " + n);
        return scheduleMapper.selectList(w).stream().map(this::toVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ScheduleVO save(Long userId, ScheduleSaveRequest req) {
        if (req.getEndTime() != null && req.getEndTime().isBefore(req.getStartTime())) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), "结束时间不能早于开始时间");
        }
        boolean insert = req.getId() == null || req.getId() <= 0;
        Schedule s;
        if (insert) {
            s = new Schedule();
            s.setUserId(userId);
            s.setDr(Constants.DR_NORMAL);
            s.setCreateTime(LocalDateTime.now());
        } else {
            s = scheduleMapper.selectOne(new LambdaQueryWrapper<Schedule>()
                    .eq(Schedule::getId, req.getId())
                    .eq(Schedule::getUserId, userId)
                    .eq(Schedule::getDr, Constants.DR_NORMAL)
                    .last("LIMIT 1"));
            if (s == null) {
                throw new BusinessException(ResultCode.NOT_FOUND.getCode(), "日程不存在或无权操作");
            }
        }
        s.setTitle(req.getTitle().trim());
        s.setDescription(req.getDescription());
        s.setStartTime(req.getStartTime());
        s.setEndTime(req.getEndTime());
        s.setAllDay(req.getAllDay() == null ? 0 : req.getAllDay());
        s.setRemindBeforeMinutes(req.getRemindBeforeMinutes() == null ? 15 : req.getRemindBeforeMinutes());
        s.setRepeatType(req.getRepeatType() == null ? "none" : req.getRepeatType());
        s.setStatus(1);
        s.setUpdateTime(LocalDateTime.now());
        if (insert) {
            scheduleMapper.insert(s);
        } else {
            // 显式 set：updateById 默认忽略 null，用户清空备注/结束时间时旧值会残留
            LambdaUpdateWrapper<Schedule> uw = new LambdaUpdateWrapper<>();
            uw.eq(Schedule::getId, s.getId())
                    .eq(Schedule::getUserId, userId)
                    .set(Schedule::getTitle, s.getTitle())
                    .set(Schedule::getDescription, s.getDescription())
                    .set(Schedule::getStartTime, s.getStartTime())
                    .set(Schedule::getEndTime, s.getEndTime())
                    .set(Schedule::getAllDay, s.getAllDay())
                    .set(Schedule::getRemindBeforeMinutes, s.getRemindBeforeMinutes())
                    .set(Schedule::getRepeatType, s.getRepeatType())
                    .set(Schedule::getStatus, s.getStatus());
            scheduleMapper.update(null, uw);
        }
        rebuildReminders(s);
        return toVO(s);
    }

    /** 重算提醒：只删除未发送的旧提醒，已发送的保留作审计 */
    private void rebuildReminders(Schedule schedule) {
        LambdaQueryWrapper<ScheduleReminder> del = new LambdaQueryWrapper<>();
        del.eq(ScheduleReminder::getScheduleId, schedule.getId())
                .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                .eq(ScheduleReminder::getSent, 0);
        scheduleReminderMapper.delete(del);

        int before = schedule.getRemindBeforeMinutes() == null ? 0 : schedule.getRemindBeforeMinutes();
        if (before <= 0) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime horizon = schedule.getStartTime().plusDays(REPEAT_HORIZON_DAYS);
        LocalDateTime occurrence = schedule.getStartTime();
        int count = 0;
        while (!occurrence.isAfter(horizon) && count < MAX_REMINDERS) {
            LocalDateTime notifyAt = occurrence.minusMinutes(before);
            if (notifyAt.isAfter(now)) {
                ScheduleReminder r = new ScheduleReminder();
                r.setUserId(schedule.getUserId());
                r.setScheduleId(schedule.getId());
                r.setNotifyTime(notifyAt);
                r.setSent(0);
                r.setDr(Constants.DR_NORMAL);
                scheduleReminderMapper.insert(r);
                count++;
            }
            String repeat = schedule.getRepeatType() == null ? "none" : schedule.getRepeatType();
            if ("daily".equals(repeat)) {
                occurrence = occurrence.plusDays(1);
            } else if ("weekly".equals(repeat)) {
                occurrence = occurrence.plusWeeks(1);
            } else if ("monthly".equals(repeat)) {
                occurrence = occurrence.plusMonths(1);
            } else {
                break;
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Long userId) {
        Schedule exist = scheduleMapper.selectOne(new LambdaQueryWrapper<Schedule>()
                .eq(Schedule::getId, id)
                .eq(Schedule::getUserId, userId)
                .eq(Schedule::getDr, Constants.DR_NORMAL)
                .last("LIMIT 1"));
        if (exist == null) {
            throw new BusinessException(ResultCode.NOT_FOUND.getCode(), "日程不存在或无权操作");
        }
        scheduleMapper.deleteById(id);
        LambdaQueryWrapper<ScheduleReminder> w = new LambdaQueryWrapper<>();
        w.eq(ScheduleReminder::getScheduleId, id)
                .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                .eq(ScheduleReminder::getSent, 0);
        scheduleReminderMapper.delete(w);
    }

    private ScheduleVO toVO(Schedule s) {
        ScheduleVO vo = new ScheduleVO();
        vo.setId(s.getId());
        vo.setTitle(s.getTitle());
        vo.setDescription(s.getDescription());
        vo.setStartTime(s.getStartTime());
        vo.setEndTime(s.getEndTime());
        vo.setAllDay(s.getAllDay() != null && s.getAllDay() == 1);
        vo.setRemindBeforeMinutes(s.getRemindBeforeMinutes());
        vo.setRepeatType(s.getRepeatType());
        return vo;
    }
}
