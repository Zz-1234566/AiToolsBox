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

    /** 本次展开的 occurrence 唯一键，同一系列多次出现时用作前端列表 key。 */
    private String occurrenceKey;

    /** 系列原始开始时间；非重复日程与 startTime 相同。编辑时用它避免把重复系列整体平移。 */
    private LocalDateTime seriesStartTime;
}
