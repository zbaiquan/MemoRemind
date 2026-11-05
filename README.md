# MemoRemind

**AI 口语提醒 & 时间线记事系统**

MemoRemind 是一套「自然语言录入 AI 提醒 + 结构化时间线记事系统」。用户可以使用自然口语文本一次性输入多条提醒任务、多条事件记录；后端调用大模型做语义解析，自动提取任务时间、地点、材料、事件指标等结构化信息。

## 当前状态

✅ 核心后端 Demo 已完成：
- 网页原型可录入自然语言文本，一句话支持解析多个提醒、多条事件
- 接入豆包大模型 API，语义解析生效
- 定时提醒任务可推送钉钉、飞书 Webhook
- 多用户基础账号体系（邮箱注册）

✅ 已完成用户独立配置改造：
- 每个用户独立配置 WebHook 推送地址（必填）
- 每个用户可配置自己的 LLM API（选填，留空使用平台默认模型）

## 项目结构

```
MemoRemind/
├── README.md                    # 项目全景文档
├── backend-python/              # FastAPI 后端（核心）
│   ├── README.md
│   ├── app/                     # 业务代码
│   ├── sql/                     # 数据库脚本
│   ├── docker/                  # Docker 部署
│   └── requirements.txt
├── web-admin/                   # Vue 管理后台（骨架）
│   └── README.md
├── web-vue3/                    # Vue3 管理后台（独立前后端分离，已实现）
├── app-cross-platform/          # 跨平台移动端（Flutter，Android 已完成）
│   └── README.md
├── app-android-native/          # 安卓原生（骨架）
│   └── README.md
└── docs/                        # 通用文档
    ├── api.md
    ├── architecture.md
    ├── database.md
    ├── deployment.md
    ├── mobile-android.md
    ├── todo.md
    └── 大模型API申请与配置指南.md
```

## 功能清单

### P0 已实现
- [x] 自然语言文本输入，单次输入解析多条提醒任务 / 多条时间线事件
- [x] 大模型语义解析，提取结构化字段（时间、标题、地点、材料、事件指标）
- [x] 定时任务调度，到期推送消息
- [x] 多用户基础账号体系（邮箱注册）
- [x] 飞书、钉钉 Webhook 消息推送
- [x] 用户独立 WebHook / LLM 配置
- [x] 仓库目录重构，分模块工程骨架
- [x] 全套项目文档

### P1 后续迭代
- [ ] ASR 语音转文字能力：网页端增加麦克风录入

### P2 已完成
- [x] 跨平台移动端 APP 开发（Flutter / Android，功能对齐网页版）
- [x] Web 管理后台 Vue3（`web-vue3/`，独立前后端分离，功能对齐 Jinja2 页面）

### P3 后续迭代
- [ ] 安卓原生 APP 开发；可选实现 APP 接收 Webhook 消息

## 移动端（Android）

Flutter 实现的跨平台移动端，功能对齐网页版，目标 Android 16（API 36）。

- 交付与使用说明：[docs/mobile-android.md](docs/mobile-android.md)
- 安装包：`releases/android/memoremind-1.0.0-release.apk`（Release 签名包）

## 技术栈

- **后端**：Python + FastAPI + SQLAlchemy + MySQL8 + Redis + Celery
- **Web 管理后台**：Vue3（独立前后端分离）
- **跨平台 APP**：Flutter（已采用，Android 版已完成）
- **Android 原生**：Kotlin

## 部署

详见 [docs/deployment.md](docs/deployment.md)

## 风险说明

1. 如果开放外部用户使用平台默认大模型 API，所有调用产生的费用由平台开发者承担
2. 安卓原生离线推送复杂度高：方案 A（飞书/钉钉 Webhook）简单稳定；方案 B（APP 接收 Webhook 消息）开发成本更高

## 迭代策略

先稳固后端核心业务，完善多用户独立配置；前端/APP 只预留骨架，按需分阶段开发，不一次性全部实现；所有前端客户端复用同一套后端 REST 接口，接入层可插拔替换。
