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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleServiceImpl implements ScheduleService {

    /** 重复日程提醒的滚动窗口天数；单次重建上限需覆盖 90 天每日提醒（91 条）并留余量。 */
    private static final int REPEAT_HORIZON_DAYS = 90;
    private static final int MAX_REMINDERS = 120;
    /** 单个重复系列在一次查询区间内最多展开的条数，防止异常区间拖垮接口 */
    private static final int MAX_OCCURRENCES_PER_SERIES = 366;
    /** 一次列表最多返回的 occurrence 总数 */
    private static final int MAX_LIST_OCCURRENCES = 1000;

    private final ScheduleMapper scheduleMapper;
    private final ScheduleReminderMapper scheduleReminderMapper;

    @Override
    public List<ScheduleVO> list(Long userId, LocalDateTime from, LocalDateTime to) {
        LocalDateTime start = from == null ? LocalDateTime.now().minusMonths(1) : from;
        LocalDateTime end = to == null ? LocalDateTime.now().plusMonths(1) : to;
        LambdaQueryWrapper<Schedule> w = new LambdaQueryWrapper<>();
        // 重复系列可能开始于很久以前，不能只查与区间重叠的原始行；展开后再裁剪。
        w.eq(Schedule::getUserId, userId)
                .eq(Schedule::getDr, Constants.DR_NORMAL)
                .eq(Schedule::getStatus, 1)
                .le(Schedule::getStartTime, end)
                .orderByAsc(Schedule::getStartTime)
                .orderByAsc(Schedule::getId);
        List<Schedule> series = scheduleMapper.selectList(w);
        List<ScheduleVO> out = new ArrayList<>();
        for (Schedule s : series) {
            appendOccurrences(s, start, end, out);
            if (out.size() >= MAX_LIST_OCCURRENCES) {
                break;
            }
        }
        out.sort(Comparator.comparing(ScheduleVO::getStartTime)
                .thenComparing(ScheduleVO::getId));
        return out.size() > MAX_LIST_OCCURRENCES
                ? new ArrayList<>(out.subList(0, MAX_LIST_OCCURRENCES))
                : out;
    }

    @Override
    public List<ScheduleVO> upcoming(Long userId, int limit) {
        int n = Math.min(Math.max(limit, 1), 20);
        LocalDateTime now = LocalDateTime.now();
        return list(userId, now, now.plusDays(REPEAT_HORIZON_DAYS))
                .stream()
                .limit(n)
                .toList();
    }

    /** 把单个系列在 [from, to] 内的 occurrence 展开为出参。 */
    private void appendOccurrences(Schedule s, LocalDateTime from, LocalDateTime to, List<ScheduleVO> out) {
        if (s.getStartTime() == null) {
            return;
        }
        String repeat = s.getRepeatType() == null ? "none" : s.getRepeatType();
        if (!isRepeating(repeat)) {
            // 非重复日程按“与区间重叠”返回：跨月出差等 start < from <= end 的记录不能丢。
            boolean overlaps = s.getEndTime() == null
                    ? !s.getStartTime().isBefore(from)
                    : !s.getEndTime().isBefore(from);
            if (overlaps && !s.getStartTime().isAfter(to)) {
                out.add(buildOccurrence(s, s.getStartTime()));
            }
            return;
        }
        int index = estimateOccurrenceIndex(s, repeat, from);
        int guard = 0;
        while (guard++ < MAX_OCCURRENCES_PER_SERIES && out.size() < MAX_LIST_OCCURRENCES) {
            LocalDateTime occurrence = occurrenceAt(s, repeat, index);
            if (occurrence == null || occurrence.isAfter(to)) {
                break;
            }
            if (!occurrence.isBefore(from)) {
                out.add(buildOccurrence(s, occurrence));
            }
            index++;
        }
    }

    private boolean isRepeating(String repeat) {
        return "daily".equals(repeat) || "weekly".equals(repeat) || "monthly".equals(repeat);
    }

    /** 直接跳到区间起点附近，避免从很多年前的第一次开始循环。 */
    private int estimateOccurrenceIndex(Schedule s, String repeat, LocalDateTime from) {
        LocalDateTime base = s.getStartTime();
        if (!base.isBefore(from)) {
            return 0;
        }
        long n = switch (repeat) {
            case "daily" -> ChronoUnit.DAYS.between(base, from);
            case "weekly" -> ChronoUnit.WEEKS.between(base, from);
            default -> ChronoUnit.MONTHS.between(YearMonth.from(base), YearMonth.from(from));
        };
        return (int) Math.min(Math.max(n, 0), Integer.MAX_VALUE);
    }

    /**
     * 按系列原始开始时间计算第 index 次 occurrence。
     * 每月重复始终从原始日期加月份，避免 1/31 -> 2/28 -> 3/28 的日期漂移。
     */
    private LocalDateTime occurrenceAt(Schedule s, String repeat, int index) {
        LocalDateTime base = s.getStartTime();
        return switch (repeat) {
            case "daily" -> base.plusDays(index);
            case "weekly" -> base.plusWeeks(index);
            case "monthly" -> base.plusMonths(index);
            default -> null;
        };
    }

    private ScheduleVO buildOccurrence(Schedule s, LocalDateTime occurrence) {
        ScheduleVO vo = toVO(s);
        vo.setStartTime(occurrence);
        if (s.getEndTime() != null) {
            Duration duration = Duration.between(s.getStartTime(), s.getEndTime());
            vo.setEndTime(duration.isNegative() ? null : occurrence.plus(duration));
        } else {
            vo.setEndTime(null);
        }
        vo.setSeriesStartTime(s.getStartTime());
        vo.setOccurrenceKey(s.getId() + "_" + occurrence);
        return vo;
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

    /**
     * 重算提醒：只删除未发送的旧提醒，已发送的保留作审计。
     *
     * <p>重复日程只预生成未来 {@link #REPEAT_HORIZON_DAYS} 天，并由
     * {@link #replenishRepeatReminders()} 每天滚动续期；一次性日程不受该窗口限制。
     */
    private void rebuildReminders(Schedule schedule) {
        rebuildReminders(schedule, false);
    }

    /**
     * @param keepDue 续期任务传 true：只删除未来待发提醒，保留已到期的 sent=0 行供 scan 重试；
     *                用户保存日程传 false：本日程的旧提醒全部重建，避免旧日期继续触发。
     */
    private void rebuildReminders(Schedule schedule, boolean keepDue) {
        LocalDateTime now = LocalDateTime.now();
        int before = schedule.getRemindBeforeMinutes() == null ? 0 : schedule.getRemindBeforeMinutes();
        LambdaQueryWrapper<ScheduleReminder> del = new LambdaQueryWrapper<>();
        del.eq(ScheduleReminder::getScheduleId, schedule.getId())
                .eq(ScheduleReminder::getDr, Constants.DR_NORMAL)
                .eq(ScheduleReminder::getSent, 0);
        // 关闭提醒（before<=0）或时间不合法时，所有未发送提醒都应清掉。
        if (keepDue && before > 0 && schedule.getStartTime() != null) {
            del.gt(ScheduleReminder::getNotifyTime, now);
        }
        scheduleReminderMapper.delete(del);

        if (before <= 0 || schedule.getStartTime() == null) {
            return;
        }
        String repeat = schedule.getRepeatType() == null ? "none" : schedule.getRepeatType();

        // 一次性日程可能安排在 90 天以后，不能因为窗口而永远不提醒。
        if (!isRepeating(repeat)) {
            insertReminderIfFuture(schedule, schedule.getStartTime(), before, now);
            return;
        }

        LocalDateTime horizon = now.plusDays(REPEAT_HORIZON_DAYS);
        int index = estimateOccurrenceIndex(schedule, repeat, now);
        int count = 0;
        for (int guard = 0; guard < MAX_REMINDERS; guard++) {
            LocalDateTime occurrence = occurrenceAt(schedule, repeat, index);
            if (occurrence == null || occurrence.isAfter(horizon)) {
                break;
            }
            if (insertReminderIfFuture(schedule, occurrence, before, now)) {
                count++;
            }
            index++;
        }
        if (count == MAX_REMINDERS) {
            log.warn("[schedule] 重复日程提醒达到上限 scheduleId={}, max={}", schedule.getId(), MAX_REMINDERS);
        }
    }

    private boolean insertReminderIfFuture(Schedule schedule, LocalDateTime occurrence,
                                           int before, LocalDateTime now) {
        LocalDateTime notifyAt = occurrence.minusMinutes(before);
        if (!notifyAt.isAfter(now)) {
            return false;
        }
        ScheduleReminder r = new ScheduleReminder();
        r.setUserId(schedule.getUserId());
        r.setScheduleId(schedule.getId());
        r.setNotifyTime(notifyAt);
        r.setSent(0);
        r.setDr(Constants.DR_NORMAL);
        try {
            scheduleReminderMapper.insert(r);
            return true;
        } catch (DuplicateKeyException e) {
            // 保存与每日续期并发时，唯一键兜底：已存在同 occurrence 的提醒。
            log.debug("[schedule] 提醒已存在 scheduleId={}, notifyAt={}", schedule.getId(), notifyAt);
            return false;
        }
    }

    /**
     * 滚动补足重复日程提醒。只处理重复日程，避免给一次性日程重复插入；
     * 已发送的提醒保留，未发送的按新的 90 天窗口重建。
     */
    @Scheduled(fixedDelayString = "${notification.reminder.replenish-interval-ms:86400000}",
            initialDelayString = "${notification.reminder.replenish-initial-delay-ms:120000}")
    public void replenishRepeatReminders() {
        try {
            List<Schedule> repeats = scheduleMapper.selectList(new LambdaQueryWrapper<Schedule>()
                    .eq(Schedule::getDr, Constants.DR_NORMAL)
                    .eq(Schedule::getStatus, 1)
                    .in(Schedule::getRepeatType, List.of("daily", "weekly", "monthly")));
            for (Schedule schedule : repeats) {
                // 续期只重建未来提醒，保留已到期但尚未发送的 sent=0 行，交给 scan 重试。
                rebuildReminders(schedule, true);
            }
        } catch (Exception e) {
            log.warn("[schedule] 重复日程提醒续期失败: {}", e.getMessage());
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
