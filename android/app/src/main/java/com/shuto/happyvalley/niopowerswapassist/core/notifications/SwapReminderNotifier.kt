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

/** iOS "临近时提醒我"（本地通知）的 Android 等价实现。 */
class SwapReminderNotifier(private val context: Context) {
    private val prefs = context.getSharedPreferences("swap_reminder", Context.MODE_PRIVATE)

    fun update(
        dashboard: VehicleDashboardUi?,
        activeOrders: List<ActiveServiceOrder>,
        enabled: Boolean
    ) {
        if (!enabled) return
        val order = activeOrders.firstOrNull() ?: return
        val ahead = order.vehiclesAhead
        val imminent = (ahead != null && ahead <= 2) || dashboard?.isSwapping == true
        if (!imminent) return
        val key = order.orderNo.ifBlank { order.stationName ?: "active" }
        if (prefs.getString("last_notified", null) == key) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)
        val tapIntent = PendingIntent.getActivity(
            context,
            1002,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val station = order.stationName ?: "换电站"
        val title = when {
            ahead == 0 -> "已经轮到你了 · $station"
            ahead != null -> "即将轮到 · 前方 $ahead 辆"
            else -> "换电进行中 · $station"
        }
        val text = buildString {
            append(order.queueStatusText?.takeIf { it.isNotBlank() } ?: "请留意车辆与换电站提示")
            order.estimatedWaitMinutes?.let { append(" · 预计约 $it 分钟") }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_car)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tapIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setColor(0xFFB86924.toInt())
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
        prefs.edit().putString("last_notified", key).apply()
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_swap_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_swap_desc)
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "swap_reminder"
        const val NOTIFICATION_ID = 4202
    }
}
