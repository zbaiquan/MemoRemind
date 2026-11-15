package com.zbaiquan.memoremind.nativeapp.feature.asr

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.zbaiquan.memoremind.nativeapp.core.prefs.AppPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 语音识别引擎统一抽象：端侧离线（sherpa-onnx）或系统识别服务 */
interface SpeechEngine {

    /** 引擎当前是否可用（端侧 = runtime+模型已就绪；系统 = ROM 提供识别服务） */
    val isAvailable: Boolean

    /** 识别结果回调：(text, isFinal)，主线程 */
    var onResult: ((String, Boolean) -> Unit)?

    /** 错误回调（中文提示），主线程 */
    var onError: ((String) -> Unit)?

    /**
     * 首次使用前调用：下载运行时所需资源（端侧 = onnxruntime/jni + 模型文件；系统 = 无操作）。
     * @return true 表示已就绪
     */
    suspend fun ensureReady(): Boolean = isAvailable

    fun start()
    fun stop()
    fun release()
}

/** 端侧离线引擎：包装 NativeAsrService（sherpa-onnx 流式识别） */
class NativeSpeechEngine(
    context: Context,
    // 需在 isAvailable getter 中访问，因此必须声明为属性（构造参数在 getter 中不可见）
    private val modelManager: AsrModelManager,
    private val runtimeManager: NativeRuntimeManager,
) : SpeechEngine {

    override val isAvailable: Boolean
        get() = runtimeManager.isRuntimeReady() && modelManager.isModelReady()

    override var onResult: ((String, Boolean) -> Unit)? = null
    override var onError: ((String) -> Unit)? = null

    private val service = NativeAsrService(
        context = context.applicationContext,
        modelManager = modelManager,
        runtimeManager = runtimeManager,
        onResult = { text, isFinal -> onResult?.invoke(text, isFinal) },
        onError = { msg -> onError?.invoke(msg) },
    )

    override suspend fun ensureReady(): Boolean {
        // 短路：推理库下载失败时不再继续下载 26MB 模型，且失败原因保持单一清晰
        if (!runtimeManager.ensureRuntime()) return false
        return modelManager.ensureModel()
    }

    override fun start() {
        service.start()
    }

    override fun stop() = service.stop()

    override fun release() = service.release()
}

/**
 * 系统识别引擎：android.speech.SpeechRecognizer。
 * 依赖 ROM 自带语音识别服务（部分国行 ROM 无此服务，isAvailable 为 false）。
 * SpeechRecognizer 全部调用必须在主线程，统一经 mainHandler 调度。
 */
class SystemSpeechEngine(context: Context) : SpeechEngine {

    companion object {
        private const val TAG = "SystemSpeechEngine"
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    override val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(appContext)

    override var onResult: ((String, Boolean) -> Unit)? = null
    override var onError: ((String) -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null

    @Synchronized
    override fun start() {
        mainHandler.post { startInternal() }
    }

    @Synchronized
    override fun stop() {
        val rec = recognizer ?: return
        recognizer = null
        mainHandler.post {
            try {
                rec.stopListening()
            } catch (e: Exception) {
                Log.w(TAG, "stopListening 异常", e)
            }
            rec.destroy()
        }
    }

    override fun release() = stop()

    private fun startInternal() {
        if (recognizer != null) {
            Log.w(TAG, "已在识别中，忽略重复 start")
            return
        }
        if (!isAvailable) {
            onError?.invoke("当前系统无可用语音识别服务，可切换端侧离线识别")
            return
        }
        val rec = try {
            SpeechRecognizer.createSpeechRecognizer(appContext)
        } catch (e: Exception) {
            Log.e(TAG, "创建 SpeechRecognizer 失败", e)
            onError?.invoke("无法创建系统语音识别")
            return
        }
        rec.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onError(error: Int) {
                recognizer = null
                onError?.invoke(mapError(error))
            }

            override fun onResults(results: Bundle?) {
                recognizer = null
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (text.isNotEmpty()) onResult?.invoke(text, true)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    .orEmpty()
                if (text.isNotEmpty()) onResult?.invoke(text, false)
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        try {
            rec.startListening(intent)
            recognizer = rec
        } catch (e: Exception) {
            Log.e(TAG, "startListening 失败", e)
            rec.destroy()
            onError?.invoke("无法启动系统语音识别")
        }
    }

    private fun mapError(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "录音出错，请重试"
        SpeechRecognizer.ERROR_CLIENT -> "系统语音识别不可用（当前 ROM 可能无语音服务），可切换端侧离线识别"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "缺少录音权限"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        -> "网络异常，系统识别暂不可用"
        SpeechRecognizer.ERROR_NO_MATCH -> "未识别到内容"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "系统识别服务忙，请稍后重试"
        SpeechRecognizer.ERROR_SERVER -> "识别服务出错"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "未检测到语音输入"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
        -> "系统识别不支持中文"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "识别请求过于频繁，请稍后再试"
        else -> "系统识别错误（错误码 $error）"
    }
}

/**
 * 按用户偏好创建语音识别引擎（native = 端侧离线 / system = 系统识别）。
 *
 * DataStore 读取是 Flow 无法同步取值，方案：首次 create 时用传入的 appScope
 * 订阅 speechEngineFlow 并持续更新 [currentEngine]（默认 "native"），
 * create 按当前快照返回。native 引擎即使模型未就绪也照常返回
 * NativeSpeechEngine——由 UI 层先触发模型下载（AsrModelManager.ensureModel）。
 */
object SpeechEngineFactory {

    private const val ENGINE_NATIVE = "native"
    private const val ENGINE_SYSTEM = "system"

    @Volatile
    private var currentEngine: String = ENGINE_NATIVE

    @Volatile
    private var collectJob: Job? = null

    fun create(
        context: Context,
        prefs: AppPrefs,
        modelManager: AsrModelManager,
        runtimeManager: NativeRuntimeManager,
        scope: CoroutineScope,
    ): SpeechEngine {
        if (collectJob == null) {
            synchronized(this) {
                if (collectJob == null) {
                    collectJob = scope.launch {
                        prefs.speechEngineFlow.collect { currentEngine = it }
                    }
                }
            }
        }
        return when (currentEngine) {
            ENGINE_SYSTEM -> SystemSpeechEngine(context)
            else -> NativeSpeechEngine(context, modelManager, runtimeManager)
        }
    }
}
