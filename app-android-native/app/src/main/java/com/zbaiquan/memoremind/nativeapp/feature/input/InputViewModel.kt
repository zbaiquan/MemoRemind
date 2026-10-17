package com.zbaiquan.memoremind.nativeapp.feature.input

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderDraft
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineDraft
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import java.time.LocalDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 录入流程共享 ViewModel（提醒 / 时间线双模式） */
class InputViewModel(private val container: AppContainer) : ViewModel() {

    enum class Mode { REMINDER, TIMELINE }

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
