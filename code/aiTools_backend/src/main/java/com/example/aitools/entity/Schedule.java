package com.example.aitools.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 个人日程（sys_schedule）。 */
@Data
@TableName("sys_schedule")
public class Schedule implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String title;

    private String description;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    /** 0否 1全天 */
    private Integer allDay;

    /** 提前多少分钟提醒；0=不提醒 */
    private Integer remindBeforeMinutes;

    /** none / daily / weekly / monthly */
    private String repeatType;

    /** 1正常 0取消 */
    private Integer status;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer dr;
}
