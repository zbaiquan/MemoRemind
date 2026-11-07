package com.zbaiquan.memoremind.nativeapp.feature.asr

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
import com.k2fsa.sherpa.onnx.SherpaNativeLoader
import java.io.File
import kotlin.concurrent.thread

/**
 * 端侧离线语音识别服务（sherpa-onnx 流式 CTC，移植自 app-cross-platform 的同名实现，
 * 去掉 MethodChannel，改为构造传回调并切主线程）。
 *
 * 职责：
 * 1. 麦克风音频采集（AudioRecord，16kHz 单声道 16-bit PCM）
 * 2. sherpa-onnx 流式 CTC 推理（OnlineRecognizer）
 * 3. 识别结果/错误通过回调实时回传（主线程）
 *
 * 模型文件由 [AsrModelManager] 管理（filesDir/asr-model/）。
 * 录音权限（RECORD_AUDIO）由调用方申请，本类构造 AudioRecord 前做检查并兜底 SecurityException。
 */
class NativeAsrService(
    private val context: Context,
    private val modelManager: AsrModelManager,
    private val runtimeManager: NativeRuntimeManager,
    private val onResult: (text: String, isFinal: Boolean) -> Unit,
    private val onError: (String) -> Unit,
) {
    companion object {
        private const val TAG = "NativeAsr"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private var recognizer: OnlineRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null

    @Volatile
    private var isListening = false

    /** 是否已初始化识别器 */
    @Volatile
    private var initialized = false

    /** 模型与推理 runtime 是否均已就绪 */
    fun isReady(): Boolean = runtimeManager.isRuntimeReady() && modelManager.isModelReady()

    private fun postResult(text: String, isFinal: Boolean) {
        mainHandler.post { onResult(text, isFinal) }
    }

    private fun postError(message: String) {
        mainHandler.post { onError(message) }
    }

    /**
     * 初始化识别器（幂等）。需在模型文件就绪后调用。
     * @return null 表示初始化成功；否则返回给用户看的错误文案
     */
    private fun ensureAvailable(): String? {
        if (initialized && recognizer != null) return null
        if (!runtimeManager.isRuntimeReady()) {
            Log.w(TAG, "推理 runtime 未就绪: ${runtimeManager.runtimeDir.absolutePath}")
            return "语音识别组件未就绪，请重试"
        }
        if (!modelManager.isModelReady()) {
            Log.w(TAG, "模型文件未就绪: ${modelManager.modelDir.absolutePath}")
            return "语音识别模型未就绪，请重试"
        }
        // 先显式加载 .so 并检查结果；未成功前绝不触碰 OnlineRecognizer 类，
        // 避免类初始化抛出 Error（会导致进程被杀）且该类永久不可用。
        if (!SherpaNativeLoader.load()) {
            return SherpaNativeLoader.lastError ?: "语音识别组件加载失败，请重试"
        }
        val dir = modelManager.modelDir
        return try {
            val modelConfig = OnlineModelConfig(
                zipformer2Ctc = OnlineZipformer2CtcModelConfig(
                    model = File(dir, "model.int8.onnx").absolutePath,
                ),
                tokens = File(dir, "tokens.txt").absolutePath,
                bpeVocab = File(dir, "bbpe.model").absolutePath,
                numThreads = 1,
                debug = false,
                provider = "cpu",
            )
            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = modelConfig,
                endpointConfig = EndpointConfig(
                    rule1 = EndpointRule(false, 2.4f, 0.0f),
                    rule2 = EndpointRule(true, 1.2f, 0.0f),
                    rule3 = EndpointRule(false, 0.0f, 20.0f),
                ),
                enableEndpoint = true,
            )
            recognizer = OnlineRecognizer(assetManager = null, config = config)
            initialized = true
            null
        } catch (e: Throwable) {
            Log.e(TAG, "识别器初始化失败", e)
            "语音识别初始化失败：${e.message ?: e.javaClass.simpleName}"
        }
    }

    /**
     * 开始录音识别。识别器初始化（System.load + 加载 26MB 模型，耗时数秒）与
     * 录音采集均在本方法创建的后台线程执行，避免主线程 ANR；
     * 结果/错误经 postResult/postError 回主线程。
     */
    fun start(): Boolean {
        if (isListening) {
            Log.w(TAG, "已在识别中，忽略重复 start")
            return false
        }
        // 权限检查留在调用线程（毫秒级）
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "缺少录音权限")
            postError("缺少录音权限")
            return false
        }
        isListening = true
        recordingThread = thread(name = "asr-worker") {
            try {
                startRecordingInternal()
            } catch (e: Throwable) {
                // 必须捕获 Throwable：JNI 加载失败抛的是 UnsatisfiedLinkError 等 Error，
                // catch(Exception) 漏网会让未捕获异常直接杀死进程（表现为闪退到桌面）。
                isListening = false
                Log.e(TAG, "识别线程异常", e)
                postError("识别过程出错: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        return true
    }

    /** 后台线程执行：初始化识别器 → 启动录音 → 进入识别循环 */
    private fun startRecordingInternal() {
        val initError = ensureAvailable()
        if (initError != null) {
            isListening = false
            postError(initError)
            return
        }
        if (!isListening) return // 初始化期间用户已点停止
        val rec = recognizer ?: run {
            isListening = false
            return
        }
        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize * 2,
            )
        } catch (e: SecurityException) {
            Log.e(TAG, "AudioRecord 构造被拒绝（权限）", e)
            isListening = false
            postError("缺少录音权限")
            return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord 初始化失败")
            record.release()
            isListening = false
            postError("无法初始化麦克风")
            return
        }
        audioRecord = record
        if (!isListening) { // stop 已被调用
            record.release()
            audioRecord = null
            return
        }
        try {
            record.startRecording()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "startRecording 失败", e)
            record.release()
            audioRecord = null
            isListening = false
            postError("无法开始录音")
            return
        }
        processSamples(rec)
    }

    /** 停止识别，释放音频资源（保留识别器供下次复用）。 */
    fun stop() {
        if (!isListening) return
        isListening = false
        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord.stop 异常", e)
        }
        audioRecord?.release()
        audioRecord = null
        recordingThread = null
    }

    /** 释放识别器（一般在不再使用时调用）。 */
    fun release() {
        stop()
        recognizer?.release()
        recognizer = null
        initialized = false
    }

    private fun processSamples(rec: OnlineRecognizer) {
        val stream: OnlineStream = rec.createStream()
        // 每 100ms 喂一次音频
        val bufferSize = (0.1 * SAMPLE_RATE).toInt()
        val buffer = ShortArray(bufferSize)
        try {
            while (isListening) {
                val ret = audioRecord?.read(buffer, 0, buffer.size) ?: 0
                if (ret <= 0) continue
                val samples = FloatArray(ret) { buffer[it] / 32768.0f }
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (rec.isReady(stream)) {
                    rec.decode(stream)
                }
                val text = rec.getResult(stream).text
                if (text.isNotEmpty()) {
                    // 中间结果（非最终）：isFinal=false
                    postResult(text, false)
                }
                if (rec.isEndpoint(stream)) {
                    val finalText = rec.getResult(stream).text
                    if (finalText.isNotEmpty()) {
                        postResult(finalText, true)
                    }
                    rec.reset(stream)
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "识别循环异常", e)
            postError("识别过程出错: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            stream.release()
        }
    }
}
