package com.example.aitools.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 日程到点提醒（sys_schedule_reminder）。 */
@Data
@TableName("sys_schedule_reminder")
public class ScheduleReminder implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long scheduleId;

    private LocalDateTime notifyTime;

    /** 0待发送 1已发送 2重试超限（不再投递） */
    private Integer sent;

    /** 实际发送时间；若有失败重试，则是首次失败时间 */
    private LocalDateTime sentTime;

    private LocalDateTime createTime;

    private Integer dr;
}
