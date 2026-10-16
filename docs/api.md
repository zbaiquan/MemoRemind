# API 文档

MemoRemind 后端 REST API 接口清单。

## 认证方式

- 登录后通过 Cookie `session_token` 维持会话
- 所有需要登录的接口都会校验 Cookie

---

## 认证接口

> 说明：登录/注册/登出为**同一路由**复用页面与接口 —— 浏览器请求返回 303 跳转，
> 携带 `Accept: application/json`（移动端/API 调用）时返回 JSON。
> 因此这四个接口**没有** `/api/auth` 前缀。

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/login` | 登录（JSON 模式返回 `{"success":true,"token":"..."}`） |
| POST | `/register` | 注册（返回 `token`，或 `need_verify=true` 表示待邮箱验证） |
| GET  | `/verify-email?token=xxx` | 邮箱验证回调 |
| POST | `/logout` | 登出 |
| GET  | `/api/auth/me` | 当前登录用户信息（需登录） |
| GET  | `/api/auth/config` | 认证相关配置（无需登录） |

`/api/auth/me` 返回 `data`：`id`、`username`、`email`、`is_admin`、`is_verified`、`is_active`。

`/api/auth/config` 返回 `data`：`allow_public_registration`、`require_email_verification`。
移动端登录页据此判断是否开放注册、是否需要邮箱验证。

---

## App 版本更新策略接口（无需登录）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET  | `/api/app/version` | 获取 App 更新策略（免登录只读） |

返回 `data`：`latest_version`、`min_support_version`、`title`、`content`、
`download_url`、`force_enabled`。数据存 `sys_config` 键值表（见 [database.md](database.md)），
全部留空即不做任何强制。客户端冷启动调用；接口不可用时客户端静默降级，不影响 App 任何业务。

---

## 提醒任务接口

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/reminders/parse` | AI 解析自然语言为提醒任务 |
| POST | `/api/reminders` | 创建单条提醒任务 |
| POST | `/api/reminders/batch` | 批量创建提醒任务 |
| GET  | `/api/reminders` | 提醒任务列表 |
| GET  | `/api/reminders/{id}` | 提醒任务详情 |
| PUT  | `/api/reminders/{id}` | 更新提醒任务 |
| POST | `/api/reminders/{id}/cancel` | 取消提醒任务 |
| DELETE | `/api/reminders/{id}` | 删除提醒任务 |
| GET  | `/api/reminders/{id}/logs` | 任务推送日志 |

### AI 解析提醒

```http
POST /api/reminders/parse
Content-Type: application/x-www-form-urlencoded

text=明天早上8点开会，提前30分钟提醒我
```

### 批量创建

```json
POST /api/reminders/batch
{
  "tasks": [
    {
      "title": "开会",
      "main_remind_time": "2026-10-16 08:00:00",
      "pre_remind_time": "2026-10-16 07:30:00",
      "location": "会议室A"
    }
  ],
  "original_text": "明天早上8点开会..."
}
```

---

## 时间线接口

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/timeline/parse` | AI 解析自然语言为时间线事件 |
| POST | `/api/timeline` | 创建单条时间线记录 |
| POST | `/api/timeline/batch` | 批量创建时间线记录 |
| GET  | `/api/timeline` | 时间线记录列表 |
| GET  | `/api/timeline/{id}` | 时间线记录详情 |
| PUT  | `/api/timeline/{id}` | 更新时间线记录 |
| DELETE | `/api/timeline/{id}` | 删除时间线记录 |

---

## 用户配置接口

| 方法 | 路径 | 说明 |
|------|------|------|
| GET  | `/api/config/my` | 获取当前用户个人配置 |
| POST | `/api/config` | 保存当前用户个人配置 |
| POST | `/api/config/webhook/test` | 测试当前用户 WebHook |

### 用户配置字段

- `webhook_url`：WebHook 地址（必填，各用户隔离）
- `webhook_type`：`dingtalk` / `feishu` / `custom`
- `webhook_secret`：签名密钥（选填）
- `webhook_keywords`：自定义关键词（选填）
- `llm_api_url`：用户 LLM API 地址（选填）
- `llm_api_key`：用户 LLM API Key（选填）
- `llm_model`：用户 LLM 模型名称（选填）

---

## 平台配置接口（管理员）

| 方法 | 路径 | 说明 |
|------|------|------|
| GET  | `/api/config` | 获取所有平台配置 |
| GET  | `/api/config/llm` | 获取平台默认 LLM 配置 |
| POST | `/api/config/smtp/test` | 测试 SMTP 邮件 |

---

## 管理员接口

| 方法 | 路径 | 说明 |
|------|------|------|
| GET  | `/api/admin/users` | 用户列表 |
| PUT  | `/api/admin/users/{id}/active` | 启用/禁用用户 |
| PUT  | `/api/admin/users/{id}/admin` | 设置/取消管理员 |
| PUT  | `/api/admin/users/{id}/reset-password` | 重置用户密码 |
| DELETE | `/api/admin/users/{id}` | 删除用户 |

---

## 预留接口（未实现）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/asr/transcribe` | 语音转文字（预留） |
| GET  | `/api/app/webhook` | APP 接收 WebHook（预留） |
