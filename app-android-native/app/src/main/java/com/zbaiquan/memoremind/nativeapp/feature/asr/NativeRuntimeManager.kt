package com.zbaiquan.memoremind.nativeapp.feature.asr

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SherpaNativeLoader
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 端侧语音识别推理 Runtime 管理。
 *
 * release 包不内置 libonnxruntime.so / libsherpa-onnx-jni.so（合计 ~26MB，
 * 会让 APK 远超 12MB 目标）。首次使用语音识别时，从 AppConfig.ASR_MODEL_BASE_URL
 * （asr-model-v1 Release）下载这两个 .so 到 filesDir/native-libs/，
 * 并通过 [SherpaNativeLoader] 从绝对路径加载。
 *
 * 与 [AsrModelManager] 同属"首次使用后台下载"策略，下载源与模型文件一致。
 */
class NativeRuntimeManager(private val context: Context) {

    companion object {
        private const val TAG = "NativeRuntime"
        private const val SIZE_TOLERANCE = 0.02
    }

    val runtimeDir: File by lazy { File(context.filesDir, "native-libs") }

    /** 下载进度：null = 未在下载；0..1 = 下载中 */
    val downloadProgress = MutableStateFlow<Float?>(null)

    /** 最近一次失败原因（用于界面提示与问题定位）；成功或未开始下载时为 null */
    @Volatile
    var lastError: String? = null
        private set

    /** 串行化下载：避免重复点击/多个入口同时写同一批文件 */
    private val downloadMutex = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    init {
        // 告知加载器运行时 .so 存放目录：debug/release 都统一从 filesDir 绝对路径加载，
        // 保证两种构建的加载路径一致（debug 包内 jniLibs 仅用于本地拷贝，不参与加载）。
        SherpaNativeLoader.nativeLibDir = runtimeDir
    }

    fun isRuntimeReady(): Boolean {
        if (!runtimeDir.isDirectory) return false
        return AppConfig.ASR_RUNTIME_FILES.all { name ->
            val f = File(runtimeDir, name)
            val expected = AppConfig.ASR_RUNTIME_EXPECTED_SIZES[name] ?: return@all false
            f.isFile && sizeWithinTolerance(f.length(), expected) &&
                SherpaNativeLoader.isValidNativeLibrary(f)
        }
    }

    suspend fun ensureRuntime(): Boolean = withContext(Dispatchers.IO) {
        lastError = null
        if (isRuntimeReady()) return@withContext true
        if (!downloadMutex.tryLock()) {
            Log.w(TAG, "[ASR] 已有 runtime 下载任务进行中，忽略重复 ensureRuntime")
            return@withContext false
        }
        runtimeDir.mkdirs()
        val staged = mutableListOf<File>()
        val totalExpected = AppConfig.ASR_RUNTIME_FILES
            .mapNotNull { AppConfig.ASR_RUNTIME_EXPECTED_SIZES[it] }
            .sum()
            .coerceAtLeast(1L)
        var completedBytes = 0L
        try {
            downloadProgress.value = 0f
            for (name in AppConfig.ASR_RUNTIME_FILES) {
                val target = File(runtimeDir, name)
                val expected = AppConfig.ASR_RUNTIME_EXPECTED_SIZES[name] ?: 0L
                val sizeOk = target.isFile && sizeWithinTolerance(target.length(), expected) &&
                    SherpaNativeLoader.isValidNativeLibrary(target)
                if (!sizeOk) {
                    downloadFile(name, target, completedBytes, totalExpected, expected)
                    if (!SherpaNativeLoader.isValidNativeLibrary(target)) {
                        throw IOException("下载内容不是有效的原生库: $name")
                    }
                    staged += target
                }
                completedBytes += expected
                downloadProgress.value = (completedBytes.toFloat() / totalExpected).coerceIn(0f, 1f)
            }
            val ok = isRuntimeReady()
            if (!ok) {
                lastError = "推理库校验未通过（大小或 ELF 格式不符）"
                Log.e(TAG, "[ASR] $lastError")
                staged.forEach { it.delete() }
            }
            ok
        } catch (e: CancellationException) {
            // 页面退出导致协程取消：清理半成品，并把取消继续向上传播
            staged.forEach { it.delete() }
            throw e
        } catch (e: Throwable) {
            lastError = e.message ?: e.javaClass.simpleName
            Log.e(TAG, "[ASR] runtime 下载失败: $lastError", e)
            staged.forEach { it.delete() }
            false
        } finally {
            runtimeDir.listFiles()?.filter { it.extension == "tmp" }?.forEach { it.delete() }
            downloadProgress.value = null
            downloadMutex.unlock()
        }
    }

    private fun sizeWithinTolerance(actual: Long, expected: Long): Boolean {
        if (expected <= 0) return false
        return abs(actual - expected).toDouble() / expected <= SIZE_TOLERANCE
    }

    /**
     * 按 AppConfig.ASR_MODEL_BASE_URLS 顺序尝试下载，任一源成功即返回。
     * 每个源都做 HTTP 状态与文件大小双重校验，避免误把错误页（HTTP 200）写成 .so。
     */
    private fun downloadFile(
        name: String,
        target: File,
        baseBytes: Long,
        totalBytes: Long,
        expected: Long,
    ) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        var lastFailure: IOException? = null
        for (base in AppConfig.ASR_MODEL_BASE_URLS) {
            val url = base + name
            tmp.delete()
            try {
                Log.i(TAG, "[ASR] 开始下载 $name <- $url")
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.e(TAG, "[ASR] HTTP ${resp.code} 下载 $name 失败: $url")
                        throw IOException("HTTP ${resp.code}（$url）")
                    }
                    val body = resp.body ?: throw IOException("HTTP ${resp.code} 响应体为空: $name")
                    body.byteStream().use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var fileBytes = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                fileBytes += n
                                downloadProgress.value =
                                    ((baseBytes + fileBytes).toFloat() / totalBytes).coerceIn(0f, 1f)
                            }
                        }
                    }
                }
                if (expected > 0 && !sizeWithinTolerance(tmp.length(), expected)) {
                    throw IOException("下载内容大小异常 ${tmp.length()}/预期 $expected（$url）")
                }
                if (!tmp.renameTo(target)) {
                    target.delete() // 目标可能被置为只读，先删掉再复制
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                return
            } catch (e: IOException) {
                lastFailure = e
                Log.w(TAG, "[ASR] 下载源不可用，尝试下一个: $url -> ${e.message}")
            }
        }
        throw lastFailure ?: IOException("无可用下载源: $name")
    }
}
