# Android 包体积优化双方案对比与 CI 设计

> 背景：项目自用，暂无外部用户。Flutter 跨平台项目，已开启 R8 混淆，仅构建 arm64-v8a，
> 当前带本地 ASR 模型打包后约 111MB。目标：把 ASR 模型移出 APK、压低基线体积，
> 并评估原生 Android 并行版本的可行性。

---

## 一、方案对比

### 方案 1：共生方案（优先，已实施）

保留 Flutter 全部 UI、业务逻辑、接口调用、自动更新逻辑不变，仅将**本地语音识别（ASR）核心能力下沉为 Android 原生插件**。

| 维度 | 说明 |
|---|---|
| **改动范围** | 仅 ASR 模块：音频采集 + 推理下沉到 Kotlin 原生层；Flutter 通过 MethodChannel 调用 |
| **Runtime 归属** | onnxruntime + sherpa-onnx 原生 .so 仍由 `sherpa_onnx` Flutter 包提供（APK 内只保留 Runtime） |
| **模型处理** | 模型不内置 APK，App 首次启动后台下载到应用私有目录（`filesDir/asr-model/`） |
| **打包策略** | `abiFilters += arm64-v8a`；后续需多架构时只改这一行 |
| **开发成本** | 低：复用现有 Flutter 业务代码，只新增 ~300 行 Kotlin + Dart |
| **包体积预期** | 模型 26MB 移出后，APK 约 **85MB**（Runtime ~50MB + Flutter 引擎 ~10MB + 业务代码） |
| **维护成本** | 低：一套代码库，ASR 升级只改原生层 |
| **优点** | 改动最小、风险低、保留跨平台能力、可立即上线 |
| **缺点** | Runtime 仍占 ~50MB（onnxruntime 较大），极限压缩需换更轻的推理框架 |

**已落地的代码**：
- 原生 ASR 服务：`android/app/src/main/kotlin/com/zbaiquan/memoremind/asr/NativeAsrService.kt`
- Dart 入口：`lib/features/asr/native_asr_service.dart`
- 模型下载：`lib/features/asr/asr_model_manager.dart`
- MethodChannel 注册：`MainActivity.kt`

---

### 方案 2：并行原生安卓版本（备选，未实施）

新建独立 Kotlin 原生 Android 工程，复用后端接口，对齐 Flutter 版全部功能。

| 维度 | 说明 |
|---|---|
| **改动范围** | 全新工程，需用 Kotlin/Compose 重写全部 UI 与业务 |
| **Runtime 归属** | 直接引入 sherpa-onnx Android AAR，可精细控制 ABI 与 .so 裁剪 |
| **模型处理** | 同方案 1，首次启动下载 |
| **打包策略** | 可按需构建 armeabi-v7a / arm64-v8a / x86_64 多架构包（splits） |
| **开发成本** | 高：需重写登录、提醒、时间线、AI 解析、设置等全部页面 |
| **包体积预期** | 无 Flutter 引擎开销，预估 **60-70MB**（Runtime ~50MB + 原生 UI） |
| **维护成本** | 高：两套代码库，功能需双端同步 |
| **优点** | 体积更小、原生性能更好、无 Flutter 引擎开销 |
| **缺点** | 开发周期长、维护成本翻倍、与 Flutter 版功能易出现差异 |

---

### 对比总结

| 对比项 | 方案1 共生 | 方案2 原生并行 |
|---|---|---|
| 开发成本 | 低（1-2 天） | 高（2-4 周） |
| 预期 APK 体积 | ~85MB | ~60-70MB |
| 维护成本 | 低 | 高（双端同步） |
| 风险 | 低 | 中（重写易出 bug） |
| 跨平台 | 保留 | 仅 Android |

**结论**：现阶段首选方案 1，以最小代价拿下 26MB 模型的体积收益；方案 2 作为长期备选，
待有外部用户、对体积有极致要求时再启动。

---

## 二、CI 双工程并行构建

工作流：`.github/workflows/build-android-release.yml`

### 三个 Job 并行/串行结构

```
build-flutter ──┐
                ├──> release（统一上传到同一个 GitHub Release）
build-native ───┘
```

| Job | 触发条件 | 产物命名 |
|---|---|---|
| `build-flutter` | tag 推送 `v*` 或手动触发 | `app-flutter-arm64.apk` |
| `build-native` | `app-android-native/` 目录存在 build.gradle 时 | `app-native-android-arm64.apk` |
| `release` | 依赖 build-flutter | 创建 Release，上传两个 APK + SHA256 + mapping + 符号表 |

### 配置开关

- **多架构扩展**：只需修改 `android/app/build.gradle.kts` 的 `abiFilters`，例如：
  ```kotlin
  ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
  ```
  CI 构建命令同步加 `--target-platform android-arm64,android-arm,android-x64`。
- **跳过原生构建**：手动触发时把 `build_native` 设为 `false`，或确保 `app-android-native/` 目录下无 `build.gradle`。

### 同签名双 App 共存风险评估

| 风险点 | 是否冲突 | 规避方案 |
|---|---|---|
| 包名相同 → 覆盖安装 | ✅ 会冲突 | 原生版必须用不同 `applicationId`，如 `com.zbaiquan.memoremind.native` |
| 同一签名 | ❌ 不冲突 | 同签名不同包名可共存安装，互不覆盖 |
| versionCode 冲突 | ❌ 不冲突 | 不同包名的 App 各自独立的 versionCode 体系 |
| 应用商店冲突 | ❌ 不冲突 | 不同包名视为两个独立应用 |
| 自动更新冲突 | ⚠️ 需区分 | 两套 App 各自检查对应名称的 APK（见下） |

**核心结论**：只要 `applicationId` 不同，同签名的两个 App 可共存、可同时安装、不会互相覆盖。

---

## 三、Gradle 瘦身配置（已落地）

`android/app/build.gradle.kts` 关键配置：

```kotlin
defaultConfig {
    // 仅保留中文+英文资源
    resourceConfigurations += listOf("zh", "en")
    // 仅 arm64-v8a，剔除 v7a/x86 的原生库
    ndk { abiFilters += listOf("arm64-v8a") }
}
buildTypes {
    release {
        isMinifyEnabled = true       // R8 代码收缩/混淆
        isShrinkResources = true     // 无用资源剔除
    }
}
```

`gradle.properties`：
```properties
android.enableR8.fullMode=true   // R8 激进收缩
```

`proguard-rules.pro`：保留 sherpa-onnx JNI 类与插件平台通道类，防止 R8 误删。

### sherpa-onnx Kotlin API 与 JNI 库

`sherpa_onnx` Flutter 包仅提供 C API 原生库（`libsherpa-onnx-c-api.so` 等），
不包含 Java/Kotlin 绑定类与 `libsherpa-onnx-jni.so`。原生 ASR 服务
（`NativeAsrService.kt`）依赖 `com.k2fsa.sherpa.onnx.*` Kotlin 类，因此：

1. **Kotlin 源文件**：从 sherpa-onnx v1.13.8 仓库 `kotlin-api/` 目录复制以下文件到
   `android/app/src/main/kotlin/com/k2fsa/sherpa/onnx/`：
   - `OnlineRecognizer.kt`（含所有 data class 配置 + OnlineRecognizer 类）
   - `OnlineStream.kt`
   - `FeatureConfig.kt`
   - `QnnConfig.kt`
   - `HomophoneReplacerConfig.kt`

2. **JNI 库**：`libsherpa-onnx-jni.so` 由 `downloadSherpaOnnxJni` Gradle 任务在构建时
   从官方 Android 发布包（`sherpa-onnx-v1.13.8-android.tar.bz2`）自动下载到
   `app/src/main/jniLibs/arm64-v8a/`，不入库。该任务挂载在 `preBuild` 上，
   `flutter build apk` 时自动执行。

### 模型懒加载

模型文件（`model.int8.onnx` 26MB + `tokens.txt` + `bbpe.model`）从 `pubspec.yaml` 的 assets 中移除，
改为首次启动时通过 `AsrModelManager.downloadMissing()` 从 GitHub Release 下载到应用私有目录。
下载源配置在 `AppConfig.asrModelBaseUrl`。

---

## 四、自动更新模块改造建议

### 当前现状

Flutter 版自动更新逻辑（`lib/features/update/`）从 GitHub Release 检测更新并下载 `memoremind-<tag>-release.apk`。

### 双 App 场景改造点

1. **按包名匹配 APK 资产**：
   - Flutter 版（`com.zbaiquan.memoremind`）→ 下载 `app-flutter-arm64.apk`
   - 原生版（`com.zbaiquan.memoremind.native`）→ 下载 `app-native-android-arm64.apk`
   - 在 `UpdateService.fetchLatest()` 中根据当前 `packageInfo.packageName` 选择对应资产名。

2. **架构过滤**（当前仅 arm64，暂无需）：
   - 后续多架构时，Release 资产命名加入 ABI 后缀，如 `app-flutter-arm64.apk` / `app-flutter-armeabi-v7a.apk`，
   - 更新时根据 `Build.SUPPORTED_ABIS[0]` 匹配。

3. **互不干扰**：
   - 两个 App 各自独立的 `SharedPreferences` 存储「上次检查时间」，不会互相影响。
   - 安装时因包名不同，系统视为两个独立应用，OtaUpdate 不会覆盖对方。

### 改造示例（伪代码）

```dart
// UpdateService._pickApkAsset()
String _pickApkAsset(Release release, String packageName) {
  final isNative = packageName.contains('.native');
  final abiSuffix = 'arm64'; // 后续从 Build.SUPPORTED_ABIS 取
  final prefix = isNative ? 'app-native-android' : 'app-flutter';
  return release.assets.firstWhere(
    (a) => a.name == '${prefix}-${abiSuffix}.apk',
  ).browserDownloadUrl;
}
```

---

## 五、上线前 Checklist

- [x] 把 `models/asr/` 下 5 个资产（3 模型 + 2 runtime .so）发布到可匿名访问的地址
      —— 2026-11-15 rc3：独立公开仓库 `<OWNER>/MemoRemind-Assets`，
      raw 主源 + `asr-model-v1` Release 备源；主仓库保持 private，
      详见 `docs/asr-model-download-fix-2026-11-15.md` 第七节
- [x] 验证模型下载 URL 可匿名访问（5 个文件直连 HTTP 200，字节数与配置一致）
- [ ] 首次安装测试：语音按钮点击后触发模型下载 → 下载完成 → 识别可用（需 arm64 真机）
- [ ] 覆盖安装测试：旧版（模型内置）→ 新版（模型下载）数据兼容
- [ ] 确认 `sherpa_onnx` 包的原生 .so 仅 arm64（`unzip -l app-release.apk | grep .so`）

## 六、ASR 模型文件说明

当前使用的模型：`sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01`（中文流式 CTC int8 量化模型）。

### 模型文件清单

| 文件名 | 大小（实测字节） | 说明 |
|---|---|---|
| `model.int8.onnx` | 26,342,340 | ONNX 量化模型 |
| `tokens.txt` | 13,366 | 词表 |
| `bbpe.model` | 255,180 | BBPE 分词模型 |

> 上述实测值已同步写入 `app-cross-platform` 的 `asrModelExpectedSizes` 与
> `app-android-native` 的 `ASR_MODEL_EXPECTED_SIZES`，±2% 容差校验以此为准。

### 模型获取方式

模型文件已存放在仓库 `models/asr/` 目录（不入库，仅本地持有）。
如需重新获取，从 sherpa-onnx 官方 Release 下载：

```bash
wget https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01.tar.bz2
tar xjf sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01.tar.bz2
# 解压后将 model.int8.onnx / tokens.txt / bbpe.model 放到 models/asr/
```

模型主页：https://k2-fsa.github.io/sherpa/onnx/pretrained_models/online-ctc/zipformer-ctc-models.html

### 上传到 GitHub Release

App 首次启动从 `AppConfig.asrModelBaseUrl` 下载模型，该地址指向本仓库
GitHub Release 标签 `asr-model-v1`。需手动创建该 Release 并上传三个文件：

1. 访问 https://github.com/<OWNER>/MemoRemind/releases/new
2. Tag 填 `asr-model-v1`，标题随意
3. 上传 `models/asr/` 下的 `model.int8.onnx`、`tokens.txt`、`bbpe.model`
4. 发布 Release

> 注意：`asr-model-v1` 是独立于 App 版本号的模型版本标签，模型不更新时无需重复上传。
