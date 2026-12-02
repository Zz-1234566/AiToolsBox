-- 站内通知：增加业务幂等键，避免运行结束通知重复写入
SET NAMES utf8mb4;

ALTER TABLE `sys_notification`
    ADD COLUMN `dedupe_key` VARCHAR(128) DEFAULT NULL COMMENT '业务幂等键（同一事件只通知一次）' AFTER `link_id`,
    ADD UNIQUE KEY `uk_user_dedupe` (`user_id`, `dedupe_key`);
