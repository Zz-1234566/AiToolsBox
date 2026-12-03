-- =====================================================================
-- 日程提醒：同一次 occurrence 只允许一行
-- 背景：保存/每日续期并发重建时可能出现 (schedule_id, notify_time)
--       重复的 sent=0 行，导致重复提醒。应用侧已按 occurrence 去重，
--       本迁移再加数据库唯一键兜底。
--
-- 执行：幂等；先清理历史逻辑删除行与重复行，再加唯一键。
-- =====================================================================
SET NAMES utf8mb4;

-- ---------- 1. 清理历史逻辑删除行（新代码已改为物理删除）----------
DELETE FROM `sys_schedule_reminder` WHERE `dr` <> 0;

-- ---------- 2. 去重：同一 schedule_id + notify_time 只保留一条 ----------
-- 优先保留 sent 更大的（已发送/已终止），同状态保留最小 id。
DELETE r1 FROM `sys_schedule_reminder` r1
INNER JOIN `sys_schedule_reminder` r2
    ON r1.`schedule_id` = r2.`schedule_id`
    AND r1.`notify_time` = r2.`notify_time`
    AND (r1.`sent` < r2.`sent` OR (r1.`sent` = r2.`sent` AND r1.`id` > r2.`id`));

-- ---------- 3. 新增唯一键（幂等）----------
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'sys_schedule_reminder'
      AND INDEX_NAME = 'uk_schedule_notify');
SET @sql := IF(@idx_exists = 0,
    'ALTER TABLE `sys_schedule_reminder` ADD UNIQUE KEY `uk_schedule_notify` (`schedule_id`, `notify_time`)',
    'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ---------- 4. 校验 ----------
SELECT INDEX_NAME, NON_UNIQUE, COLUMN_NAME
FROM information_schema.STATISTICS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME = 'sys_schedule_reminder'
  AND INDEX_NAME = 'uk_schedule_notify'
ORDER BY SEQ_IN_INDEX;
