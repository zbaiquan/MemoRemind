package com.zbaiquan.memoremind.nativeapp.core.util

/** 语义化版本比较：忽略前导 v 与 +build；同主版本时预发布 < 正式版 */
object Semver {

    private class Parsed(val nums: IntArray, val pre: List<String>)

    /** 返回 >0 表示 a 更新，<0 表示 b 更新，0 相等 */
    fun compare(a: String, b: String): Int {
        val pa = parse(a)
        val pb = parse(b)
        for (i in 0..2) {
            if (pa.nums[i] != pb.nums[i]) return pa.nums[i].compareTo(pb.nums[i])
        }
        if (pa.pre.isEmpty() && pb.pre.isNotEmpty()) return 1
        if (pa.pre.isNotEmpty() && pb.pre.isEmpty()) return -1
        return comparePre(pa.pre, pb.pre)
    }

    /** a 是否严格比 b 新 */
    fun isNewer(a: String, b: String): Boolean = compare(a, b) > 0

    private fun parse(raw: String): Parsed {
        var s = raw.trim()
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1)
        s = s.substringBefore('+')
        val main = s.substringBefore('-')
        val pre = if (s.contains('-')) s.substringAfter('-') else ""
        val nums = IntArray(3)
        main.split('.').take(3).forEachIndexed { i, part ->
            nums[i] = part.toIntOrNull() ?: 0
        }
        val preIds = if (pre.isEmpty()) emptyList() else pre.split('.')
        return Parsed(nums, preIds)
    }

    private fun comparePre(a: List<String>, b: List<String>): Int {
        val n = minOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a[i]
            val y = b[i]
            val xn = x.toIntOrNull()
            val yn = y.toIntOrNull()
            val c = when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null -> -1 // 数字标识符 < 字母标识符
                yn != null -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return a.size.compareTo(b.size)
    }
}
