# 原生版真机闪退排查记录（rc9/rc10 → rc11 修复）

> 2026-10-17，一加 PKG110（ColorOS，Android 16）真机，adb logcat 抓取确诊。

## 崩溃一：提交创建必崩（已修复）

**现象**：语音识别/手动添加后，确认页点「创建」，App 必闪退，记录未创建。

**logcat 确诊**：

```
java.lang.IllegalArgumentException: Parameter type must not include a type variable
or wildcard: java.util.Map<java.lang.String, ?> (parameter #1)
    for method ApiService.createRemindersBatch
```

**根因**：Kotlin 把可空泛型实参 `Map<String, Any?>` 编译为 Java 通配符
`Map<String, ? extends Object>`；Retrofit 对 `@Body` 参数做校验，禁止通配符/
类型变量，方法首次被调用即抛异常。返回值位置的 `Any?` 不受影响，因此登录、
列表等接口正常，仅 `createRemindersBatch`/`createTimelineBatch` 两处中招。

**修复**：参数类型改为 `Map<String, @JvmSuppressWildcards Any?>`，抑制通配符。
另在 InputViewModel 的 parse/submit 增加非 ApiException 的兜底 catch，
未知异常转为界面提示而非闪退。

## 崩溃二：首次点语音按钮闪退/无响应（已修复）

**现象**：rc9 下载模型后点语音必崩；rc10 偶发，多次重试才成功。crash 缓冲
中无对应记录（ANR 不进 crash buffer）。

**根因**：`NativeAsrService.start()` 在主线程执行 `ensureAvailable()`——
含 `System.load`（22MB so）与构造 `OnlineRecognizer`（加载 26MB 模型，数秒），
主线程阻塞超阈值触发 ANR，ColorOS 直接杀进程，用户感知为「闪退」。
模型已就绪时初始化较快，因此 rc10 时偶发成功。

**修复**：初始化 + AudioRecord 构造/启动 + 识别循环全部移入后台
`asr-worker` 线程，结果/错误经主线程 Handler 回调；启动与停止的竞态
通过 `isListening` volatile 检查点防护。

## 待观测：一例主线程 NullPointerException

15:24 前后 crash buffer 记录 13 次同栈 `NullPointerException`（Compose
重组路径，全为 R8 混淆名），与上述 IAE 非同一异常。rc10 的 mapping.txt
未随构建产物保存，无法反解。rc11 起 CI 上传 `mapping-native-<tag>.txt`，
若复现可用其还原栈定位。

## 其他改进（rc11）

- 识别中按钮旁显示「聆听中，说完点停止」文字（原仅红色停止图标）
- 应用内更新下载文件名带版本号：`MemoRemind-native-<version>.apk`
- CI：native APK 资产名带版本号 `app-native-android-arm64-<tag>.apk`
  （UpdateManager 按 `app-native-` 前缀匹配，兼容已装 rc10 的更新检测），
  并上传 R8 mapping
