package com.example.aitools.controller;

import com.example.aitools.common.Result;
import com.example.aitools.dto.ScheduleSaveRequest;
import com.example.aitools.service.ScheduleService;
import com.example.aitools.utils.AuthUtil;
import com.example.aitools.vo.ScheduleVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

/** 个人日程 / 日历。 */
@RestController
@RequestMapping("/api/schedule")
@RequiredArgsConstructor
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final AuthUtil authUtil;

    @GetMapping("/list")
    public Result<List<ScheduleVO>> list(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(scheduleService.list(userId, from, to));
    }

    @GetMapping("/upcoming")
    public Result<List<ScheduleVO>> upcoming(@RequestParam(required = false) Integer limit,
                                             HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(scheduleService.upcoming(userId, limit == null ? 5 : limit));
    }

    @PostMapping("/save")
    public Result<ScheduleVO> save(@Valid @RequestBody ScheduleSaveRequest body,
                                   HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        return Result.success(scheduleService.save(userId, body));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Long userId = authUtil.getUserIdFromRequest(request);
        scheduleService.delete(id, userId);
        return Result.success(null);
    }
}
