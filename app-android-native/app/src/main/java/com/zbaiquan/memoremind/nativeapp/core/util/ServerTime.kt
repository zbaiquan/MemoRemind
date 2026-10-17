package com.zbaiquan.memoremind.nativeapp.core.util

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 服务端时间格式 "yyyy-MM-dd HH:mm:ss"（本地时区）；解析容忍 ISO T 分隔与小数秒 */
object ServerTime {
    private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val ISO_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")

    fun parse(raw: Any?): LocalDateTime? {
        val s = raw?.toString()?.trim() ?: return null
        if (s.isEmpty() || s == "null") return null
        return tryParse(s) ?: tryParse(s.substringBefore('.'))
    }

    private fun tryParse(s: String): LocalDateTime? = try {
        LocalDateTime.parse(s, if (s.contains('T')) ISO_FORMATTER else FORMATTER)
    } catch (_: Exception) {
        null
    }

    fun format(dt: LocalDateTime): String = dt.format(FORMATTER)

    /** 空串 / 'null' 串归一为 null */
    fun emptyToNull(v: Any?): String? {
        val s = v?.toString() ?: return null
        if (s.trim().isEmpty() || s == "null") return null
        return s
    }
}
