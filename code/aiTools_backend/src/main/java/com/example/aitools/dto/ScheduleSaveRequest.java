package com.example.aitools.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/** 日程新增/编辑入参。 */
@Data
public class ScheduleSaveRequest {

    /** 为空=新建，否则=编辑 */
    private Long id;

    @NotBlank(message = "日程标题不能为空")
    @Size(max = 200, message = "标题最多 200 字")
    private String title;

    @Size(max = 1000, message = "描述最多 1000 字")
    private String description;

    @NotNull(message = "开始时间不能为空")
    private LocalDateTime startTime;

    private LocalDateTime endTime;

    /** 0否 1全天 */
    private Integer allDay;

    @Min(value = 0, message = "提醒时间不能小于 0")
    @Max(value = 10080, message = "最多提前 7 天提醒")
    private Integer remindBeforeMinutes;

    @Pattern(regexp = "none|daily|weekly|monthly", message = "重复类型不合法")
    private String repeatType;
}
