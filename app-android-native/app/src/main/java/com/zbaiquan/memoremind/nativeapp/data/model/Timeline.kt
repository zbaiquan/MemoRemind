package com.zbaiquan.memoremind.nativeapp.data.model

import com.zbaiquan.memoremind.nativeapp.core.util.ServerTime
import java.time.LocalDateTime

/** 时间线记录（服务端实体）；category: general / health / work / life */
data class TimelineRecord(
    val id: Long,
    val eventTime: LocalDateTime,
    val eventDescription: String,
    val keyMetrics: String?,
    val category: String,
    val originalText: String?,
    val createdAt: LocalDateTime?,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): TimelineRecord = TimelineRecord(
            id = (json["id"] as? Number)?.toLong() ?: 0,
            eventTime = ServerTime.parse(json["event_time"]) ?: LocalDateTime.now(),
            eventDescription = (json["event_description"] ?: "").toString(),
            keyMetrics = ServerTime.emptyToNull(json["key_metrics"]),
            category = (json["category"] ?: "general").toString(),
            originalText = ServerTime.emptyToNull(json["original_text"]),
            createdAt = ServerTime.parse(json["created_at"]),
        )
    }
}

/** AI 解析 / 手工创建的事件草稿 */
data class TimelineDraft(
    var eventTime: LocalDateTime? = null,
    var eventDescription: String = "",
    var keyMetrics: String? = null,
    var category: String = "general",
) {
    val isValid: Boolean get() = eventDescription.isNotBlank() && eventTime != null

    fun toCreateJson(): Map<String, Any?> = mapOf(
        "event_time" to (eventTime?.let { ServerTime.format(it) } ?: ""),
        "event_description" to eventDescription.trim(),
        "key_metrics" to keyMetrics,
        "category" to category.ifEmpty { "general" },
    )

    fun copy(): TimelineDraft = TimelineDraft(eventTime, eventDescription, keyMetrics, category)

    companion object {
        fun fromJson(json: Map<String, Any?>): TimelineDraft = TimelineDraft(
            eventTime = ServerTime.parse(json["event_time"]),
            eventDescription = (json["event_description"] ?: "").toString(),
            keyMetrics = ServerTime.emptyToNull(json["key_metrics"]),
            category = (json["category"] ?: "general").toString(),
        )
    }
}

/** 时间线分类展示辅助 */
object TimelineCategory {
    val labels = mapOf(
        "health" to "健康",
        "work" to "工作",
        "life" to "生活",
        "general" to "通用",
    )

    fun label(key: String): String = labels[key] ?: key
}
