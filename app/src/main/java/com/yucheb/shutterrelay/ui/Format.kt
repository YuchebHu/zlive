package com.yucheb.shutterrelay.ui

import java.util.Locale
import kotlin.math.max

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

fun formatSpeed(bytesPerSecond: Double): String =
    if (bytesPerSecond <= 0) "--" else "${formatBytes(bytesPerSecond.toLong())}/s"

fun formatEta(remainingBytes: Long, bytesPerSecond: Double): String {
    if (remainingBytes <= 0) return "完成"
    if (bytesPerSecond <= 0) return "计算中…"
    val seconds = (remainingBytes / bytesPerSecond).toLong()
    return when {
        seconds < 60 -> "${max(seconds, 1)} 秒"
        seconds < 3600 -> "${seconds / 60} 分 ${seconds % 60} 秒"
        else -> "${seconds / 3600} 小时 ${(seconds % 3600) / 60} 分"
    }
}
