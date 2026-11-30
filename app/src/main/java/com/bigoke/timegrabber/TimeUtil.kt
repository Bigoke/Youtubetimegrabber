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

    /** 85.34 -> "1:25.3" — used for clip times so picks from the player keep tenths */
    fun formatTenths(seconds: Double): String {
        val tenthsTotal = Math.round(seconds.coerceAtLeast(0.0) * 10)
        val whole = tenthsTotal / 10
        val t = tenthsTotal % 10
        val base = format(whole.toDouble())
        return if (t == 0L) base else "$base.$t"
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

    /** Reads YouTube's start time from a link: t=85, t=85s, t=1m25s, t=1h2m3s, start=85 */
    fun fromLink(url: String): Double? {
        val raw = Regex("[?&#](?:t|start|time_continue)=([0-9hms.]+)").find(url)?.groupValues?.get(1) ?: return null
        raw.toDoubleOrNull()?.let { return it.takeIf { v -> v > 0 } }
        val m = Regex("(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+(?:\\.\\d+)?)s)?").matchEntire(raw) ?: return null
        val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
        val mi = m.groupValues[2].toDoubleOrNull() ?: 0.0
        val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
        return (h * 3600 + mi * 60 + s).takeIf { it > 0 }
    }

    fun section(start: Double, end: Double): String =
        String.format(Locale.US, "*%.2f-%.2f", start, end)
}
