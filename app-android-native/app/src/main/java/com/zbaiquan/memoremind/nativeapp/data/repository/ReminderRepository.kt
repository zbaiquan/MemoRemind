package com.zbaiquan.memoremind.nativeapp.data.repository

import com.zbaiquan.memoremind.nativeapp.data.model.Paged
import com.zbaiquan.memoremind.nativeapp.data.model.PushLog
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderDraft
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderTask
import com.zbaiquan.memoremind.nativeapp.data.network.ApiClient

class ReminderRepository(private val api: ApiClient) {

    /** AI 解析自然语言为任务草稿 */
    @Suppress("UNCHECKED_CAST")
    suspend fun parse(text: String): List<ReminderDraft> {
        val data = api.dataMap(api.call { parseReminders(text) })
        val tasks = data["tasks"] as? List<Any?> ?: return emptyList()
        return tasks.filterIsInstance<Map<String, Any?>>().map { ReminderDraft.fromJson(it) }
    }

    /** 批量创建（AI 解析确认后提交） */
    suspend fun createBatch(drafts: List<ReminderDraft>, originalText: String?): Int {
        val body = api.call {
            createRemindersBatch(
                mapOf(
                    "tasks" to drafts.map { it.toCreateJson() },
                    "original_text" to originalText,
                ),
            )
        }
        return (body["count"] as? Number)?.toInt() ?: drafts.size
    }

    /** 创建单条 */
    suspend fun createOne(draft: ReminderDraft): Int {
        val fields = draft.toCreateJson()
            .mapValues { it.value?.toString() ?: "" }
            .toMutableMap()
        fields["title"] = draft.title.trim()
        val body = api.call { createReminder(fields) }
        return (body["task_id"] as? Number)?.toInt() ?: 0
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun list(status: String? = null, page: Int = 1, pageSize: Int): Paged<ReminderTask> {
        val query = buildMap {
            if (!status.isNullOrEmpty()) put("status", status)
            put("page", page.toString())
            put("page_size", pageSize.toString())
        }
        val data = api.dataMap(api.call { listReminders(query) })
        val items = (data["items"] as? List<Any?> ?: emptyList<Any?>())
            .filterIsInstance<Map<String, Any?>>()
            .map { ReminderTask.fromJson(it) }
        return Paged(
            items = items,
            total = (data["total"] as? Number)?.toInt() ?: items.size,
            page = (data["page"] as? Number)?.toInt() ?: page,
            pageSize = (data["page_size"] as? Number)?.toInt() ?: pageSize,
        )
    }

    suspend fun detail(id: Long): ReminderTask =
        ReminderTask.fromJson(api.dataMap(api.call { reminderDetail(id) }))

    suspend fun update(id: Long, fields: Map<String, String>) {
        api.call { updateReminder(id, fields) }
    }

    suspend fun cancel(id: Long) {
        api.call { cancelReminder(id) }
    }

    suspend fun delete(id: Long) {
        api.call { deleteReminder(id) }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun logs(id: Long): List<PushLog> {
        val body = api.call { reminderLogs(id) }
        val list = body["data"] as? List<Any?> ?: return emptyList()
        return list.filterIsInstance<Map<String, Any?>>().map { PushLog.fromJson(it) }
    }
}
