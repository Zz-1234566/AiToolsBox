-- ============================================================
-- 迁移：sys_agent_run 增加 heartbeat_at（运行心跳）
-- ============================================================
-- 原因：记录只靠 create_time 判断「悬挂」会误杀跑得久的正常任务。
--       运行中每走一步刷新心跳；周期扫描只回收「心跳很久没动」的 RUNNING 记录。
-- 兼容：ADD COLUMN 不可重复执行（MySQL 8 不支持 IF NOT EXISTS）。
--       若重复执行会报 Duplicate column name，属预期，可忽略。
-- ============================================================

ALTER TABLE `sys_agent_run`
  ADD COLUMN `heartbeat_at` DATETIME DEFAULT NULL COMMENT '最近心跳（运行中每步刷新；用于回收悬挂运行）' AFTER `create_time`;

ALTER TABLE `sys_agent_run`
  ADD KEY `idx_status_heartbeat` (`status`, `heartbeat_at`);
