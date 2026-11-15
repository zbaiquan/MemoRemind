# 两版移动端「下载语音识别模型」故障诊断与修复（2026-11-15）

> 适用：`app-cross-platform`（Flutter）与 `app-android-native`（Kotlin Compose）。
> 结论：本次修复解决「闪退 / 静默失败 / 误导提示 / 架构不匹配」四类代码缺陷；
> **模型资产本身仍需托管到一个可匿名访问的地址**（见「五、仍需人工完成的一步」）。

## 一、现象

- 跨平台版：智能录入页点麦克风，Snackbar 提示「无法使用语音识别：语音模型下载失败，
  请检查网络后重试 …（详细日志见 logcat 过滤 [ASR]）」。
- 原生版：点麦克风触发下载后，App 直接退出到桌面（模拟调试同样复现）。

## 二、诊断证据

### 1. 原生版闪退真凶：Compose 进度条空指针（adb logcat 实证）

授权模拟器 USB 调试后抓取 crash buffer（2026-11-14 10:12:15）：

```
E/AndroidRuntime: FATAL EXCEPTION: main
  Process: com.zbaiquan.memoremind.nativeapp.debug
  java.lang.NullPointerException
    at ...InputScreenKt.InputScreen$lambda$13$0$3$0(InputScreen.kt:148)
    at androidx.compose.material3.ProgressIndicatorKt.LinearProgressIndicator...
```

`InputScreen.kt` 原实现在 `if (asrPreparing && asrDownloadProgress != null)` 分支里，
仍用 `asrDownloadProgress!!` 在 `LinearProgressIndicator(progress = { ... })` 的 lambda
与文本中二次读取状态。Compose 的 semantics / 绘制阶段会在另一次快照中调用该 lambda，
此时 StateFlow 可能已回落为 `null`，强解引用抛 NPE 直接杀死主线程 → 表现为「闪退」。

> 注：此前 `docs/native-crash-investigation.md` 记录的「崩溃四」是 JNI `Error` 漏网路径，
> 已于 `1de539b` 加固；本次是**另一条**独立的 Compose 空指针路径，两者不冲突。

### 2. 下载源确实不可用（不是用户网络问题）

两版都从 `asr-model-v1` Release 下载模型；原生版额外下载推理库：

| 文件 | 大小（字节） | 用途 |
|---|---|---|
| `model.int8.onnx` | 26,342,340 | 流式 zipformer2 CTC 中文 int8 模型 |
| `tokens.txt` | 13,366 | 词表 |
| `bbpe.model` | 255,180 | BBPE 分词模型 |
| `libonnxruntime.so` | 22,249,552 | 仅原生版按需下载（release 包不内置） |
| `libsherpa-onnx-jni.so` | 4,771,760 | 仅原生版按需下载 |

核实结果（通过本机代理，使用**已存在的本机凭证**做只读 API 查询）：

- `GET /repos/<OWNER>/MemoRemind` → `"private": true`，仓库为**私有**；
- 带凭证列出全部 Releases：只有各 App 版本（如 `v1.2.3-rc1`），**没有 `asr-model-v1` 对应的 Release**；
- 带凭证查 `GET /releases/tags/asr-model-v1` → `404 Not Found`；
- 匿名访问 Release 页面与 `tokens.txt` 直链 → `404`。

即：`asr-model-v1` 只存在一个**本地/远端 git tag**（指向无关提交），模型资产从未作为
Release 资产发布；且私有仓库的资产即便上传，App 无凭证的裸 URL 依然拿不到。
`docs/android-apk-size-optimization.md` 中「验证下载 URL 可访问」「首次安装测试」两项
一直未勾选，与此吻合。

### 3. 架构不匹配（模拟器专属）

AVD `Medium_Phone` 为 `x86_64`（Android 37），而两版 APK / 按需下载的推理库全部是
`arm64-v8a`（ELF machine `0xB7`），`abiFilters` 也只保留 arm64。
即使下载源修好，x86_64 模拟器上 `System.loadLibrary` / `System.load` 也必然失败。
此前这类失败抛 `UnsatisfiedLinkError`（属 `Error`），跨平台版原生层只 `catch (Exception)`，
存在未捕获 Error 杀进程的路径。

## 三、本次代码修复

| 文件 | 修复 |
|---|---|
| `app-android-native/.../feature/input/InputScreen.kt` | 用局部 `val downloadProgress` 捕获非空值，去掉 `!!` 并对进度 `coerceIn(0f,1f)`，根除 NPE 闪退 |
| `app-android-native/.../feature/asr/AsrModelManager.kt` | 新增 `lastError`；`[ASR]` 日志打印下载 URL、HTTP 状态码与异常；失败原因不再丢失 |
| `app-android-native/.../feature/asr/NativeRuntimeManager.kt` | 同上；HTTP 404/403 明确记为「资源未部署」而非「检查网络」 |
| `app-android-native/.../feature/asr/SpeechEngine.kt` | `ensureReady()` 短路：推理库失败后不再白下 26MB 模型 |
| `app-android-native/.../feature/input/InputViewModel.kt` | Snackbar 展示真实失败原因并打 `[ASR]` 日志 |
| `app-android-native/.../com/k2fsa/sherpa/onnx/SherpaNativeLoader.kt` | 加载前检查 `Build.SUPPORTED_ABIS`，非 arm64 设备给出明确提示，不再含糊失败 |
| `app-android-native/app/build.gradle.kts` | 注入 `BuildConfig.ASR_MODEL_BASE_URL`，支持 `-PasrModelBaseUrl=<URL>/` 构建期覆盖 |
| `app-android-native/.../core/config/AppConfig.kt` | 下载源改读 `BuildConfig`，无需改代码即可换源 |
| `app-cross-platform/lib/features/asr/asr_model_manager.dart` | 不再吞异常：写 `lastError` + `developer.log` 打印 `[ASR]` 日志（含 URL / HTTP 状态 / 校验失败原因） |
| `app-cross-platform/lib/features/asr/native_asr_service.dart` | `lastFailureReason` 带上真实原因；MethodChannel 改收 `String?`（null=成功，非 null=原生层错误文案） |
| `app-cross-platform/lib/core/config/app_config.dart` | 支持 `--dart-define=ASR_MODEL_BASE_URL=<URL>/` 构建期覆盖 |
| `app-cross-platform/android/.../asr/NativeAsrService.kt` | `ensureAvailable()` 返回失败原因；ABI 预检；`catch (Exception)` 全部改 `catch (Throwable)`，堵住 JNI `Error` 杀进程路径 |

修复后日志可用 `adb logcat -s ... | grep '\[ASR\]'` 或过滤 `[ASR]` 关键字查看，
提示文案里的「详细日志见 logcat 过滤 [ASR]」才真正生效。

## 四、本地资产已恢复（不入库）

`models/` 已在 `.gitignore` 中。以下命令可从仓库历史重新取出 5 个资产，
校验大小与上表一致：

```bash
mkdir -p models/asr
P=app-cross-platform/assets/asr/sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01
for f in model.int8.onnx tokens.txt bbpe.model; do
  git -c core.autocrlf=false show "89e58bf^:$P/$f" > "models/asr/$f"
done
cp app-android-native/app/src/debug/jniLibs/arm64-v8a/*.so models/asr/
ls -l models/asr/
```

## 五、资产托管（已于 2026-11-15 rc3 完成，详见第七节）

> rc2 阶段此处记录的是「待人工完成」的两个备选方案；rc3 已采用独立公开资产仓库落地，
> 以下内容保留作为决策参考，实际生效地址见第七节。

代码只能保证「失败时说清楚、不闪退」，不能凭空变出下载源。二选一：

**方案 A · 沿用 GitHub Release（需把仓库改为 public）**

1. 把 `<OWNER>/MemoRemind` 可见性改回公开（私有仓库的资产无法匿名下载）；
2. 在已有 tag `asr-model-v1` 上创建 Release，上传 `models/asr/` 下 5 个文件；
3. 匿名验证：`curl -I <release 直链>/tokens.txt` 应返回 `200` 且 `Content-Length: 13366`。

上传命令示例（用 `gh` 自带的浏览器登录态，凭据由 gh 自行保管，禁止写入仓库）：

```bash
gh auth login
gh release create asr-model-v1 models/asr/* --title "ASR model v1" --notes "离线语音识别模型与推理库"
# 若 Release 已存在，改用：gh release upload asr-model-v1 models/asr/* --clobber
```

**方案 B · 换任意公开静态地址（不改仓库可见性）**

把 5 个文件放到自建服务 / 对象存储 / CDN，构建时覆盖下载源：

```bash
# Flutter
flutter build apk --release --dart-define=ASR_MODEL_BASE_URL=<公开地址>/
# 原生
./gradlew assembleRelease -PasrModelBaseUrl=<公开地址>/
```

目标目录下 5 个文件名必须保持不变，且支持匿名 GET、返回真实字节流。

CI 发版（推送 `v*` TAG 触发）同样支持覆盖：在 GitHub 仓库
Settings → Variables 添加 `ASR_MODEL_BASE_URL`，或手动触发 workflow 时填写
`asr_model_base_url`；两者为空则使用默认地址。变量只存地址，不含任何凭据。

## 六、验证方法

1. 用 **arm64** 真机或 arm64 AVD（x86_64 模拟器会在加载阶段给出明确提示，属预期行为）；
2. `adb logcat -c`，点麦克风触发下载，过滤 `[ASR]`：应看到每个文件的下载 URL 与 HTTP 状态；
3. 源不可用时：Snackbar 显示 `HTTP 404（模型资源未部署或不可匿名访问）`，**App 不退出**；
4. 源可用时：进度条走到 100% 后进入识别，进度状态回落 null 不再触发 NPE；
5. 回归 `docs/native-crash-investigation.md` 的「崩溃四」场景，确认仍无进程死亡路径。

## 七、rc2 复盘与 rc3 修复（2026-11-15 补充）

### 1. 为什么 rc2 装了新包仍然失败

- CI 已正常产出 `v1.2.3-rc2` 的两个 APK（工作流 success、Release 8 个资产）；
- 但仓库 Actions Variables 为空（`GET /actions/variables` → `total_count: 0`），
  即 `ASR_MODEL_BASE_URL` 未注入，两个 APK 仍打 rc2 代码里的默认地址
  `<OWNER>/MemoRemind/releases/download/asr-model-v1/`；
- rc2 只修了代码缺陷与「可覆盖能力」，**没有完成资产托管**，所以安装后两版都仍报下载失败。
  原生版从「闪退」变成「错误提示」，正是 Compose 进度条 NPE 修复生效的表现，不是新故障。

### 2. 私有仓库的决定性影响（实证）

| 检查 | 结果 |
| --- | --- |
| `GET /repos/<OWNER>/MemoRemind`（带本机已存凭证） | `"private": true` |
| `GET /releases/tags/asr-model-v1`（带凭证） | `404`，该 tag 只有 git tag、没有 Release |
| 带凭证列出全部 Releases | 仅 5 个 App 版本 tag，无模型 Release |
| 匿名 GET 私有仓库里**确实存在**的 `v1.2.3-rc2` 资产 | `Not Found` |
| 匿名 API 查 Gitee 镜像仓库 | `Not Found Project`（同为私有） |
| 列出账号下 public 仓库 | 0 个，无现成公开托管点 |

结论：即使把 5 个文件传到 `<OWNER>/MemoRemind` 的 Release，App 用不带凭证的裸 URL
依然拿不到；而 token 按 AGENTS.md 红线绝不能写进 APK 或仓库。把主仓库改回 public
也不可取（仓库转私有有安全原因）。因此必须换一个独立、可匿名访问的地址。

### 3. rc3 落地：独立公开资产仓库 + 双源回退

- 新建公开仓库 `<OWNER>/MemoRemind-Assets`（仅 5 个静态资产，无代码、无凭据），
  主仓库 `<OWNER>/MemoRemind` 保持 private；
- 同一批资产提供两条匿名路径：
  - 主源：`https://raw.githubusercontent.com/<OWNER>/MemoRemind-Assets/main/asr/`（仓库文件）
  - 备源：`https://github.com/<OWNER>/MemoRemind-Assets/releases/download/asr-model-v1/`（Release 资产）
- 两版下载层改为按序遍历源列表，每个源都做 **HTTP 状态 + 文件大小** 双重校验，
  任一源成功即写入；全部失败才把真实原因显示在界面并保留 `[ASR]` 日志；
- 实测（不带任何凭证、直连）：5 个文件全部 `HTTP 200`，字节数与配置一致
  （tokens 13,366 / bbpe 255,180 / jni 4,771,760 / onnxruntime 22,249,552 / model 26,342,340），
  大文件约 2 MB/s；
- 顺带修正 `AppConfig.ASR_RUNTIME_EXPECTED_SIZES` 中 `libonnxruntime.so` 的预期大小
  （22,249,560 → 22,249,552，与从 git 历史恢复的实物一致；±2% 容差下不影响校验）。

### 4. 遗留与验证

- 首次安装「下载 → 识别」全链路仍需 **arm64 真机** 实测（x86_64 模拟器无法加载 arm64 .so）；
- 手机网络需能直连 `raw.githubusercontent.com` 或 GitHub Release；若两者都被网络环境阻断，
  可再配一个国内静态地址（对象存储 / CDN），通过 `--dart-define` / `-PasrModelBaseUrl` /
  CI 变量覆盖，无需改代码重新发版。

### 5. rc3 出包验证（2026-11-15 完成）

| 检查项 | 结果 |
| --- | --- |
| TAG `v1.2.3-rc3` 触发的「Build & Release Android APK」 | `completed / success`（run 43676708839） |
| Release 资产 | `app-flutter-arm64-v1.2.3-rc3.apk`（52,706,185 B）、`app-native-android-arm64-v1.2.3-rc3.apk`（5,593,148 B）及符号表/校验和 |
| 匿名复测 5 个资产直链 | 全部 `HTTP 200`，字节数与两版 `EXPECTED_SIZES` 逐项一致 |
| CI 空变量处理 | workflow 用 `if [ -n "$ASR_MODEL_BASE_URL" ]` 判断，仓库变量为空时不注入 define / Gradle 参数，回落代码内默认公开地址，不会出现空 URL |
| 反查 APK 内字符串 | 两版均含主源 raw 地址 + 备源 `MemoRemind-Assets/releases/download/asr-model-v1/`，**旧 404 地址已不存在**；ABI 均为 `arm64-v8a` |
| 双远程 | `main` 与 `v1.2.3-rc3` 在 gitee / github 哈希对齐（0 0） |

决策：用户确认先采用现有「GitHub 公开仓库双源」方案，手机侧可用代理访问，
**暂不启用 NAS / Halo 国内第三源**，待 arm64 真机验证后再评估。
`Downloads/MemoRemind-ASR-assets.zip` 仅作为本地备用资产，不入库，需要时可一键搬到国内静态目录。
