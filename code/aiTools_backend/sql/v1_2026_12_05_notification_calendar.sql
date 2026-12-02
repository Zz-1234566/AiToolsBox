-- =====================================================================
-- 站内通知 + 日历日程
-- 1) sys_notification：站内消息（未读/已读/业务跳转）
-- 2) sys_schedule：个人日程（月视图）
-- 3) sys_schedule_reminder：到点提醒（由定时任务消费，幂等）
-- 说明：邮件通道只留扩展位，本期不发送邮件。
-- =====================================================================
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `sys_notification` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT       NOT NULL COMMENT '接收用户',
    `type`        VARCHAR(32)  NOT NULL DEFAULT 'system' COMMENT '类型：system/schedule_reminder/workflow/agent/batch',
    `title`       VARCHAR(200) NOT NULL COMMENT '标题',
    `content`     VARCHAR(1000) DEFAULT NULL COMMENT '正文',
    `link_type`   VARCHAR(32)  DEFAULT NULL COMMENT '跳转类型：schedule/history/workflow/agent',
    `link_id`     VARCHAR(64)  DEFAULT NULL COMMENT '跳转业务 ID',
    `dedupe_key`  VARCHAR(128) DEFAULT NULL COMMENT '业务幂等键（同一事件只通知一次）',
    `is_read`     TINYINT      NOT NULL DEFAULT 0 COMMENT '0未读 1已读',
    `read_time`   DATETIME     DEFAULT NULL COMMENT '阅读时间',
    `expire_time` DATETIME     DEFAULT NULL COMMENT '过期时间（空=不过期）',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `dr`          TINYINT      NOT NULL DEFAULT 0 COMMENT '0正常 1删除',
    PRIMARY KEY (`id`),
    KEY `idx_user_read` (`user_id`, `is_read`, `dr`),
    KEY `idx_user_time` (`user_id`, `create_time`),
    UNIQUE KEY `uk_user_dedupe` (`user_id`, `dedupe_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内通知';

CREATE TABLE IF NOT EXISTS `sys_schedule` (
    `id`                     BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`                BIGINT       NOT NULL COMMENT '所属用户',
    `title`                  VARCHAR(200) NOT NULL COMMENT '标题',
    `description`            VARCHAR(1000) DEFAULT NULL COMMENT '描述',
    `start_time`             DATETIME     NOT NULL COMMENT '开始时间',
    `end_time`               DATETIME     DEFAULT NULL COMMENT '结束时间',
    `all_day`                TINYINT      NOT NULL DEFAULT 0 COMMENT '0否 1全天',
    `remind_before_minutes`  INT          NOT NULL DEFAULT 15 COMMENT '提前多少分钟提醒，0=不提醒',
    `repeat_type`            VARCHAR(16)  NOT NULL DEFAULT 'none' COMMENT 'none/daily/weekly/monthly',
    `status`                 TINYINT      NOT NULL DEFAULT 1 COMMENT '1正常 0取消',
    `create_time`            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`            DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `dr`                     TINYINT      NOT NULL DEFAULT 0 COMMENT '0正常 1删除',
    PRIMARY KEY (`id`),
    KEY `idx_user_start` (`user_id`, `start_time`, `dr`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个人日程';

CREATE TABLE IF NOT EXISTS `sys_schedule_reminder` (
    `id`          BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT   NOT NULL COMMENT '所属用户',
    `schedule_id` BIGINT   NOT NULL COMMENT '日程ID',
    `notify_time` DATETIME NOT NULL COMMENT '提醒时间',
    `sent`        TINYINT  NOT NULL DEFAULT 0 COMMENT '0待发送 1已发送',
    `sent_time`   DATETIME DEFAULT NULL COMMENT '发送时间',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `dr`          TINYINT  NOT NULL DEFAULT 0 COMMENT '0正常 1删除',
    PRIMARY KEY (`id`),
    KEY `idx_due` (`sent`, `notify_time`, `dr`),
    KEY `idx_schedule` (`schedule_id`, `dr`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='日程提醒';
