package com.shuto.happyvalley.niopowerswapassist.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.shuto.happyvalley.niopowerswapassist.MainActivity
import com.shuto.happyvalley.niopowerswapassist.R
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import java.util.Locale
import kotlin.math.roundToInt

enum class LiveProgressMode {
    SWAP_QUEUE,
    SWAPPING,
    CHARGING
}

data class LiveProgressPlan(
    val mode: LiveProgressMode,
    val title: String,
    val subtitle: String,
    val progressPercent: Int,
    val accentColorArgb: Int
)

object LiveProgressPlanner {

    fun plan(
        dashboard: VehicleDashboardUi?,
        activeOrders: List<ActiveServiceOrder>,
        chargedEnergyKwh: Double? = null
    ): LiveProgressPlan? {
        val activeOrder = activeOrders.firstOrNull()
        if (activeOrder != null) {
            val station = activeOrder.stationName?.takeIf { it.isNotBlank() } ?: "换电站服务"
            val ahead = activeOrder.vehiclesAhead
            val queuePart = when {
                ahead == 0 -> "已到当前车辆"
                ahead != null -> "前方 $ahead 辆"
                activeOrder.queueNumber != null -> "${activeOrder.queueNumber} 号位"
                else -> activeOrder.orderStatusName ?: "排队中"
            }
            val etaPart = activeOrder.estimatedWaitMinutes?.let { "预计约 $it 分钟" }
            val subtitle = listOfNotNull(
                queuePart,
                etaPart,
                activeOrder.queueStatusText?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            val progress = when {
                ahead == null -> 35
                ahead <= 0 -> 95
                ahead == 1 -> 75
                ahead == 2 -> 55
                ahead <= 4 -> 35
                else -> 20
            }
            return LiveProgressPlan(
                mode = LiveProgressMode.SWAP_QUEUE,
                title = "$station · 换电排队",
                subtitle = subtitle,
                progressPercent = progress,
                accentColorArgb = 0xFFB86924.toInt()
            )
        }

        if (dashboard != null && dashboard.isSwapping) {
            val socText = dashboard.socPercent?.let { "当前电量 ${it.roundToInt()}%" } ?: "正在自动更换电池"
            return LiveProgressPlan(
                mode = LiveProgressMode.SWAPPING,
                title = "${dashboard.title} · 正在换电",
                subtitle = "$socText · 请保持车内安全状态",
                progressPercent = 90,
                accentColorArgb = 0xFF3D70B8.toInt()
            )
        }

        if (dashboard != null && dashboard.isCharging) {
            val soc = dashboard.socPercent?.roundToInt()?.coerceIn(0, 100) ?: 0
            val powerStr = dashboard.chargingPowerKw?.takeIf { it.isFinite() && it > 0.05 }
                ?.let { String.format(Locale.US, "%.1f kW", it) }
            val limitStr = dashboard.chargeLimitPercent?.takeIf { it.isFinite() }
                ?.let { "上限 ${it.roundToInt()}%" }
            val energyStr = chargedEnergyKwh?.takeIf { it.isFinite() && it > 0 }
                ?.let { String.format(Locale.US, "已充 %.1f kWh", it) }
            val subtitle = listOfNotNull(powerStr, limitStr, energyStr).joinToString(" · ")
                .ifBlank { "车辆持续充电采样中" }
            return LiveProgressPlan(
                mode = LiveProgressMode.CHARGING,
                title = "${dashboard.title} · 充电中 $soc%",
                subtitle = subtitle,
                progressPercent = soc,
                accentColorArgb = 0xFF26855C.toInt()
            )
        }

        return null
    }
}

class LiveProgressNotifier(private val context: Context) {

    fun update(
        dashboard: VehicleDashboardUi?,
        activeOrders: List<ActiveServiceOrder>,
        chargedEnergyKwh: Double? = null
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val plan = LiveProgressPlanner.plan(dashboard, activeOrders, chargedEnergyKwh)
        if (plan == null) {
            manager.cancel(NOTIFICATION_ID)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel(manager)

        val tapIntent = PendingIntent.getActivity(
            context,
            1001,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val iconRes = when (plan.mode) {
            LiveProgressMode.CHARGING -> R.drawable.ic_notification_swap
            LiveProgressMode.SWAP_QUEUE, LiveProgressMode.SWAPPING -> R.drawable.ic_notification_car
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(iconRes)
            .setContentTitle(plan.title)
            .setContentText(plan.subtitle)
            .setContentIntent(tapIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setColor(plan.accentColorArgb)

        if (Build.VERSION.SDK_INT >= 36) {
            val pct = plan.progressPercent.coerceIn(0, 100)
            val trackColor = 0xFFD9DEE6.toInt()
            val segments = when {
                pct <= 0 -> listOf(NotificationCompat.ProgressStyle.Segment(100).setColor(trackColor))
                pct >= 100 -> listOf(NotificationCompat.ProgressStyle.Segment(100).setColor(plan.accentColorArgb))
                else -> listOf(
                    NotificationCompat.ProgressStyle.Segment(pct).setColor(plan.accentColorArgb),
                    NotificationCompat.ProgressStyle.Segment(100 - pct).setColor(trackColor)
                )
            }
            val progressStyle = NotificationCompat.ProgressStyle()
                .setProgressSegments(segments)
                .setProgress(pct)
            builder.setStyle(progressStyle)
            if (manager.canPostPromotedNotifications()) {
                builder.setRequestPromotedOngoing(true)
            }
        } else {
            builder
                .setProgress(100, plan.progressPercent.coerceIn(0, 100), false)
                .setStyle(NotificationCompat.BigTextStyle().bigText(plan.subtitle))
        }

        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_live_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_live_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "live_progress"
        const val NOTIFICATION_ID = 4201
    }
}
