package com.zbaiquan.memoremind.nativeapp.core.config

import com.zbaiquan.memoremind.nativeapp.BuildConfig

/** 全局常量与构建期配置（对齐 app-cross-platform 的 AppConfig） */
object AppConfig {
    const val APP_NAME = "MemoRemind"

    /** 默认后端地址：自建服务，首次启动预填占位符，用户需在登录页/设置页修改为实际地址 */
    const val DEFAULT_BASE_URL = "http://<服务器IP>:8066"

    const val CONNECT_TIMEOUT_MS = 15_000L

    /** AI 语义解析可能耗时较长，读取超时需放宽 */
    const val RECEIVE_TIMEOUT_MS = 120_000L

    const val REMINDER_PAGE_SIZE = 20
    const val TIMELINE_PAGE_SIZE = 50

    // ---- 应用内更新（GitHub Release，公开信息，非敏感）----
    /** 构建期通过 -PgithubOwner / GITHUB_OWNER 注入，默认占位符 */
    const val UPDATE_GITHUB_OWNER = BuildConfig.GITHUB_OWNER
    const val UPDATE_GITHUB_REPO = "MemoRemind"
    const val UPDATE_CHECK_TIMEOUT_MS = 15_000L
    const val UPDATE_POLICY_PATH = "/api/app/version"
    const val UPDATE_POLICY_TIMEOUT_MS = 4_000L
    const val AUTO_UPDATE_CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

    /** 原生版 APK 资产前缀与校验文件（与 Flutter 版 app-flutter-/SHA256SUMS-flutter.txt 区分） */
    const val NATIVE_ASSET_PREFIX = "app-native-"
    const val NATIVE_SHA_FILE = "SHA256SUMS-native.txt"

    // ---- 端侧语音识别模型（模型不内置 APK，首次使用后台下载）----
    // 构建期可用 -PasrModelBaseUrl=<可匿名访问的地址>/ 覆盖，避免仓库私有 / 资产未部署时
    // 必须改代码重发版；具体说明见 docs/asr-model-download-fix-2026-11-15.md
    val ASR_MODEL_BASE_URL: String = BuildConfig.ASR_MODEL_BASE_URL

    /** 备用源：同一公开资产仓库的 Release 资产，主源不可达时自动回退（构建期注入） */
    private val ASR_MODEL_FALLBACK_BASE_URL: String = BuildConfig.ASR_MODEL_FALLBACK_BASE_URL

    /** 按序尝试的下载源；去重避免构建期覆盖成同一地址时重复请求 */
    val ASR_MODEL_BASE_URLS: List<String> =
        listOf(ASR_MODEL_BASE_URL, ASR_MODEL_FALLBACK_BASE_URL).distinct()

    val ASR_MODEL_FILES = listOf("model.int8.onnx", "tokens.txt", "bbpe.model")
    /** 模型文件预期大小（字节），±2% 校验。实测自
     *  sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01（见 docs 说明）。 */
    val ASR_MODEL_EXPECTED_SIZES = mapOf(
        "model.int8.onnx" to 26_342_340L,
        "tokens.txt" to 13_366L,
        "bbpe.model" to 255_180L,
    )

    // ---- 端侧语音识别推理 Runtime（onnxruntime + sherpa-jni）----
    // release 包不内置这两个 .so（合计 ~26MB，会让 APK 超 12MB），首次使用语音识别时
    // 从同一个 asr-model-v1 Release 下载到 filesDir/native-libs/。
    // sherpa-onnx 1.13.8 arm64-v8a 提取（jni.so NEEDED 仅含 onnxruntime，无 c-api/cxx-api）。
    val ASR_RUNTIME_FILES = listOf("libonnxruntime.so", "libsherpa-onnx-jni.so")
    val ASR_RUNTIME_EXPECTED_SIZES = mapOf(
        "libonnxruntime.so" to 22_249_552L,
        "libsherpa-onnx-jni.so" to 4_771_760L,
    )
}
