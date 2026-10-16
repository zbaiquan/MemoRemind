# 应用内自动更新（GitHub Release）

## 背景与决策

需求：App 内检测 GitHub Release 是否有新版本 → 提醒更新 → 下载 → 拉起系统安装。

选型结论：采用 **`dio` + `package_info_plus` + `ota_update`** 组合，而不是单一"更新插件"。

原因：业内并没有一个"既读 GitHub Release、又自动下载安装 APK"的成熟单插件。

- `upgrader`（最流行，2.4k 赞）：面向应用商店，需自建 AppCast，且只提示/跳转、不下载安装。
- `app_updater`：原生支持 GitHub Release，但只弹窗/跳转下载页，不负责下载安装。
- `ota_update`（335 赞）：Android 下载 APK（带进度、支持 sha256 校验）并触发系统安装；只缺"查版本"。
- `flutter_xupdate`：国内流行，但需自建更新 JSON 接口，维护状态差。
- `in_app_update`：仅 Google Play 内更新，不适用于自建分发 APK。

因此用已有 `dio` 查 GitHub Release 做"版本检测"，用 `ota_update` 做"下载 + 安装"。

## 工作方式

1. 版本检测：`GET api.github.com/repos/<OWNER>/MemoRemind/releases/latest`
   （实测更正：本仓库 workflow 未设 `prerelease`，因此 `-rc` 等含连字符的 tag **同样会被标为
   Latest**——`v1.0.6-rc1` 已是 Latest，客户端能正常检测到它，并不存在"-rc 自动排除"的行为。
   若希望 RC 不推荐给普通安装，需在 `build-android-release.yml` 的 release 步骤显式加
   `prerelease: true`）。
2. 版本比较：安装包真实 `versionName`（`package_info_plus`）与 Release tag（去 `v` 前缀）做语义化比较。
3. 提醒：设置页「检查更新」手动触发；App 启动进入主界面后静默检查一次。
4. 下载安装：`ota_update` 从 Release asset（`memoremind-<tag>-release.apk`）下载带进度，
   并用同一 Release 的 `SHA256SUMS.txt` 做完整性校验，随后经 FileProvider 拉起系统安装器。

## 静默降级（硬性要求）

更新检测走 GitHub，与 App 主业务（用户自建后端，走内网/IPv6）完全隔离。
`UpdateService.fetchLatest()` 对所有异常（限流 403、断网、解析失败、无 Release）一律 try/catch
返回 `null`，绝不向上抛异常；启动静默检查还会遵守「不再提醒」与 24h 最小间隔。
即：**GitHub 请求失败时静默跳过，不阻塞 App 任何业务功能。**

## 配置点（均非敏感）

- [app_config.dart](../app-cross-platform/lib/core/config/app_config.dart)：仓库 owner/repo、包名、
  检查超时、自动检查间隔。
- Android：`AndroidManifest.xml` 增 `REQUEST_INSTALL_PACKAGES` 权限、`OtaUpdateFileProvider` 与
  `InstallResultReceiver`；`res/xml/filepaths.xml` 暴露 `files/ota_update/`；`build.gradle.kts` 开启
  core library desugaring（`ota_update` 7.x 要求）。
- 偏好持久化（[app_prefs.dart](../app-cross-platform/lib/core/storage/app_prefs.dart)）：
  跳过版本、不再提醒、上次检查时间。

## CI 产物

[build-android-release.yml](../.github/workflows/build-android-release.yml) 已在打包时生成
`SHA256SUMS.txt` 并随 APK 一并上传到 Release assets（GitHub，尽力同步 Gitee），App 侧直接消费。

## 关联结论：v1.0.5 诊断合并提交（1f8a7f1）保留

`1f8a7f1`（含 `ce3c409`）为**纯诊断改动**：仅新增 `[ASR]` 日志、区分"权限未授予 / 系统无
RecognitionService"两类根因、优化失败提示与新增调试文档，未改识别方案与权限流程。
它既未修复语音问题也不会引入问题，且其日志正是定位真因所必需，故**保留**（评估结论：不再回切）。
