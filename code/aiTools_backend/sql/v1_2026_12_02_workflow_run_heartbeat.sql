-- ============================================================
-- 迁移：sys_workflow_run 增加 heartbeat_at（运行心跳）
-- ============================================================
-- 原因：运行记录此前没有心跳/回收，进程重启或线程僵死后 status=1 永久残留；
--       只看 create_time 又会误杀跑得久的多文件任务。
-- 兼容：ADD COLUMN 不可重复执行（MySQL 8 不支持 IF NOT EXISTS），重复执行报 Duplicate column 可忽略。
-- ============================================================

ALTER TABLE `sys_workflow_run`
  ADD COLUMN `heartbeat_at` DATETIME DEFAULT NULL COMMENT '最近心跳（运行中按节点刷新；用于回收悬挂运行）' AFTER `create_time`;

ALTER TABLE `sys_workflow_run`
  ADD KEY `idx_status_heartbeat` (`status`, `heartbeat_at`);
