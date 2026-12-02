package com.example.aitools.service.notification;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/** 与具体渠道无关的通知消息。 */
@Data
@Builder
public class NotificationMessage {

    private Long userId;

    private String type;

    private String title;

    private String content;

    private String linkType;

    private String linkId;

    /** 业务幂等键，null=不去重 */
    private String dedupeKey;

    /** 过期时间，null=不过期 */
    private LocalDateTime expireTime;
}
