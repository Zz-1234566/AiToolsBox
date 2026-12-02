package com.example.aitools.service;

import com.example.aitools.dto.ScheduleSaveRequest;
import com.example.aitools.vo.ScheduleVO;

import java.time.LocalDateTime;
import java.util.List;

/** 个人日程。 */
public interface ScheduleService {

    List<ScheduleVO> list(Long userId, LocalDateTime from, LocalDateTime to);

    List<ScheduleVO> upcoming(Long userId, int limit);

    ScheduleVO save(Long userId, ScheduleSaveRequest request);

    void delete(Long id, Long userId);
}
