package com.zbaiquan.memoremind.nativeapp.data.model

import com.zbaiquan.memoremind.nativeapp.core.util.ServerTime
import java.time.LocalDateTime

/** 通用分页容器 */
data class Paged<T>(
    val items: List<T>,
    val total: Int,
    val page: Int,
    val pageSize: Int,
) {
    val hasMore: Boolean get() = items.size + (page - 1) * pageSize < total
}

/** 提醒任务（服务端实体）；status: pending / completed / cancelled / failed */
data class ReminderTask(
    val id: Long,
    val title: String,
    val mainRemindTime: LocalDateTime,
    val preRemindTime: LocalDateTime?,
    val location: String?,
    val materials: String?,
    val remark: String?,
    val status: String,
    val originalText: String?,
    val createdAt: LocalDateTime?,
) {
    val isPending: Boolean get() = status == "pending"
    val canEditTime: Boolean get() = status == "pending"

    companion object {
        fun fromJson(json: Map<String, Any?>): ReminderTask = ReminderTask(
            id = (json["id"] as? Number)?.toLong() ?: 0,
            title = (json["title"] ?: "").toString(),
            mainRemindTime = ServerTime.parse(json["main_remind_time"]) ?: LocalDateTime.now(),
            preRemindTime = ServerTime.parse(json["pre_remind_time"]),
            location = ServerTime.emptyToNull(json["location"]),
            materials = ServerTime.emptyToNull(json["materials"]),
            remark = ServerTime.emptyToNull(json["remark"]),
            status = (json["status"] ?: "pending").toString(),
            originalText = ServerTime.emptyToNull(json["original_text"]),
            createdAt = ServerTime.parse(json["created_at"]),
        )
    }
}

/** AI 解析 / 手工创建的任务草稿（提交前可编辑） */
data class ReminderDraft(
    var title: String = "",
    var mainRemindTime: LocalDateTime? = null,
    var preRemindTime: LocalDateTime? = null,
    var location: String? = null,
    var materials: String? = null,
    var remark: String? = null,
) {
    val isValid: Boolean get() = title.isNotBlank() && mainRemindTime != null

    fun toCreateJson(): Map<String, Any?> = mapOf(
        "title" to title.trim(),
        "main_remind_time" to (mainRemindTime?.let { ServerTime.format(it) } ?: ""),
        "pre_remind_time" to preRemindTime?.let { ServerTime.format(it) },
        "location" to location,
        "materials" to materials,
        "remark" to remark,
    )

    fun copy(): ReminderDraft = ReminderDraft(
        title, mainRemindTime, preRemindTime, location, materials, remark,
    )

    companion object {
        fun fromJson(json: Map<String, Any?>): ReminderDraft = ReminderDraft(
            title = (json["title"] ?: "").toString(),
            mainRemindTime = ServerTime.parse(json["main_remind_time"]),
            preRemindTime = ServerTime.parse(json["pre_remind_time"]),
            location = ServerTime.emptyToNull(json["location"]),
            materials = ServerTime.emptyToNull(json["materials"]),
            remark = ServerTime.emptyToNull(json["remark"]),
        )
    }
}

/** 推送日志；remindType: main / pre；status: success / failed */
data class PushLog(
    val id: Long,
    val remindType: String,
    val pushTime: LocalDateTime,
    val status: String,
    val errorMessage: String?,
    val retryCount: Int,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): PushLog = PushLog(
            id = (json["id"] as? Number)?.toLong() ?: 0,
            remindType = (json["remind_type"] ?: "").toString(),
            pushTime = ServerTime.parse(json["push_time"]) ?: LocalDateTime.now(),
            status = (json["status"] ?: "").toString(),
            errorMessage = ServerTime.emptyToNull(json["error_message"]),
            retryCount = (json["retry_count"] as? Number)?.toInt() ?: 0,
        )
    }
}
