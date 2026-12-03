-- 站内通知：增加业务幂等键，避免运行结束通知重复写入
-- 执行：幂等，列/索引已存在则跳过；全新安装按 README 先执行 15 号脚本。
SET NAMES utf8mb4;

-- ---------- 1. 新增字段（幂等）----------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_notification' AND COLUMN_NAME = 'dedupe_key');
SET @sql := IF(@col_exists = 0,
    'ALTER TABLE `sys_notification` ADD COLUMN `dedupe_key` VARCHAR(128) DEFAULT NULL COMMENT ''业务幂等键（同一事件只通知一次）'' AFTER `link_id`',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 2. 新增唯一键（幂等）----------
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'sys_notification' AND INDEX_NAME = 'uk_user_dedupe');
SET @sql := IF(@idx_exists = 0,
    'ALTER TABLE `sys_notification` ADD UNIQUE KEY `uk_user_dedupe` (`user_id`, `dedupe_key`)',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 3. 校验 ----------
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_COMMENT
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'sys_notification'
  AND COLUMN_NAME = 'dedupe_key';
