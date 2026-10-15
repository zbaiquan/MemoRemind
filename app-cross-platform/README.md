# MemoRemind 移动端（Flutter / Android）

MemoRemind 的跨平台移动端，当前已实现 **Android** 版本，功能对齐 Web 版。
与后端共用同一套 REST API（`backend-python`）。

## 技术栈

- Flutter 3.47（Dart 3.13）+ Material 3
- Riverpod（状态管理）、GoRouter（路由）、Dio（网络）
- flutter_secure_storage（Android Keystore 加密存储会话令牌）
- speech_to_text（系统端上语音识别）

## 已实现功能（对齐 Web 版）

| 模块 | 能力 |
| --- | --- |
| 账号 | 登录、注册、邮箱验证拦截、会话令牌安全存储、退出登录 |
| 提醒任务 | AI 自然语言解析 → 逐条确认编辑 → 批量入库；列表（状态筛选 + 分页 + 下拉刷新）；详情（含推送日志）；编辑/取消/删除 |
| 时间线 | AI 解析 → 确认 → 批量入库；列表（分类筛选 + 分页）；详情；编辑/删除 |
| 智能录入 | 文字输入 + 语音输入（系统 ASR）；提醒/时间线双 Tab |
| 我的 | 账号信息、个人 WebHook / LLM 配置（密钥不回显、可测试推送）、主题切换、服务器地址切换、关于页 |

## 安全基线（对标大厂 release 配置）

- 会话令牌仅存于 **Android Keystore**（AES-GCM + RSA 密钥包裹），不落盘明文
- 明文（HTTP）流量：**放行** —— 本应用对接「用户自建后端」，服务器地址在运行期可改
  （含 IPv6 / 局域网 IP），而 Network Security Config 只能编译期固定、无法枚举用户可能填写的地址，
  故 `network_security_config.xml` 放行明文；仍保留系统证书信任锚，
  后端支持 HTTPS 后应将其改回 `cleartextTrafficPermitted=false`
- **禁止云备份 / 设备迁移**（`allowBackup=false` + `data_extraction_rules.xml`）
- Release 开启 **R8 代码压缩 + 混淆 + 资源收缩**，Dart 层额外启用 `--obfuscate`
- 目标 **Android 16 (API 36)**，最低 Android 7.0 (API 24)

## 构建

前置：Flutter SDK、Android SDK（API 36 + build-tools 36）、JDK 17。

```bash
flutter pub get
flutter analyze
flutter build apk --release --obfuscate --split-debug-info=build/debug-info
```

产物：`build/app/outputs/flutter-apk/app-release.apk`

## 签名

Release 使用 `android/app/upload-keystore.p12`（PKCS12），口令见 `android/key.properties`。
**这两个文件不入库**（已加入 `.gitignore`），请妥善保管；缺失时构建会回退到 debug 签名。

```properties
# android/key.properties 示例
storePassword=***
keyPassword=***
keyAlias=upload
storeType=PKCS12
storeFile=upload-keystore.p12
```

## 关于混淆符号

`--split-debug-info` 生成的符号表（`app.android-arm64.symbols` 等）用于还原线上崩溃堆栈，
请与 APK 一同归档，勿随包分发。

## 说明

- 项目内其余目录（`web-admin`、`app-android-native`）暂为占位。
- ASR 使用系统语音识别，需设备具备语音服务；无 Google 服务的国产 ROM 一般自带可用识别。
