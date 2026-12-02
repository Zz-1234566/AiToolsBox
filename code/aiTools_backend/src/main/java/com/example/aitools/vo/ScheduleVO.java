package com.example.aitools.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 日程出参。 */
@Data
public class ScheduleVO {

    private Long id;

    private String title;

    private String description;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private Boolean allDay;

    private Integer remindBeforeMinutes;

    private String repeatType;
}
