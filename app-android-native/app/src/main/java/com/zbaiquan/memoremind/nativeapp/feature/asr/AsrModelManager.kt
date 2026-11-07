package com.zbaiquan.memoremind.nativeapp.feature.asr

import android.content.Context
import android.util.Log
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
 * 端侧语音识别模型管理。
 *
 * 模型（流式 zipformer2 CTC 中文小模型，约 27MB）不内置 APK，
 * 首次使用时从 AppConfig.ASR_MODEL_BASE_URL（GitHub Release）后台下载到
 * filesDir/asr-model/（file_paths.xml 已配置 files-path asr-model）。
 */
class AsrModelManager(private val context: Context) {

    companion object {
        private const val TAG = "AsrModelManager"

        /** 文件大小校验容差：与预期值偏差 ≤2% 视为有效 */
        private const val SIZE_TOLERANCE = 0.02
    }

    /** 模型文件目录 */
    val modelDir: File by lazy { File(context.filesDir, "asr-model") }

    /** 下载进度：null = 未在下载；0..1 = 下载中 */
    val downloadProgress = MutableStateFlow<Float?>(null)

    /** 串行化下载：避免重复点击/多个入口同时写同一批文件 */
    private val downloadMutex = Mutex()

    // GitHub Release 下载较慢，读取超时放宽到 300s
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    /** 三个模型文件齐备且大小与预期值偏差 ≤2% 才视为就绪 */
    fun isModelReady(): Boolean {
        if (!modelDir.isDirectory) return false
        return AppConfig.ASR_MODEL_FILES.all { name ->
            val f = File(modelDir, name)
            val expected = AppConfig.ASR_MODEL_EXPECTED_SIZES[name] ?: return@all false
            f.isFile && sizeWithinTolerance(f.length(), expected)
        }
    }

    /**
     * 确保模型就绪：已就绪直接返回 true；否则逐个下载缺失/损坏的文件。
     * 先写 .tmp 再原子重命名；任一文件失败则清理本次半成品并返回 false。
     */
    suspend fun ensureModel(): Boolean = withContext(Dispatchers.IO) {
        if (isModelReady()) return@withContext true
        if (!downloadMutex.tryLock()) {
            Log.w(TAG, "已有下载任务进行中，忽略重复 ensureModel")
            return@withContext false
        }
        modelDir.mkdirs()
        val staged = mutableListOf<File>()
        val totalExpected = AppConfig.ASR_MODEL_FILES
            .mapNotNull { AppConfig.ASR_MODEL_EXPECTED_SIZES[it] }
            .sum()
            .coerceAtLeast(1L)
        var completedBytes = 0L
        try {
            downloadProgress.value = 0f
            for (name in AppConfig.ASR_MODEL_FILES) {
                val target = File(modelDir, name)
                val expected = AppConfig.ASR_MODEL_EXPECTED_SIZES[name] ?: 0L
                val sizeOk = target.isFile && sizeWithinTolerance(target.length(), expected)
                if (!sizeOk) {
                    downloadFile(name, target, completedBytes, totalExpected)
                    staged += target
                }
                completedBytes += expected
                downloadProgress.value = (completedBytes.toFloat() / totalExpected).coerceIn(0f, 1f)
            }
            val ok = isModelReady()
            if (!ok) {
                Log.e(TAG, "下载完成但模型校验未通过")
                staged.forEach { it.delete() }
            }
            ok
        } catch (e: CancellationException) {
            // 页面退出导致协程取消：清理半成品，并把取消继续向上传播
            staged.forEach { it.delete() }
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "模型下载失败", e)
            staged.forEach { it.delete() }
            false
        } finally {
            // 清掉残留的 .tmp 半成品
            modelDir.listFiles()?.filter { it.extension == "tmp" }?.forEach { it.delete() }
            downloadProgress.value = null
            downloadMutex.unlock()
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
