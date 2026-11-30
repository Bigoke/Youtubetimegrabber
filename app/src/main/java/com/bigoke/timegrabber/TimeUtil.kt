package com.bigoke.timegrabber

import java.util.Locale

object TimeUtil {
    /** Accepts "85", "1:25", "1:02:30", "1:25.5". Returns seconds or null if invalid. */
    fun parse(input: String): Double? {
        val t = input.trim().replace(',', '.')
        if (t.isEmpty()) return null
        val parts = t.split(":")
        if (parts.size > 3) return null
        var total = 0.0
        for ((i, p) in parts.withIndex()) {
            val v = p.toDoubleOrNull() ?: return null
            if (v < 0) return null
            if (i > 0 && v >= 60) return null
            total = total * 60 + v
        }
        return total
    }

    /** 85 -> "1:25", 3750 -> "1:02:30" */
    fun format(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%d:%02d", m, sec)
    }

    /** 85 -> "1m25s", used in file names */
    fun tag(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%dh%02dm%02ds", h, m, sec)
        else String.format(Locale.US, "%dm%02ds", m, sec)
    }

    fun section(start: Double, end: Double): String =
        String.format(Locale.US, "*%.2f-%.2f", start, end)
}
