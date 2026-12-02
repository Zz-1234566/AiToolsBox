package com.example.aitools.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 站内通知出参。 */
@Data
public class NotificationVO {

    private Long id;

    private String type;

    private String title;

    private String content;

    private String linkType;

    private String linkId;

    private Boolean read;

    private LocalDateTime createTime;
}
