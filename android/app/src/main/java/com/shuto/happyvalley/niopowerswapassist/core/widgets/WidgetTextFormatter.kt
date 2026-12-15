package com.shuto.happyvalley.niopowerswapassist.core.widgets

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Pure formatting helpers shared by the vehicle and station Glance widgets. */
object WidgetTextFormatter {
    private val STATION_SUFFIXES = listOf(
        " 蔚来换电站",
        "蔚来换电站",
        " 乐道换电站",
        "乐道换电站",
        " 换电站",
        "换电站"
    )

    fun shortStationName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        for (suffix in STATION_SUFFIXES) {
            if (trimmed.endsWith(suffix)) {
                val stripped = trimmed.removeSuffix(suffix).trim()
                return if (stripped.isNotEmpty()) stripped else trimmed
            }
        }
        return trimmed
    }

    fun formatTempSummary(insideC: Double?, outsideC: Double?): String? {
        val inside = insideC?.takeIf { it.isFinite() }?.roundToInt()
        val outside = outsideC?.takeIf { it.isFinite() }?.roundToInt()
        return when {
            inside != null && outside != null -> "内 ${inside}° · 外 ${outside}°"
            inside != null -> "车内 ${inside}°C"
            outside != null -> "车外 ${outside}°C"
            else -> null
        }
    }

    fun formatShortLock(lockStatusCode: Int?): String? = when (lockStatusCode) {
        1 -> "已锁"
        0 -> "未锁"
        else -> null
    }

    fun formatQueueShort(vehiclesAhead: Int?): String = when {
        vehiclesAhead == null -> "排队 --"
        vehiclesAhead <= 0 -> "无需排队"
        else -> "前车 ${vehiclesAhead} 辆"
    }

    fun formatWaitShort(estimatedWaitMinutes: Int?, isScannable: Boolean): String = when {
        estimatedWaitMinutes != null && estimatedWaitMinutes > 0 -> "约 ${estimatedWaitMinutes} 分"
        !isScannable -> "维护中"
        else -> "可换电"
    }

    fun formatSyncHm(epochMs: Long?): String? {
        val ts = epochMs?.takeIf { it > 0L } ?: return null
        return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
    }
}
