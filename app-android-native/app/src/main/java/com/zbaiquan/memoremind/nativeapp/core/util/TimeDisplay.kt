package com.zbaiquan.memoremind.nativeapp.core.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 友好相对时间显示：今天/明天/昨天/N天后 HH:mm */
object TimeDisplay {
    private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val FULL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun friendly(dt: LocalDateTime): String {
        val days = ChronoUnit.DAYS.between(LocalDate.now(), dt.toLocalDate())
        val hm = dt.format(HM)
        return when {
            days == 0L -> "今天 $hm"
            days == 1L -> "明天 $hm"
            days == -1L -> "昨天 $hm"
            days in 2..6 -> "${days}天后 $hm"
            else -> dt.format(FULL)
        }
    }

    fun full(dt: LocalDateTime): String = dt.format(FULL)
}
