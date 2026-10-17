package com.zbaiquan.memoremind.nativeapp.data.repository

import com.zbaiquan.memoremind.nativeapp.data.model.Paged
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineDraft
import com.zbaiquan.memoremind.nativeapp.data.model.TimelineRecord
import com.zbaiquan.memoremind.nativeapp.data.network.ApiClient

class TimelineRepository(private val api: ApiClient) {

    /** AI 解析自然语言为事件草稿 */
    @Suppress("UNCHECKED_CAST")
    suspend fun parse(text: String): List<TimelineDraft> {
        val data = api.dataMap(api.call { parseTimeline(text) })
        val events = data["events"] as? List<Any?> ?: return emptyList()
        return events.filterIsInstance<Map<String, Any?>>().map { TimelineDraft.fromJson(it) }
    }

    /** 批量入库（AI 解析确认后提交） */
    suspend fun createBatch(drafts: List<TimelineDraft>, originalText: String?): Int {
        val body = api.call {
            createTimelineBatch(
                mapOf(
                    "events" to drafts.map { it.toCreateJson() },
                    "original_text" to originalText,
                ),
            )
        }
        return (body["count"] as? Number)?.toInt() ?: drafts.size
    }

    suspend fun createOne(draft: TimelineDraft): Int {
        val fields = draft.toCreateJson().mapValues { it.value?.toString() ?: "" }
        val body = api.call { createTimelineRecord(fields) }
        return (body["record_id"] as? Number)?.toInt() ?: 0
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun list(category: String? = null, page: Int = 1, pageSize: Int): Paged<TimelineRecord> {
        val query = buildMap {
            if (!category.isNullOrEmpty()) put("category", category)
            put("page", page.toString())
            put("page_size", pageSize.toString())
        }
        val data = api.dataMap(api.call { listTimeline(query) })
        val items = (data["items"] as? List<Any?> ?: emptyList<Any?>())
            .filterIsInstance<Map<String, Any?>>()
            .map { TimelineRecord.fromJson(it) }
        return Paged(
            items = items,
            total = (data["total"] as? Number)?.toInt() ?: items.size,
            page = (data["page"] as? Number)?.toInt() ?: page,
            pageSize = (data["page_size"] as? Number)?.toInt() ?: pageSize,
        )
    }

    suspend fun detail(id: Long): TimelineRecord =
        TimelineRecord.fromJson(api.dataMap(api.call { timelineDetail(id) }))

    suspend fun update(id: Long, fields: Map<String, String>) {
        api.call { updateTimelineRecord(id, fields) }
    }

    suspend fun delete(id: Long) {
        api.call { deleteTimelineRecord(id) }
    }
}
