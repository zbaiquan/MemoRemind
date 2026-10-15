-- ============================================
-- AI 定时提醒 + 结构化时间线记事系统
-- MySQL 初始化脚本 (MySQL 8.0+)
-- ============================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- --------------------------------------------
-- 用户表
-- --------------------------------------------
DROP TABLE IF EXISTS `users`;
CREATE TABLE `users` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `username` VARCHAR(50) NOT NULL COMMENT '用户名',
    `email` VARCHAR(100) DEFAULT NULL COMMENT '邮箱',
    `password_hash` VARCHAR(255) NOT NULL COMMENT '密码哈希',
    `is_active` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
    `is_verified` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '邮箱是否已验证',
    `is_admin` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否管理员',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`),
    UNIQUE KEY `uk_email` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='用户表';

-- --------------------------------------------
-- 系统配置表
-- --------------------------------------------
DROP TABLE IF EXISTS `sys_config`;
CREATE TABLE `sys_config` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '配置ID',
    `config_key` VARCHAR(100) NOT NULL COMMENT '配置键',
    `config_value` TEXT COMMENT '配置值',
    `config_desc` VARCHAR(255) COMMENT '配置描述',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_config_key` (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统配置表';

-- 初始化默认配置
INSERT INTO `sys_config` (`config_key`, `config_value`, `config_desc`) VALUES
('llm_provider', 'doubao', '大模型提供商: doubao/qwen/openai'),
('llm_api_key', '', '大模型API Key'),
('llm_api_url', 'https://ark.cn-beijing.volces.com/api/v3/chat/completions', '大模型API地址'),
('llm_model', 'doubao-pro-32k', '大模型名称'),
('llm_timeout', '30', '大模型请求超时时间(秒)'),
('webhook_url', '', 'WebHook推送地址'),
('webhook_type', 'dingtalk', 'WebHook类型: dingtalk/feishu/custom'),
('webhook_secret', '', 'WebHook签名校验密钥(钉钉/飞书)'),
('webhook_keywords', '', 'WebHook自定义关键词(多个用逗号分隔)'),
('webhook_max_retries', '3', '推送失败最大重试次数'),
('webhook_retry_interval', '60', '推送重试间隔(秒)'),
('allow_public_registration', '1', '是否允许公开注册: 1-允许, 0-仅管理员创建'),
('require_email_verification', '0', '注册后是否必须验证邮箱才能登录: 1-是, 0-否'),
('smtp_host', '', 'SMTP服务器地址'),
('smtp_port', '465', 'SMTP服务器端口'),
('smtp_user', '', 'SMTP用户名'),
('smtp_password', '', 'SMTP密码/授权码'),
('smtp_from', '', '发件人邮箱地址'),
('smtp_use_ssl', '1', 'SMTP是否使用SSL: 1-是, 0-否');

-- --------------------------------------------
-- 提醒任务表
-- --------------------------------------------
DROP TABLE IF EXISTS `reminder_tasks`;
CREATE TABLE `reminder_tasks` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '任务ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '所属用户ID',
    `title` VARCHAR(255) NOT NULL COMMENT '任务标题',
    `main_remind_time` DATETIME NOT NULL COMMENT '主提醒时间',
    `pre_remind_time` DATETIME DEFAULT NULL COMMENT '前置提醒时间',
    `location` VARCHAR(255) DEFAULT NULL COMMENT '地点',
    `materials` VARCHAR(500) DEFAULT NULL COMMENT '所需材料',
    `remark` TEXT COMMENT '备注',
    `status` VARCHAR(20) NOT NULL DEFAULT 'pending' COMMENT '任务状态: pending-待执行, completed-已完成, cancelled-已取消, failed-执行失败',
    `celery_task_id` VARCHAR(100) DEFAULT NULL COMMENT 'Celery主任务ID',
    `pre_celery_task_id` VARCHAR(100) DEFAULT NULL COMMENT 'Celery前置任务ID',
    `original_text` TEXT COMMENT '原始输入文本',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_status` (`status`),
    KEY `idx_main_remind_time` (`main_remind_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='提醒任务表';

-- --------------------------------------------
-- 推送日志表
-- --------------------------------------------
DROP TABLE IF EXISTS `push_logs`;
CREATE TABLE `push_logs` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '日志ID',
    `task_id` BIGINT UNSIGNED NOT NULL COMMENT '关联任务ID',
    `remind_type` VARCHAR(20) NOT NULL COMMENT '提醒类型: main-主提醒, pre-前置提醒',
    `push_time` DATETIME NOT NULL COMMENT '推送时间',
    `push_content` TEXT NOT NULL COMMENT '推送内容',
    `webhook_url` VARCHAR(500) NOT NULL COMMENT '推送WebHook地址',
    `status` VARCHAR(20) NOT NULL COMMENT '推送状态: success-成功, failed-失败',
    `error_message` TEXT COMMENT '错误信息',
    `retry_count` INT NOT NULL DEFAULT 0 COMMENT '重试次数',
    `response_body` TEXT COMMENT '响应内容',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_task_id` (`task_id`),
    KEY `idx_status` (`status`),
    KEY `idx_push_time` (`push_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='推送日志表';

-- --------------------------------------------
-- 时间线记事表
-- --------------------------------------------
DROP TABLE IF EXISTS `timeline_records`;
CREATE TABLE `timeline_records` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '记录ID',
    `user_id` BIGINT UNSIGNED NOT NULL COMMENT '所属用户ID',
    `event_time` DATETIME NOT NULL COMMENT '事件时间',
    `event_description` VARCHAR(500) NOT NULL COMMENT '事件描述',
    `key_metrics` VARCHAR(500) DEFAULT NULL COMMENT '关键指标(JSON格式)',
    `category` VARCHAR(50) DEFAULT 'general' COMMENT '分类: general-通用, health-健康, work-工作, life-生活',
    `original_text` TEXT COMMENT '原始输入文本',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    KEY `idx_user_id` (`user_id`),
    KEY `idx_event_time` (`event_time`),
    KEY `idx_category` (`category`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='时间线记事表';

SET FOREIGN_KEY_CHECKS = 1;
