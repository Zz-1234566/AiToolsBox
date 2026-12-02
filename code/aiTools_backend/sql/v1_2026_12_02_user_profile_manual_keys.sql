-- 用户画像：补 manual_keys 列
SET NAMES utf8mb4;
-- 背景：UserProfile 实体含 manualKeys，读写都会带该列；缺失时画像接口与智能体运行会报
--       Unknown column 'manual_keys'。历史建表脚本 v1_2026_11_23_agent_session.sql 未包含该列，
--       新建库须先执行该脚本，再执行本迁移。
ALTER TABLE `sys_user_profile`
    ADD COLUMN `manual_keys` TEXT NULL COMMENT '用户手工维护的偏好键 JSON 数组（AI 抽取跳过这些键）' AFTER `preferences`;
