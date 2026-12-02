package com.example.aitools.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 站内通知（sys_notification）。 */
@Data
@TableName("sys_notification")
public class Notification implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** system / schedule_reminder / workflow / agent / batch */
    private String type;

    private String title;

    private String content;

    /** schedule / history / workflow / agent */
    private String linkType;

    private String linkId;

    /** 业务幂等键：同一事件（如同一 runId）只通知一次 */
    private String dedupeKey;

    /** 0未读 1已读 */
    private Integer isRead;

    private LocalDateTime readTime;

    private LocalDateTime expireTime;

    private LocalDateTime createTime;

    @TableLogic
    private Integer dr;
}
