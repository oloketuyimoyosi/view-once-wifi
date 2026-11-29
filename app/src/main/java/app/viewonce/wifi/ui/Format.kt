package app.viewonce.wifi.ui

import java.util.Locale

fun formatClock(ms: Long): String {
    val total = (ms + 999) / 1000
    val m = total / 60
    val s = total % 60
    return if (m >= 60) String.format(Locale.US, "%d:%02d:%02d", m / 60, m % 60, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatBytes(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    val gb = mb / 1024
    return when {
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        mb < 10 -> String.format(Locale.US, "%.1f MB", mb)
        mb < 1024 -> String.format(Locale.US, "%.0f MB", mb)
        gb < 10 -> String.format(Locale.US, "%.1f GB", gb).replace(".0 GB", " GB")
        else -> String.format(Locale.US, "%.0f GB", gb)
    }
}

/** 5 -> "5 min", 90 -> "1 h 30 min", 120 -> "2 h". */
fun formatMinutes(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60} h"
    else -> "${min / 60} h ${min % 60} min"
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return when {
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${s % 60}s"
        else -> "${s / 3600}h ${(s % 3600) / 60}m"
    }
}

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
