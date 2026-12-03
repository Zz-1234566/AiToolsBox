-- =====================================================================
-- 修复 sys_ai_model / sys_user_ai_model 注释乱码
-- 背景：v1_2026_10_12_ai_model_upgrade.sql 若用非 utf8mb4 的客户端执行，
--       中文列注释会以错误编码写入 metadata（显示为「鏈嶅姟鍟?」这类乱码）。
--       本脚本用正确编码重写注释，可重复执行。
-- 执行：mysql --default-character-set=utf8mb4 -u root -p < 本文件
-- =====================================================================
SET NAMES utf8mb4;

ALTER TABLE `sys_ai_model`
    MODIFY `api_key` varchar(255) DEFAULT NULL COMMENT '明文 Key(兼容旧字段,不再使用)',
    MODIFY `user_id` bigint DEFAULT NULL COMMENT '所属用户(NULL=系统级)',
    MODIFY `provider` varchar(64) DEFAULT NULL COMMENT '服务商(minimax/tencent/openai)',
    MODIFY `api_key_encrypted` varbinary(512) DEFAULT NULL COMMENT 'AES-256-GCM 加密后的 Key',
    MODIFY `api_key_prefix` varchar(16) DEFAULT NULL COMMENT 'Key 前 4 位(展示脱敏)',
    MODIFY `capability` varchar(64) DEFAULT NULL COMMENT '能力标签(text/vision/asr/ocr)',
    MODIFY `sort_no` int DEFAULT 0 COMMENT '排序',
    MODIFY `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间';

ALTER TABLE `sys_user_ai_model`
    MODIFY `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
    MODIFY `user_id` bigint NOT NULL COMMENT '所属用户',
    MODIFY `model_code` varchar(64) NOT NULL COMMENT '引用 sys_ai_model.model_code',
    MODIFY `api_key_encrypted` varbinary(512) NOT NULL COMMENT 'AES-256-GCM 加密后的 Key',
    MODIFY `api_key_prefix` varchar(16) DEFAULT NULL COMMENT '预留',
    MODIFY `nickname` varchar(64) DEFAULT NULL COMMENT '用户别名',
    MODIFY `capability` varchar(64) DEFAULT NULL COMMENT '冗余字段',
    MODIFY `is_default` tinyint DEFAULT '0' COMMENT '是否用户默认',
    MODIFY `status` tinyint DEFAULT '1' COMMENT '1启用 0停用',
    MODIFY `last_used_at` datetime DEFAULT NULL COMMENT '上次使用时间',
    MODIFY `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    MODIFY `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    MODIFY `dr` tinyint DEFAULT '0' COMMENT '逻辑删除',
    COMMENT='用户自配 AI 模型(BYOK)';
