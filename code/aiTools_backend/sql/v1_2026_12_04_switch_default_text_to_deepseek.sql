-- =====================================================================
-- 切换系统默认文本模型为 DeepSeek，并下线 MiniMax 配置
-- 说明：
--   1) MiniMax 账户余额不足（1008），且其视觉/ASR 配置未被业务使用；
--      这里直接物理删除这三行配置。
--   2) deepseek-chat 需要自行配置有效 Key（明文写入 api_key 后运行加密迁移，
--      或直接写入 api_key_encrypted）；本脚本不包含任何密钥。
-- 可重复执行。
-- =====================================================================
SET NAMES utf8mb4;

DELETE FROM sys_ai_model
WHERE model_code IN ('minimax-text', 'minimax-vision', 'asr-minimax');

UPDATE sys_ai_model SET is_default = 0 WHERE capability = 'text' AND dr = 0;
UPDATE sys_ai_model SET is_default = 1 WHERE model_code = 'deepseek-chat' AND dr = 0;
