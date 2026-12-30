package com.wlzw.toolbox.core.ui

import java.util.Locale

/** 数值格式化统一入口，避免各工具各写一套 String.format。 */
object Fmt {

    fun num(value: Double, digits: Int = 2): String = String.format(Locale.US, "%.${digits}f", value)

    fun dbm(value: Double): String = String.format(Locale.US, "%.2f dBm", value)

    fun milliwatt(value: Double): String = when {
        value >= 100 -> String.format(Locale.US, "%.1f mW", value)
        value >= 1 -> String.format(Locale.US, "%.2f mW", value)
        else -> String.format(Locale.US, "%.4f mW", value)
    }

    fun mbps(value: Double): String = when {
        value >= 1000 -> String.format(Locale.US, "%.2f Gbps", value / 1000.0)
        value >= 10 -> String.format(Locale.US, "%.1f Mbps", value)
        else -> String.format(Locale.US, "%.2f Mbps", value)
    }

    fun ms(value: Long?): String = if (value == null) "—" else "$value ms"

    fun pct(value: Double): String = String.format(Locale.US, "%.0f%%", value)

    fun km(value: Double): String = when {
        value >= 1 -> String.format(Locale.US, "%.2f km", value)
        else -> String.format(Locale.US, "%.0f m", value * 1000)
    }
}
