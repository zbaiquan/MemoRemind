# 数据库设计

MemoRemind 数据库表结构说明。

## 表清单

| 表名 | 说明 |
|------|------|
| `users` | 用户表 |
| `sys_config` | 系统/平台配置表 |
| `reminder_tasks` | 提醒任务表 |
| `push_logs` | 推送日志表 |
| `timeline_records` | 时间线记事表 |

## users 用户表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| username | VARCHAR(50) | 用户名，唯一 |
| email | VARCHAR(100) | 邮箱，唯一 |
| password_hash | VARCHAR(255) | 密码哈希 |
| is_active | TINYINT | 是否启用 |
| is_verified | TINYINT | 邮箱是否已验证 |
| is_admin | TINYINT | 是否管理员 |
| webhook_url | VARCHAR(500) | 用户 WebHook 地址 |
| webhook_type | VARCHAR(20) | WebHook 类型 |
| webhook_secret | VARCHAR(255) | WebHook 签名密钥 |
| webhook_keywords | VARCHAR(255) | WebHook 关键词 |
| llm_api_url | VARCHAR(500) | 用户 LLM API 地址 |
| llm_api_key | VARCHAR(255) | 用户 LLM API Key |
| llm_model | VARCHAR(100) | 用户 LLM 模型 |
| app_webhook_token | VARCHAR(64) | APP WebHook 令牌（预留） |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

## sys_config 系统配置表

| 字段 | 说明 |
|------|------|
| config_key | 配置键（唯一） |
| config_value | 配置值 |
| config_desc | 配置描述 |

常用键：
- `llm_provider` / `llm_api_key` / `llm_api_url` / `llm_model` / `llm_timeout`：平台默认 LLM
- `allow_public_registration` / `require_email_verification`：注册开关
- `smtp_host` / `smtp_port` / `smtp_user` / `smtp_password` / `smtp_from` / `smtp_use_ssl`：SMTP 邮件
- `webhook_max_retries` / `webhook_retry_interval`：推送重试策略
- `app_latest_version` / `app_min_support_version` / `app_update_title` / `app_update_content` /
  `app_update_url` / `app_force_update`：App 更新策略（详见 [app-auto-update.md](app-auto-update.md)）；
  全部留空即「不做任何强制」，只有显式配置最低支持版本并开启 `app_force_update` 才强制更新

## reminder_tasks 提醒任务表

| 字段 | 说明 |
|------|------|
| id | 主键 |
| user_id | 所属用户 |
| title | 任务标题 |
| main_remind_time | 主提醒时间 |
| pre_remind_time | 前置提醒时间 |
| location | 地点 |
| materials | 所需材料 |
| remark | 备注 |
| status | pending / completed / cancelled / failed |
| celery_task_id | Celery 主任务 ID |
| pre_celery_task_id | Celery 前置任务 ID |
| original_text | 原始输入文本 |

## push_logs 推送日志表

| 字段 | 说明 |
|------|------|
| id | 主键 |
| task_id | 关联任务 |
| remind_type | main / pre |
| push_time | 推送时间 |
| push_content | 推送内容 |
| webhook_url | 推送 WebHook 地址 |
| status | success / failed |
| error_message | 错误信息 |
| retry_count | 重试次数 |
| response_body | 响应内容 |

## timeline_records 时间线记事表

| 字段 | 说明 |
|------|------|
| id | 主键 |
| user_id | 所属用户 |
| event_time | 事件时间 |
| event_description | 事件描述 |
| key_metrics | 关键指标（JSON 字符串） |
| category | 分类：general / health / work / life |
| original_text | 原始输入文本 |
