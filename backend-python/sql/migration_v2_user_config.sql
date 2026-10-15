-- ============================================
-- MemoRemind v2 迁移：用户表增加独立 WebHook/LLM/APP 预留字段
-- ============================================
-- 适用于 MySQL 8.0+
-- 说明：MySQL ALTER 不支持 ADD COLUMN IF NOT EXISTS，
--      重复执行报 1060(列已存在) 可忽略。

ALTER TABLE `users`
    ADD COLUMN `webhook_url`       VARCHAR(500)  DEFAULT NULL        COMMENT '用户WebHook地址（飞书/钉钉/自定义）' AFTER `is_admin`,
    ADD COLUMN `webhook_type`      VARCHAR(20)   DEFAULT 'dingtalk'  COMMENT 'WebHook类型: dingtalk/feishu/custom' AFTER `webhook_url`,
    ADD COLUMN `webhook_secret`    VARCHAR(255)  DEFAULT NULL        COMMENT 'WebHook签名密钥'                         AFTER `webhook_type`,
    ADD COLUMN `webhook_keywords`  VARCHAR(255)  DEFAULT NULL        COMMENT 'WebHook自定义关键词，逗号分隔'             AFTER `webhook_secret`,
    ADD COLUMN `llm_api_url`       VARCHAR(500)  DEFAULT NULL        COMMENT '用户LLM API地址（OpenAI兼容）'            AFTER `webhook_keywords`,
    ADD COLUMN `llm_api_key`       VARCHAR(255)  DEFAULT NULL        COMMENT '用户LLM API Key'                        AFTER `llm_api_url`,
    ADD COLUMN `llm_model`         VARCHAR(100)  DEFAULT NULL        COMMENT '用户LLM模型名称'                         AFTER `llm_api_key`,
    ADD COLUMN `app_webhook_token` VARCHAR(64)   DEFAULT NULL        COMMENT 'APP接收Webhook消息的接入令牌（预留）'    AFTER `llm_model`;
