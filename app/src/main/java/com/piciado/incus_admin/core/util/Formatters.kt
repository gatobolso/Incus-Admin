package com.piciado.incus_admin.core.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object Formatters {

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0L) return "-"
        if (bytes == 0L) return "0 B"
        val units = arrayOf("B", "KiB", "MiB", "GiB", "TiB")
        var value = bytes.toDouble()
        var idx = 0
        while (value >= 1024.0 && idx < units.lastIndex) {
            value /= 1024.0
            idx++
        }
        val df = DecimalFormat("#.##", DecimalFormatSymbols(Locale.US))
        return "${df.format(value)} ${units[idx]}"
    }

    fun formatCpuSeconds(nanos: Long?): String {
        if (nanos == null || nanos <= 0L) return "-"
        val seconds = nanos / 1_000_000_000.0
        val oneDecimal = DecimalFormat("#.#", DecimalFormatSymbols(Locale.US))
        val twoDecimals = DecimalFormat("#.##", DecimalFormatSymbols(Locale.US))
        return when {
            seconds < 60 -> "${oneDecimal.format(seconds)} s"
            seconds < 3600 -> "${oneDecimal.format(seconds / 60.0)} min"
            else -> "${twoDecimals.format(seconds / 3600.0)} h"
        }
    }

    fun formatIsoDate(iso: String?): String {
        if (iso.isNullOrBlank() || iso.startsWith("0001-01-01")) return "-"
        val cleaned = iso.replace(Regex("\\.\\d+"), "")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                }.parse(cleaned)
            }.getOrNull()
            if (parsed != null) {
                return SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(parsed)
            }
        }
        return iso.take(16).replace('T', ' ')
    }
}
