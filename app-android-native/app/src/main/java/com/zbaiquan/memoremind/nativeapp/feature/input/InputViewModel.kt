package com.zbaiquan.memoremind.nativeapp.feature.input

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderDraft
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineDraft
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import com.zbaiquan.memoremind.nativeapp.feature.asr.SpeechEngine
import com.zbaiquan.memoremind.nativeapp.feature.asr.SpeechEngineFactory
import java.time.LocalDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** 录入流程共享 ViewModel（提醒 / 时间线双模式） */
class InputViewModel(app: Application, private val container: AppContainer) :
    AndroidViewModel(app) {

    enum class Mode { REMINDER, TIMELINE }

    companion object {
        private const val TAG = "InputViewModel"
    }

    private val _mode = MutableStateFlow(Mode.REMINDER)
    val mode = _mode.asStateFlow()

    private val _rawText = MutableStateFlow("")
    val rawText = _rawText.asStateFlow()

    private val _reminderDrafts = MutableStateFlow<List<ReminderDraft>>(emptyList())
    val reminderDrafts = _reminderDrafts.asStateFlow()

    private val _timelineDrafts = MutableStateFlow<List<TimelineDraft>>(emptyList())
    val timelineDrafts = _timelineDrafts.asStateFlow()

    private val _parsing = MutableStateFlow(false)
    val parsing = _parsing.asStateFlow()

    private val _submitting = MutableStateFlow(false)
    val submitting = _submitting.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    // ---- 语音识别 ----
    private val speechEngine: SpeechEngine by lazy {
        SpeechEngineFactory.create(
            context = app,
            prefs = container.appPrefs,
            modelManager = container.asrModelManager,
            runtimeManager = container.nativeRuntimeManager,
            scope = viewModelScope,
        )
    }

    /** 合并 runtime + model 下载进度：null = 未下载；0..1 = 下载中 */
    val asrDownloadProgress = combine(
        container.nativeRuntimeManager.downloadProgress,
        container.asrModelManager.downloadProgress,
    ) { rtProg, modelProg ->
        val rtTotal = AppConfig.ASR_RUNTIME_EXPECTED_SIZES.values.sum()
        val modelTotal = AppConfig.ASR_MODEL_EXPECTED_SIZES.values.sum()
        val grand = (rtTotal + modelTotal).coerceAtLeast(1L)
        when {
            rtProg != null -> (rtProg * rtTotal / grand).coerceIn(0f, 1f)
            modelProg != null -> (rtTotal.toFloat() / grand + modelProg * modelTotal / grand)
                .coerceIn(0f, 1f)
            else -> null
        }
    }

    private val _asrPreparing = MutableStateFlow(false)
    val asrPreparing = _asrPreparing.asStateFlow()

    private val _asrListening = MutableStateFlow(false)
    val asrListening = _asrListening.asStateFlow()

    private val _asrError = MutableStateFlow<String?>(null)
    val asrError = _asrError.asStateFlow()

    init {
        speechEngine.onResult = { text, isFinal ->
            if (isFinal) {
                val current = _rawText.value
                _rawText.value = if (current.isBlank()) text else "$current$text"
                stopVoiceInput()
            } else {
                // 中间结果暂存，不写入输入框（避免与用户输入冲突）
            }
        }
        speechEngine.onError = { msg ->
            _asrError.value = msg
            _asrListening.value = false
        }
    }

    fun consumeAsrError() {
        _asrError.value = null
    }

    /** 切换语音输入：未在识别则开始（先 ensureReady 下载），正在识别则停止 */
    fun toggleVoiceInput() {
        if (_asrListening.value) {
            stopVoiceInput()
            return
        }
        if (_asrPreparing.value) return
        viewModelScope.launch {
            _asrPreparing.value = true
            try {
                val ready = speechEngine.ensureReady()
                if (!ready) {
                    // 展示真实失败原因（HTTP 状态码 / 校验失败），不要一律误导为"检查网络"
                    val detail = container.nativeRuntimeManager.lastError
                        ?: container.asrModelManager.lastError
                        ?: "资源未就绪"
                    Log.e(TAG, "[ASR] 语音资源准备失败: $detail")
                    _asrError.value = "语音识别资源下载失败：$detail"
                    return@launch
                }
                _asrListening.value = true
                speechEngine.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 必须捕获 Throwable：JNI 加载失败等 Error 若漏出会直接杀死进程（闪退到桌面）
                Log.e(TAG, "语音识别准备失败", e)
                _asrListening.value = false
                _asrError.value = "语音识别初始化失败：${e.message ?: e.javaClass.simpleName}"
            } finally {
                _asrPreparing.value = false
            }
        }
    }

    fun stopVoiceInput() {
        speechEngine.stop()
        _asrListening.value = false
    }

    override fun onCleared() {
        super.onCleared()
        speechEngine.release()
    }

    fun setMode(mode: Mode) {
        _mode.value = mode
    }

    fun setRawText(text: String) {
        _rawText.value = text
    }

    fun consumeMessage() {
        _message.value = null
    }

    suspend fun parseReminder(text: String): List<ReminderDraft> {
        _parsing.value = true
        return try {
            val drafts = container.reminderRepository.parse(text)
            _reminderDrafts.value = drafts
            if (drafts.isEmpty()) {
                _message.value = "未能解析出有效内容"
            }
            drafts
        } catch (e: ApiException) {
            _message.value = e.message
            emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "AI 解析提醒异常", e)
            _message.value = "请求异常：${e.message ?: e.javaClass.simpleName}"
            emptyList()
        } finally {
            _parsing.value = false
        }
    }

    suspend fun parseTimeline(text: String): List<TimelineDraft> {
        _parsing.value = true
        return try {
            val drafts = container.timelineRepository.parse(text)
            _timelineDrafts.value = drafts
            if (drafts.isEmpty()) {
                _message.value = "未能解析出有效内容"
            }
            drafts
        } catch (e: ApiException) {
            _message.value = e.message
            emptyList()
        } catch (e: Exception) {
            Log.e(TAG, "AI 解析时间线异常", e)
            _message.value = "请求异常：${e.message ?: e.javaClass.simpleName}"
            emptyList()
        } finally {
            _parsing.value = false
        }
    }

    fun addDefaultReminderDraft() {
        _reminderDrafts.value = _reminderDrafts.value + ReminderDraft(
            mainRemindTime = LocalDateTime.now().plusHours(1),
        )
    }

    fun addDefaultTimelineDraft() {
        _timelineDrafts.value = _timelineDrafts.value + TimelineDraft(
            eventTime = LocalDateTime.now(),
        )
    }

    fun updateReminderDraft(index: Int, mutate: ReminderDraft.() -> Unit) {
        _reminderDrafts.value = _reminderDrafts.value.mapIndexed { i, d ->
            if (i == index) d.copy().apply(mutate) else d
        }
    }

    fun removeReminderDraft(index: Int) {
        _reminderDrafts.value = _reminderDrafts.value.filterIndexed { i, _ -> i != index }
    }

    fun updateTimelineDraft(index: Int, mutate: TimelineDraft.() -> Unit) {
        _timelineDrafts.value = _timelineDrafts.value.mapIndexed { i, d ->
            if (i == index) d.copy().apply(mutate) else d
        }
    }

    fun removeTimelineDraft(index: Int) {
        _timelineDrafts.value = _timelineDrafts.value.filterIndexed { i, _ -> i != index }
    }

    suspend fun submitReminders(originalText: String?): Int {
        _submitting.value = true
        return try {
            val valid = _reminderDrafts.value.filter { it.isValid }
            if (valid.isEmpty()) {
                _message.value = "没有有效的提醒草稿"
                return 0
            }
            val count = container.reminderRepository.createBatch(valid, originalText)
            _message.value = "已创建 $count 条"
            clear()
            count
        } catch (e: ApiException) {
            _message.value = e.message
            0
        } catch (e: Exception) {
            Log.e(TAG, "批量创建提醒异常", e)
            _message.value = "提交异常：${e.message ?: e.javaClass.simpleName}"
            0
        } finally {
            _submitting.value = false
        }
    }

    suspend fun submitTimeline(originalText: String?): Int {
        _submitting.value = true
        return try {
            val valid = _timelineDrafts.value.filter { it.isValid }
            if (valid.isEmpty()) {
                _message.value = "没有有效的时间线草稿"
                return 0
            }
            val count = container.timelineRepository.createBatch(valid, originalText)
            _message.value = "已创建 $count 条"
            clear()
            count
        } catch (e: ApiException) {
            _message.value = e.message
            0
        } catch (e: Exception) {
            Log.e(TAG, "批量创建时间线异常", e)
            _message.value = "提交异常：${e.message ?: e.javaClass.simpleName}"
            0
        } finally {
            _submitting.value = false
        }
    }

    fun clear() {
        _rawText.value = ""
        _reminderDrafts.value = emptyList()
        _timelineDrafts.value = emptyList()
    }
}
