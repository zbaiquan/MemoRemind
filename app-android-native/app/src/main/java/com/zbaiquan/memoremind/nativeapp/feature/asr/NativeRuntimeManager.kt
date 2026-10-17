package com.zbaiquan.memoremind.nativeapp.feature.asr

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.SherpaNativeLoader
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    init {
        // 告知加载器运行时 .so 存放目录（release 场景；debug 包 nativeLibDir 保持 null
        // 走 System.loadLibrary 加载 APK 内打包的 jniLibs）。
        SherpaNativeLoader.nativeLibDir = runtimeDir
    }

    fun isRuntimeReady(): Boolean {
        if (!runtimeDir.isDirectory) return false
        return AppConfig.ASR_RUNTIME_FILES.all { name ->
            val f = File(runtimeDir, name)
            val expected = AppConfig.ASR_RUNTIME_EXPECTED_SIZES[name] ?: return@all false
            f.isFile && sizeWithinTolerance(f.length(), expected)
        }
    }

    suspend fun ensureRuntime(): Boolean = withContext(Dispatchers.IO) {
        if (isRuntimeReady()) return@withContext true
        if (downloadProgress.value != null) {
            Log.w(TAG, "已有下载任务进行中，忽略重复 ensureRuntime")
            return@withContext false
        }
        runtimeDir.mkdirs()
        downloadProgress.value = 0f
        val staged = mutableListOf<File>()
        val totalExpected = AppConfig.ASR_RUNTIME_FILES
            .mapNotNull { AppConfig.ASR_RUNTIME_EXPECTED_SIZES[it] }
            .sum()
            .coerceAtLeast(1L)
        var completedBytes = 0L
        try {
            for (name in AppConfig.ASR_RUNTIME_FILES) {
                val target = File(runtimeDir, name)
                val expected = AppConfig.ASR_RUNTIME_EXPECTED_SIZES[name] ?: 0L
                val sizeOk = target.isFile && sizeWithinTolerance(target.length(), expected)
                if (!sizeOk) {
                    downloadFile(name, target, completedBytes, totalExpected)
                    staged += target
                }
                completedBytes += expected
                downloadProgress.value = (completedBytes.toFloat() / totalExpected).coerceIn(0f, 1f)
            }
            val ok = isRuntimeReady()
            if (!ok) {
                Log.e(TAG, "下载完成但 runtime 校验未通过")
                staged.forEach { it.delete() }
            }
            ok
        } catch (e: Exception) {
            Log.e(TAG, "runtime 下载失败", e)
            staged.forEach { it.delete() }
            false
        } finally {
            runtimeDir.listFiles()?.filter { it.extension == "tmp" }?.forEach { it.delete() }
            downloadProgress.value = null
        }
    }

    private fun sizeWithinTolerance(actual: Long, expected: Long): Boolean {
        if (expected <= 0) return false
        return abs(actual - expected).toDouble() / expected <= SIZE_TOLERANCE
    }

    private fun downloadFile(name: String, target: File, baseBytes: Long, totalBytes: Long) {
        val url = AppConfig.ASR_MODEL_BASE_URL + name
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.delete()
        Log.i(TAG, "下载 runtime: $url")
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code} 下载 $name 失败")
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
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
