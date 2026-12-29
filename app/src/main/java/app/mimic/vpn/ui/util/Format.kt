package app.mimic.vpn.ui.util

import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 Б"
    if (bytes < 1024L) return "$bytes Б"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f", kb).replace('.', ',') + " КБ"
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f", mb).replace('.', ',') + " МБ"
}

fun formatSpeed(bytesPerSecond: Long): String {
    val mbps = bytesPerSecond.coerceAtLeast(0L) / 1048576.0 * 8.0
    return String.format(Locale.US, "%.1f", mbps).replace('.', ',') + " Мбит/с"
}

fun formatDuration(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val seconds = safe % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

fun formatLogTime(timestamp: Long): String {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = timestamp
    return String.format(
        Locale.US,
        "%02d:%02d:%02d.%03d",
        cal.get(java.util.Calendar.HOUR_OF_DAY),
        cal.get(java.util.Calendar.MINUTE),
        cal.get(java.util.Calendar.SECOND),
        cal.get(java.util.Calendar.MILLISECOND),
    )
}
