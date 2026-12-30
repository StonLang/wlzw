package com.wlzw.toolbox.core.net

import kotlin.math.abs

/** RTT 采样统计，供延迟测试与一键体检复用。 */
object Stats {

    fun avg(values: List<Long>): Double = if (values.isEmpty()) 0.0 else values.average()

    fun min(values: List<Long>): Long = values.minOrNull() ?: 0L

    fun max(values: List<Long>): Long = values.maxOrNull() ?: 0L

    /** 抖动：相邻采样差值绝对值的平均（ms）。 */
    fun jitter(values: List<Long>): Double {
        if (values.size < 2) return 0.0
        var sum = 0L
        for (index in 1 until values.size) sum += abs(values[index] - values[index - 1])
        return sum.toDouble() / (values.size - 1)
    }
}
