# OPPO Android 16 语音输入「麦克风权限失败」真机调试指南

> 适用分支：`debug/mic-permission-oppo`（已合并至 main，v1.0.6 起 release 包自带诊断日志）
> 设备：OPPO 国行（ColorOS / Android 16，API 36）
> 现象：App 内点语音输入按钮 → 系统弹出麦克风权限 → 选「单次授权」→ App 提示无法使用语音识别
> 目标：用真机 + adb 定位到底是**权限问题**还是**系统语音识别服务缺失**，为后续修复方案提供证据

---

## 0. 已确诊结论（2026-10-16）

**根因 B 已实锤**，不需要再走完整四步诊断。

你在 v1.0.6 上截图看到的错误：

```
PlatformException(recognizerNotAvailable, Speech recognition not available on this device)
```

这是 Android 系统直接返回的错误码，含义为：
- **系统没有可被三方 App 调用的语音识别服务**
- 与麦克风权限**完全无关**（你截图时已授权）
- 国行 ColorOS 的已知限制（Google 识别服务缺失 + 小布不开放）

**后续方向**：不再尝试修复系统识别方案，直接切换到替代方案（见《voice-asr-solution.md》）。

---

## 1. 如果你仍需要采集日志（可选）

以下场景才需要继续看本文档：
- 你想验证其他 Android 设备/模拟器上 `speech_to_text` 是否可用
- 你想给 issue/社区提供诊断证据
- 你想确认 ColorOS 的某个后续版本是否开放了 RecognitionService

否则，请直接跳到《voice-asr-solution.md》选择替代方案。

### 1.1 三种日志提供方式（按简易程度排序）

**方式一：截图（最推荐，已够用）**

直接截取 App 内 SnackBar 的错误提示。截图已包含完整诊断信息（如你本次提供的 `PlatformException(recognizerNotAvailable, ...)`），通常不需要进一步抓 logcat。

**方式二：logcat 导出（需要 ADB）**

1. 电脑安装 Android SDK platform-tools（含 `adb` 命令）
2. 手机开启开发者模式 → USB 调试（或无线调试）
3. 执行：
   ```powershell
   adb logcat -c
   adb logcat | Select-String "ASR|flutter|RecognitionService"
   ```
4. 手机上复现问题（点麦克风 → 授权）
5. 把终端输出复制粘贴发给我，或导出文件：
   ```powershell
   adb logcat -d > asr-debug.log
   ```

**方式三：ADB 系统诊断命令（最详细）**

```powershell
# 查系统是否有语音识别服务
adb shell pm query-services -a android.speech.RecognitionService --components

# 查权限状态
adb shell dumpsys package com.zbaiquan.memoremind | Select-String "RECORD_AUDIO"
adb shell appops get com.zbaiquan.memoremind RECORD_AUDIO
```

> **⚠️ 当前情况下不需要执行方式二/三**：你的截图已给出 `recognizerNotAvailable` 错误码，这是系统级 API 的明确返回，等同于 logcat 中的 `Speech recognition not available` 日志。继续采集日志不会得到更多信息。

---

## 2. 原调试流程（保留，供参考）

App 用的 `speech_to_text` 插件原理是调用 **Android 系统自带的语音识别服务（RecognitionService）**，插件初始化 `initialize()` 返回 false 有**两类完全不同**的根因：

| 根因 | 判定特征 | 与麦克风权限的关系 |
| --- | --- | --- |
| A. 麦克风权限没拿到 | `hasPermission=false` | 真权限问题 |
| B. 系统没有可被三方 App 调用的语音识别服务 | `hasPermission=true` 但 `initialize=false` | **与权限无关** |

> ⚠️【重点】**国行 OPPO/ColorOS 高度怀疑是 B**：系统未内置 Google App（Google 语音识别），而小布助手的识别服务通常**不向第三方 App 开放 `RecognitionService` 接口**。表现正好就是：权限弹框照弹、用户也授权了，但识别依然不可用。旧版 UI 不加区分地提示「请检查麦克风权限」，有误导性；本分支已把两种原因分开打印（见第 4 节）。

本分支只做**定位与诊断**，不改识别方案。确认根因后的修复方向见第 7 节。

---

## 2. 环境准备

### 2.1 本机需要

1. Flutter SDK（`flutter doctor` 全绿，至少 Android toolchain 可用）
2. Android SDK **platform-tools**（提供 `adb` 命令），路径一般在 `%LOCALAPPDATA%\Android\Sdk\platform-tools`，建议加入 PATH
3. 一根数据线（或用 2.4 的无线调试）

验证：

```powershell
flutter --version
adb version
```

### 2.2 OPPO 手机开启开发者模式（ColorOS）

1. **设置 → 关于本机 → 版本信息 → 版本号**，连续快速点击 7 次，直到提示「您已处于开发者模式」（部分 ColorOS 版本要求先设置锁屏密码/登录账号）
2. **设置 → 系统设置 → 开发者选项**，打开：
   - **USB 调试**
   - **USB 安装**（允许通过 USB 安装应用，否则 `flutter run` 推包装不上；首次开启时留意手机屏幕上的安装确认弹框）
   - 建议同时关闭/确认 **「权限监控」** 相关开关（见第 5 节 ColorOS 专属坑）

### 2.3 USB 连接并授权

1. 手机用数据线连电脑，连接模式选「**传输文件 / MTP**」（仅充电模式下 adb 可能识别不到）
2. 手机弹出「**是否允许 USB 调试？**」勾选「一律允许」并确定
3. 电脑执行：

```powershell
adb devices -l
```

看到设备号且状态为 `device`（不是 `unauthorized`）即成功。

---

## 2.4 无线调试（可选，Android 11+，Android 16 原生支持）

不想插线时用：

1. 开发者选项 → 打开「**无线调试**」（手机与电脑需在同一局域网）
2. 点「**使用配对码配对设备**」，记下弹窗中的 `IP:配对端口` 和 6 位配对码
3. 电脑执行（注意：**配对端口 ≠ 连接端口**）：

```powershell
adb pair 192.168.x.x:配对端口
# 输入 6 位配对码
adb connect 192.168.x.x:连接端口
```

连接端口在无线调试主界面显示。`adb devices` 看到设备即完成。

---

## 3. 真机运行 debug 包

debug 包不走 CI 的正式 JKS 签名（用本机 debug 证书），与已安装的 release 包签名不同、不能共存，**第一次运行前先卸载手机上的 release 版**：

```powershell
adb uninstall com.zbaiquan.memoremind
```

然后运行（在项目 `app-cross-platform` 目录下）：

```powershell
cd c:\code\trae\MemoRemind\app-cross-platform
flutter devices
flutter run -d <设备ID> --debug
```

常用按键（运行中的终端内）：`r` 热重载、`R` 热重启、`q` 退出。

> ⚠️【重点】语音按钮在**登录后的「输入」页面**。App 默认服务器地址是占位符 `http://<服务器IP>:8066`，真机调试时先在登录页/设置页填你局域网服务器地址并登录，才能进到语音按钮所在页面。本项目已允许明文 HTTP（`usesCleartextTraffic=true`），局域网 HTTP 可直接访问。

---

## 4. 诊断四步法（核心）

### Step 1：看 App 内新的诊断文案

本分支已改造失败提示。点语音按钮授权后，SnackBar 会直接给出区分后的原因：

- 「**麦克风权限未授予（hasPermission=false）**」→ 走第 5 节权限分支排查
- 「**麦克风权限已授予，但系统语音识别服务不可用（无 RecognitionService）**」→ 根因 B 基本实锤，走 Step 4 取系统证据
- 「启动语音监听失败: xxx」→ 把异常文本一并记录

### Step 2：抓 logcat 中的 `[ASR]` 日志

另开一个终端，先清缓冲再抓日志（Windows CMD 写法）：

```powershell
adb logcat -c
adb logcat | findstr "ASR flutter SpeechRecognizer RecognitionService speech_to_text"
```

PowerShell 写法：

```powershell
adb logcat -c
adb logcat | Select-String -Pattern "ASR|flutter|SpeechRecognizer|RecognitionService|speech_to_text"
```

然后在手机上复现：点麦克风 → 单次授权。期望看到的关键日志形如：

```text
[ASR] 准备初始化，当前麦克风权限: hasPermission=false
[ASR] 初始化结果: available=false, hasPermission=true, isAvailable=false, lastError=...
```

> ⚠️【重点】**重点看第二行三个字段的组合**：
> - `available=false, hasPermission=false` → 权限分支
> - `available=false, hasPermission=true, isAvailable=false` → 系统识别服务缺失（根因 B）
> - 若有 `[ASR] 识别错误回调: errorMsg=xxx`，把错误码对照第 6 节表格记录

日志文件留档（便于后续贴给修复用）：

```powershell
adb logcat -d > asr-debug.log
```

### Step 3：用 adb 核实系统侧权限状态

查权限授予情况（CMD）：

```powershell
adb shell dumpsys package com.zbaiquan.memoremind | findstr /C:"RECORD_AUDIO"
```

PowerShell：

```powershell
adb shell dumpsys package com.zbaiquan.memoremind | Select-String "RECORD_AUDIO"
```

看到 `granted=true` 即系统层面已授权。查 AppOps 运行时状态：

```powershell
adb shell appops get com.zbaiquan.memoremind RECORD_AUDIO
```

`ALLOW` 为已授权；单次授权在 App 退到后台后可能变为 `IGNORE`/自动撤销（见第 5 节）。

**恢复到「从未授权」状态以反复复现弹框**（任选其一）：

```powershell
adb shell pm revoke com.zbaiquan.memoremind android.permission.RECORD_AUDIO
adb shell pm reset-permissions com.zbaiquan.memoremind
```

### Step 4：查系统是否存在可被三方调用的 RecognitionService

> ⚠️【重点】这一步是区分根因 B 的决定性证据。

查询注册了语音识别服务的组件（Android 11+）：

```powershell
adb shell pm query-services -a android.speech.RecognitionService --components
```

- **输出为空 / 提示无此服务** → 系统没有可被三方调用的语音识别服务，**根因 B 实锤**
- 输出中若只有 `com.coloros.../com.heytap...` 之类的小布内部组件，也可能对三方调用不可用，需要结合 Step 2 的 `available=false` 综合判定

查系统当前设定的默认识别服务（部分 ROM 该值为空）：

```powershell
adb shell settings get secure voice_recognition_service
```

查机内是否安装 Google App / 语音相关包（国行机通常没有 Google 包）：

```powershell
adb shell pm list-packages | findstr /i "google speech heytap coloros assistant breeno"
```

PowerShell：

```powershell
adb shell pm list packages | Select-String -Pattern "google|speech|heytap|coloros|assistant|breeno"
```

> 若 `pm query-services` 在你的 ColorOS 版本上不支持，用兜底命令：
> `adb shell dumpsys package | findstr /i speech`

---

## 5. ColorOS 专属坑清单

1. **「单次授权」的语义**：单次授权只在 App 处于前台期间有效，App 退后台/进程重启后系统自动撤销，下次再点麦克风会重新弹框。排查时 App 保持前台。
2. **开发者选项里的「权限监控」**：ColorOS 有权限监控/权限合规改造机制，个别情况下会拦截或改写三方 App 的权限行为。调试期建议在开发者选项里找「**禁用权限监控**」类开关临时关闭，再复现一次排除干扰（不同版本名称略有差异）。
3. **「USB 调试（安全设置）」**：若 adb 的 `pm grant/revoke` 等改权限命令不生效，打开该开关后再试（开启时可能要求联网校验）。
4. **系统识别服务缺失（最大嫌疑）**：见第 1 节根因 B，国行 ColorOS 普遍无 Google 语音识别、小布服务不开放给三方。
5. **麦克风被占用**：通话、录音、其他语音 App 占用麦克风时，错误码常见 `error_busy` / `error_audio`，看状态栏是否有绿色麦克风指示器，清后台后重试。
6. **Google 识别走网络**：少数装了 Google 服务的机型，识别请求走 Google 服务器，国内网络下会返回 `error_network` / `error_server` 超时——表现同样是「用不了」。

---

## 6. speech_to_text Android 常见错误码对照表

| 错误码（logcat 中 errorMsg） | 含义 | 典型原因 |
| --- | --- | --- |
| `error_permission` | 权限被拒 | 用户拒绝/ColorOS 拦截 |
| `error_speech_recognition_unavailable` | 无可用识别服务 | **国行无 RecognitionService，即根因 B** |
| `error_audio` | 音频录制失败 | 麦克风被占用/声道异常 |
| `error_busy` | 识别器忙 | 上一次会话未结束 |
| `error_network` / `error_server` | 网络/服务端错误 | Google 识别服务不通 |
| `error_client` | 客户端错误 | 识别服务绑定失败 |
| `error_speech_timeout` / `error_no_match` | 没听到语音/无结果 | 环境噪音、没说话 |
| `error_language_not_supported` / `error_language_unavailable` | 语言不支持 | `zh_CN` 在该识别服务上不可用 |

---

## 7. 定位结论与后续修复方向（本分支不实施）

- **若结论为 A（权限问题）**：后续可在点麦克风前用 `permission_handler` 显式申请 `Permission.microphone`，被永久拒绝时引导跳转系统设置页（`openAppSettings()`），并在 UI 区分「拒绝/永久拒绝/单次授权过期」。
- **若结论为 B（系统无识别服务，大概率）**：系统识别方案在国行 OPPO 上走不通，三条可选路线，后续单开需求评估：
  1. **端侧离线识别**：接入 sherpa-onnx / Vosk 等自带模型的方案，不依赖系统服务、不依赖 GMS，但包体积增大；
  2. **服务端 ASR**：录音后调豆包等云端语音识别（项目已有豆包大模型配置基础），需新增录音、上传、配额与隐私提示；
  3. 引导用户安装 Google App——国行场景不现实，不推荐。

> ⚠️【重点】**把第 4 节四步的输出（SnackBar 文案 + `[ASR]` 日志 + dumpsys 权限行 + query-services 结果）整理记录到 `docs/` 或 issue**，再决定走哪条修复路线。

---

## 8. 常用命令速查

```powershell
# 设备
adb devices -l

# 安装/卸载
adb install -r build\app\outputs\flutter-apk\app-debug.apk
adb uninstall com.zbaiquan.memoremind

# 日志
adb logcat -c
adb logcat | findstr "ASR flutter SpeechRecognizer RecognitionService"
adb logcat -d > asr-debug.log

# 权限
adb shell dumpsys package com.zbaiquan.memoremind | findstr /C:"RECORD_AUDIO"
adb shell appops get com.zbaiquan.memoremind RECORD_AUDIO
adb shell pm grant com.zbaiquan.memoremind android.permission.RECORD_AUDIO
adb shell pm revoke com.zbaiquan.memoremind android.permission.RECORD_AUDIO
adb shell pm reset-permissions com.zbaiquan.memoremind

# 识别服务
adb shell pm query-services -a android.speech.RecognitionService --components
adb shell settings get secure voice_recognition_service
adb shell pm list packages | findstr /i "google speech heytap coloros assistant"

# Flutter
flutter devices
flutter run -d <设备ID> --debug
```
