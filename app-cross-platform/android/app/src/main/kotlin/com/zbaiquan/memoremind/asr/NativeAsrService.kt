package com.zbaiquan.memoremind.asr

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import io.flutter.plugin.common.MethodChannel
import java.io.File
import kotlin.concurrent.thread

/**
 * 原生端侧语音识别服务（路线1「共生方案」的核心下沉模块）。
 *
 * 职责：
 * 1. 麦克风音频采集（AudioRecord，16kHz 单声道 16-bit PCM）
 * 2. sherpa-onnx 流式 CTC 推理（OnlineRecognizer）
 * 3. 通过 MethodChannel 把识别结果实时回传给 Flutter 层
 *
 * 模型文件不内置 APK，由 Flutter 层在首次启动时下载到应用 filesDir/asr/ 目录，
 * 本服务只负责用这些路径构建识别器。APK 内仅保留 onnxruntime + sherpa-onnx 原生 Runtime。
 */
class NativeAsrService(
    private val context: Context,
    private val channel: MethodChannel,
) {
    companion object {
        private const val TAG = "NativeAsr"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private var recognizer: OnlineRecognizer? = null
    private var audioRecord: AudioRecord? = null
    private var recordingThread: Thread? = null

    @Volatile
    private var isListening = false

    /** 模型文件目录（由 Flutter 下载后传入） */
    private var modelDir: File? = null

    /** 是否已初始化识别器 */
    private var initialized = false

    /**
     * 检查模型文件是否已就绪。
     * Flutter 层在调用 start 前需确保模型已下载到 [modelDirPath]。
     */
    fun isModelReady(modelDirPath: String): Boolean {
        val dir = File(modelDirPath)
        if (!dir.isDirectory) return false
        // 流式 zipformer2 CTC 中文模型所需的三个文件
        return File(dir, "model.int8.onnx").exists() &&
            File(dir, "tokens.txt").exists() &&
            File(dir, "bbpe.model").exists()
    }

    /**
     * 初始化识别器。需在模型文件就绪后调用。
     * @return true 表示初始化成功
     */
    fun ensureAvailable(modelDirPath: String): Boolean {
        if (initialized && recognizer != null) return true
        if (!isModelReady(modelDirPath)) {
            Log.w(TAG, "模型文件未就绪: $modelDirPath")
            return false
        }
        modelDir = File(modelDirPath)
        return try {
            val modelConfig = OnlineModelConfig(
                zipformer2Ctc = OnlineZipformer2CtcModelConfig(
                    model = File(modelDir!!, "model.int8.onnx").absolutePath,
                ),
                tokens = File(modelDir!!, "tokens.txt").absolutePath,
                bpeVocab = File(modelDir!!, "bbpe.model").absolutePath,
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
            Log.i(TAG, "识别器初始化成功")
            true
        } catch (e: Exception) {
            Log.e(TAG, "识别器初始化失败", e)
            false
        }
    }

    /** 开始录音识别。识别结果通过 channel.invokeMethod("onResult", ...) 回传。 */
    fun start(modelDirPath: String): Boolean {
        if (isListening) {
            Log.w(TAG, "已在识别中，忽略重复 start")
            return false
        }
        if (!initialized) {
            val ok = ensureAvailable(modelDirPath)
            if (!ok) {
                Log.e(TAG, "识别器未就绪，无法开始")
                return false
            }
        }
        val rec = recognizer ?: return false
        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            CHANNEL_CONFIG,
            AUDIO_FORMAT,
            bufferSize * 2,
        )
        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord 初始化失败")
            audioRecord?.release()
            audioRecord = null
            return false
        }
        isListening = true
        audioRecord?.startRecording()
        recordingThread = thread(true) { processSamples(rec) }
        Log.i(TAG, "开始录音识别")
        return true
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
        Log.i(TAG, "停止识别")
    }

    /** 取消识别（同 stop，当前实现语义一致）。 */
    fun cancel() = stop()

    /** 释放识别器（一般在应用退出时调用）。 */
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
                    channel.invokeMethod(
                        "onResult",
                        mapOf("text" to text, "isFinal" to false),
                    )
                }
                if (rec.isEndpoint(stream)) {
                    val finalText = rec.getResult(stream).text
                    if (finalText.isNotEmpty()) {
                        channel.invokeMethod(
                            "onResult",
                            mapOf("text" to finalText, "isFinal" to true),
                        )
                    }
                    rec.reset(stream)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "识别循环异常", e)
        } finally {
            stream.release()
        }
    }
}
