# 移动端（Android / Flutter）交付说明

> 面向使用者的总览文档：状态、功能、构建、产物、签名、安全与接口改动。
> 工程细节见 [app-cross-platform/README.md](../app-cross-platform/README.md)。

## 一、当前状态

跨平台移动端 **Android 版本已完成并可出包**，功能对齐 Web 版，与 Web 端复用同一套后端 REST 接口。

- 技术栈：Flutter 3.47（Dart 3.13）+ Material 3 + Riverpod + GoRouter + Dio
- 目标平台：**Android 16（API 36）**，最低 Android 7.0（API 24）
- 应用包名：`com.zbaiquan.memoremind`，应用名：`MemoRemind`

## 二、已实现功能（对齐 Web 版）

| 模块 | 能力 |
| --- | --- |
| 账号 | 登录、注册（受“是否开放注册”开关约束）、邮箱未验证拦截、会话令牌安全存储、退出登录 |
| 提醒任务 | AI 解析自然语言 → 逐条确认/编辑/增删 → 批量入库；列表（状态筛选 + 分页 + 下拉刷新 + 滚动加载）；详情（含推送日志）；编辑 / 取消 / 删除 |
| 时间线 | AI 解析 → 逐条确认 → 批量入库；列表（分类筛选 + 分页）；详情；编辑 / 删除 |
| 智能录入 | 文字输入 + 系统语音输入（端上 ASR）；提醒 / 时间线双 Tab |
| 我的 | 账号信息；个人 WebHook / LLM 配置（密钥不回显、可一键测试推送）；主题切换；服务器地址切换；关于页 |

## 三、交付产物

产物目录：`releases/android/`

| 文件 | 说明 |
| --- | --- |
| `memoremind-1.0.2-release.apk` | 可直接安装的 Release 包（通用包，含 arm64-v8a / armeabi-v7a / x86_64） |
| `SHA256SUMS.txt` | APK 校验值 |
| `symbols/` | 混淆符号表（`app.android-arm64.symbols` 等），**仅用于还原线上崩溃堆栈，请勿随包分发** |

安装方式：把 APK 传到手机 → 点击安装 → 按提示允许“安装未知来源应用”。

### 验收信息（可核对）

| 项 | 值 |
| --- | --- |
| 包名 | `com.zbaiquan.memoremind` |
| 应用名 / 版本 | MemoRemind / 1.0.2（versionCode 3） |
| 编译与目标 SDK | compileSdk 36、targetSdk 36（Android 16） |
| 最低版本 | Android 7.0（API 24） |
| ABI | arm64-v8a、armeabi-v7a、x86_64 |
| APK SHA-256 | `fbc6ce98219a3225a156e38b62263d592f02a88f4273abfe4fff8e4eb602e09c` |
| 签名证书 SHA-256 | `fbb6466c3d446ef27ccf035560d35a23be6fe148b4d25d0729531ddf322808b4` |

签名证书 DN：`CN=MemoRemind, OU=Personal, O=MemoRemind, L=Local, ST=Local, C=CN`
（已启用 v1 + v2 + v3 签名，`apksigner verify` 校验通过）

## 四、安全基线（对标大厂 Release 配置）

1. **会话令牌加密存储**：仅存于 Android Keystore（`flutter_secure_storage`，AES-GCM + RSA 密钥包裹），不落盘明文。
2. **明文（HTTP）流量：放行**。本应用面向「用户自建后端」，服务器地址在运行期可改
   （支持 IPv4 / IPv6 / 域名），而 Network Security Config 只能编译期固定、无法覆盖用户可能填写的地址，
   因此 `network_security_config.xml` 采用 `cleartextTrafficPermitted="true"`，
   清单里的 `android:usesCleartextTraffic` 也同步为 `true`（避免任何一层按该属性判定）。
   仍保留系统证书信任锚；后端支持 HTTPS 后应改回 `false`。
3. **禁止云备份 / 设备迁移**：`allowBackup=false` + `data_extraction_rules.xml`，避免加密凭证被带出设备。
4. **混淆与瘦身**：Release 开启 R8（代码压缩 + 混淆 + 资源收缩），Dart 层额外启用 `--obfuscate`。
5. **权限最小化**：仅 `INTERNET` 与 `RECORD_AUDIO`（语音录入）。

## 五、签名密钥（重要）

- 签名文件：`app-cross-platform/android/app/upload-keystore.p12`（PKCS12 格式）
- 口令文件：`app-cross-platform/android/key.properties`
- 当前状态：**未纳入版本库**（已在 `.gitignore` 中排除）

这意味着：

- 仓库里的 `memoremind-1.0.0-release.apk` 是用上述密钥签名的；
- 若在**其它机器**上重新构建且没有这两个文件，Gradle 会回退到 debug 签名，
  产出的 APK 与已安装版本**签名不一致，无法覆盖升级**（需卸载重装）。

**建议**：将 `upload-keystore.p12` 与 `key.properties` 单独安全备份（密码管理器 / 私有网盘），
并牢记口令。丢失后无法再对同一应用做覆盖升级。

### 重新生成密钥（如需）

```bash
keytool -genkeypair -v -keystore upload-keystore.p12 -storetype PKCS12 \
  -keyalg RSA -keysize 2048 -validity 10000 -alias upload \
  -dname "CN=MemoRemind, OU=Personal, O=MemoRemind, L=Local, ST=Local, C=CN"
```

## 六、构建步骤

前置：Flutter SDK 3.47+、JDK 17、Android SDK（platform 36 + build-tools 36.0.0）。

```bash
cd app-cross-platform
flutter pub get
flutter analyze                                     # 静态检查
flutter build apk --release --obfuscate --split-debug-info=build/debug-info
```

产物：`build/app/outputs/flutter-apk/app-release.apk`

## 七、后端接口改动（本次新增，未改动任何页面路由行为）

移动端需要 JSON 列表/分页与个人信息接口，后端**仅新增**以下接口：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/reminders` | 提醒列表（`status` / `page` / `page_size`，返回 `items/total/page/page_size`） |
| GET | `/api/timeline` | 时间线列表（`category` / `page` / `page_size`） |
| GET | `/api/auth/me` | 当前登录用户信息 |
| GET | `/api/auth/config` | 是否开放注册、是否强制邮箱验证 |

详见 [docs/api.md](api.md)。

> 注意：认证类接口（`/login`、`/register`、`/logout`、`/verify-email`）**没有 `/api/auth` 前缀**，
> 浏览器访问返回 303 跳转，携带 `Accept: application/json` 时返回 JSON。
> 旧版 api.md 中的路径已按实际实现修正。

## 八、验证情况

已完成：

- [x] `flutter analyze` 零告警
- [x] Release APK 构建成功，且已用正式证书签名（`apksigner verify` 通过）
- [x] 清单核对：`targetSdk 36`（Android 16）、label `MemoRemind`、权限仅 INTERNET + RECORD_AUDIO
- [x] 客户端与后端接口逐字段比对一致（提醒 / 时间线 / 认证 / 配置）
- [x] 真机运行验证（2026-11-05）：登录、记住账号密码（原生 + Flutter）、原生版设置页服务器地址回填

未完成：

- [ ] 真机复验其余功能（AI 解析录入全流程、列表分页等）

## 九、常见问题排查

### 1. 输入了新服务器地址，登录仍报「无法连接服务器」

**v1.0.0 的问题**：登录页输入框里的地址，只有点了「保存地址」才生效；直接点「登录」
仍然使用**上一次保存的地址**。所以输入 IPv6 后直接登录，请求其实打到了旧的默认地址
`http://<服务器IP>:8066`，在纯 IPv6 网络下自然连不上（浏览器能打开是因为访问的就是 IPv6 地址本身）。

**v1.0.1 已修复**：点「登录」会自动应用输入框中的地址，无需先保存。

### 2. IPv6 地址的写法

- 写成 **带方括号** 的形式并带上端口：`http://[f10:...:7fed]:8066`
- 协议前缀 `http://` 可以省略，App 会自动补上
- 不要漏掉方括号，否则冒号会被当成端口分隔符而解析失败

### 3. 报错信息怎么读

自 **v1.0.2** 起，连接失败的提示会带出 **OS 错误号（errno）** 与 **实际请求地址**，例如：

```
无法连接服务器，请检查网络与服务器地址
底层错误：Connection failed（Network is unreachable，errno=101）
请求地址：http://[<服务器IPv6>]:8066/login
```

对照下表即可定位（`errno` 是关键）：

| errno | 名称 | 含义与常见原因 |
| --- | --- | --- |
| 101 | `ENETUNREACH` | **无可用路由**：手机当前网络到该地址没有路由（如当前 Wi-Fi 无 IPv6 出口、或流量走了不支持 IPv6 的代理/VPN）→ 换网络，或改用可达的地址 |
| 13 | `EACCES` | 权限/策略拒绝：被明文策略拦截，或缺网络权限 |
| 111 | `ECONNREFUSED` | 端口未监听：后端未启动 / 端口不对 / 防火墙拒绝 |
| 110 | `ETIMEDOUT` | 超时：地址可达但无响应（中间设备丢包） |
| 113 | `EHOSTUNREACH` | 主机不可达：路由或防火墙问题 |

**同一个地址在浏览器能打开、App 打不开时，优先看 errno**：
若为 `101`，说明 App 所在网络路径（可能是 VPN/代理的分应用路由）与浏览器不同。

## 十、后续可做

> 已知问题的专项计划见 [docs/todo.md](todo.md)（含飞书重复推送、安装包改用 GitHub Releases 等）。

- iOS 版本（Flutter 同一套代码，需 macOS + Xcode）
- 应用图标与启动页美化（当前为 Flutter 默认图标）
- 离线缓存与推送（如需 App 侧接收提醒，可对接厂商推送或自建长连接）
- 服务器地址支持 HTTPS + 证书校验，进一步收紧明文放行策略
