# 应用内自动更新（GitHub Release + 强制更新策略）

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
   （`<OWNER>` 为构建期注入：Flutter 用 `--dart-define=GITHUB_OWNER`，原生用 `-PgithubOwner` / `GITHUB_OWNER`；CI 直接用 `github.repository_owner`，仓库内不写死账号名）
   （实测更正：本仓库 workflow 未设 `prerelease`，因此 `-rc` 等含连字符的 tag **同样会被标为
   Latest**——`v1.0.6-rc1` 已是 Latest，客户端能正常检测到它，并不存在"-rc 自动排除"的行为。
   若希望 RC 不推荐给普通安装，需在 `build-android-release.yml` 的 release 步骤显式加
   `prerelease: true`）。
2. 版本比较：安装包真实 `versionName`（`package_info_plus`）与 Release tag（去 `v` 前缀）做语义化比较。
3. 提醒：设置页「检查更新」手动触发；App 启动进入主界面后静默检查一次。
4. 下载安装：`ota_update` 从 Release asset（`memoremind-<tag>-release.apk`）下载带进度，
   并用同一 Release 的 `SHA256SUMS.txt` 做完整性校验，随后经 FileProvider 拉起系统安装器。

## 更新策略层（双源，各自独立降级）

「可选推荐更新」与「强制更新」由两个互相独立的源驱动：

1. **GitHub Release（第三方）**：可选更新的**默认来源**，读 `releases/latest` 的版本与 APK 资产。
2. **自建后端 `/api/app/version`（策略源，免登录只读）**：负责**强制更新判定**，
   并可覆盖版本号 / 标题 / 文案 / 下载地址。数据存 `sys_config` 键值表
   （见 [migration_v3_app_update.sql](../backend-python/sql/migration_v3_app_update.sql)），
   共 6 个键：`app_latest_version`、`app_min_support_version`、`app_update_title`、
   `app_update_content`、`app_update_url`、`app_force_update`。
   平台设置页（`settings.html`）提供表单编辑。

合并规则（[update_controller.dart](../app-cross-platform/lib/features/update/update_controller.dart) 的
`_mergeRelease`）：以 GitHub 为基底，后端策略按需覆盖；若后端策略改写了下载地址，
则丢弃 GitHub 侧 SHA256（地址已变，原校验值不再对应）。若 GitHub 不可达但策略给了
版本号 + 下载地址，则以策略兜底，保证强制更新不因 GitHub 故障失效。

## 强制更新判定与安全设计

- **强制触发条件**：`app_force_update == 1` **且** `app_min_support_version` 非空
  **且** 当前版本 < 最低支持版本。三者缺一不强制。
- **默认安全**：6 个键默认全部留空 / 关闭，**默认永不强制、不锁死**，只有显式配置才生效。
- **后端不可用绝不强制**：策略源请求失败 / 超时就返回 `null`，只走 GitHub 可选更新。
- **强制优先级高于「不再提醒 / 跳过版本 / 24h 冷却」**：否则一旦用户勾了「不再提醒」
  就永远收不到强制更新。
- **弹窗行为**：强制模式下全屏弹窗不可关闭（点遮罩、返回键均无效），无「稍后 / 跳过」按钮，
  仅「去下载」；可选更新弹窗则可关闭、可稍后、可跳过该版本。
- **逃生口（防误配锁死）**：强制弹窗标题**连点 7 次**可临时跳过，写入本地偏好
  `update_force_bypass_date`（`yyyy-MM-dd`），**仅当日有效、跨天自动恢复强制**。

## 静默降级（硬性要求）

更新检测与 App 主业务（用户自建后端，走内网/IPv6）隔离。两个源各自 catch-all：
`UpdateService.fetchLatest()`（GitHub）与 `fetchPolicy()`（后端）对所有异常一律 try/catch
返回 `null`，绝不向上抛异常；后端策略探测单独设 4s 超时。启动静默检查还会遵守
「不再提醒」与 24h 最小间隔（**但强制更新路径不受这两者限制**）。
即：**任一源请求失败时静默跳过，不阻塞 App 任何业务功能。**

## 配置点（均非敏感）

- [app_config.dart](../app-cross-platform/lib/core/config/app_config.dart)：仓库 owner/repo、包名、
  检查超时、自动检查间隔、策略接口路径与超时（`updatePolicyPath` / `updatePolicyTimeoutMs`）。
- Android：`AndroidManifest.xml` 增 `REQUEST_INSTALL_PACKAGES` 权限、`OtaUpdateFileProvider` 与
  `InstallResultReceiver`；`res/xml/filepaths.xml` 暴露 `files/ota_update/`；`build.gradle.kts` 开启
  core library desugaring（`ota_update` 7.x 要求）。
- 偏好持久化（[app_prefs.dart](../app-cross-platform/lib/core/storage/app_prefs.dart)）：
  跳过版本、不再提醒、上次检查时间、强制更新逃生口日期（`update_force_bypass_date`）。

## CI 产物

[build-android-release.yml](../.github/workflows/build-android-release.yml) 已在打包时生成
`SHA256SUMS.txt` 并随 APK 一并上传到 Release assets（GitHub，尽力同步 Gitee），App 侧直接消费。

## 关联结论：v1.0.5 诊断合并提交（1f8a7f1）保留

`1f8a7f1`（含 `ce3c409`）为**纯诊断改动**：仅新增 `[ASR]` 日志、区分"权限未授予 / 系统无
RecognitionService"两类根因、优化失败提示与新增调试文档，未改识别方案与权限流程。
它既未修复语音问题也不会引入问题，且其日志正是定位真因所必需，故**保留**（评估结论：不再回切）。
