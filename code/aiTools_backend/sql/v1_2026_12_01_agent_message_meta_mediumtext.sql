-- ============================================================
-- 迁移：sys_agent_message.meta 由 TEXT(64KB) 扩为 MEDIUMTEXT(16MB)
-- ============================================================
-- 原因：meta 里存整轮运行的完整 steps（含工具参数与工具结果）。
--       生成类任务（PPT / 长文档）单步 args 就可能 10–30KB，20 步的中文结果
--       很容易超过 TEXT 的 65,535 字节：
--         · MySQL 严格模式（默认）→ insert 报 Data too long，
--           异常发生在成功路径的 appendMessage，会把已完成的一轮改判为失败；
--         · 非严格模式 → JSON 被截断，前端 JSON.parse 失败，步骤静默消失。
-- sys_agent_run.steps 已是 MEDIUMTEXT，本迁移把会话消息侧对齐。
--
-- 幂等：ALTER 可重复执行（列已存在时仅改类型）。
-- ============================================================

ALTER TABLE `sys_agent_message`
  MODIFY COLUMN `meta` MEDIUMTEXT NULL COMMENT '附加信息 JSON（步骤/附件/耗时/runId）';
