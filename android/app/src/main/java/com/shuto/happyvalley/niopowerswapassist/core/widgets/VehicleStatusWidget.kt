package com.shuto.happyvalley.niopowerswapassist.core.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNightColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.shuto.happyvalley.niopowerswapassist.MainActivity
import com.shuto.happyvalley.niopowerswapassist.NioAssistApplication
import com.shuto.happyvalley.niopowerswapassist.R
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.WheelTireInfo
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.math.roundToInt

internal object WidgetLayoutSupport {
    val STRIP_2X1 = DpSize(110.dp, 48.dp)
    val TALL_1X2 = DpSize(56.dp, 110.dp)
    val SQUARE_2X2 = DpSize(110.dp, 110.dp)
    val WIDE_4X2 = DpSize(240.dp, 110.dp)

    val RESPONSIVE_SIZE_MODE: SizeMode = SizeMode.Responsive(
        setOf(STRIP_2X1, TALL_1X2, SQUARE_2X2, WIDE_4X2)
    )

    data class Palette(
        val background: ColorProvider,
        val surfaceSecondary: ColorProvider,
        val trackBg: ColorProvider,
        val primaryText: ColorProvider,
        val secondaryText: ColorProvider,
        val readyTint: ColorProvider,
        val readyBg: ColorProvider,
        val waitTint: ColorProvider,
        val waitBg: ColorProvider,
        val dangerTint: ColorProvider,
        val dangerBg: ColorProvider,
        val chipBg: ColorProvider,
        val chipContent: ColorProvider
    )

    fun palette(isMaterial: Boolean): Palette = Palette(
        background = if (isMaterial) {
            DayNightColorProvider(day = Color(0xFFEFF3FA), night = Color(0xFF191C22))
        } else {
            DayNightColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF1C2027))
        },
        surfaceSecondary = if (isMaterial) {
            DayNightColorProvider(day = Color(0xFFE2E8F4), night = Color(0xFF242934))
        } else {
            DayNightColorProvider(day = Color(0xFFF3F5F8), night = Color(0xFF272D37))
        },
        trackBg = if (isMaterial) {
            DayNightColorProvider(day = Color(0xFFD6DFEF), night = Color(0xFF2E3442))
        } else {
            DayNightColorProvider(day = Color(0xFFE6E9EF), night = Color(0xFF2F3643))
        },
        primaryText = DayNightColorProvider(day = Color(0xFF191D24), night = Color(0xFFF3F5F8)),
        secondaryText = DayNightColorProvider(day = Color(0xFF667080), night = Color(0xFF9BA5B4)),
        readyTint = DayNightColorProvider(day = Color(0xFF1F7E54), night = Color(0xFF73D19E)),
        readyBg = DayNightColorProvider(day = Color(0x1C1F7E54), night = Color(0x2873D19E)),
        waitTint = DayNightColorProvider(day = Color(0xFFB86924), night = Color(0xFFF2B563)),
        waitBg = DayNightColorProvider(day = Color(0x1EB86924), night = Color(0x28F2B563)),
        dangerTint = DayNightColorProvider(day = Color(0xFFBD3630), night = Color(0xFFF57D75)),
        dangerBg = DayNightColorProvider(day = Color(0x1CBD3630), night = Color(0x2AF57D75)),
        chipBg = DayNightColorProvider(day = Color(0x1F3D70B8), night = Color(0x2E8FBDF2)),
        chipContent = DayNightColorProvider(day = Color(0xFF3D70B8), night = Color(0xFF8FBDF2))
    )

    @Composable
    fun CompactRefreshBadge(palette: Palette) {
        Box(
            modifier = GlanceModifier
                .size(26.dp)
                .background(palette.chipBg)
                .cornerRadius(13.dp)
                .clickable(actionRunCallback<RefreshWidgetsCallback>()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_refresh),
                contentDescription = "刷新",
                modifier = GlanceModifier.size(14.dp),
                colorFilter = ColorFilter.tint(palette.chipContent)
            )
        }
    }
}

class VehicleStatusWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = WidgetLayoutSupport.RESPONSIVE_SIZE_MODE

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as NioAssistApplication
        val repo = app.container.repository
        if (repo.dashboard.value == null || repo.vehicleImageBytes.value == null) {
            runCatching { repo.loadCachedState() }
        }
        val dash = repo.dashboard.value
        val lastSyncAtMs = repo.lastSyncAtMs.value
        val vehicleImage = decodeWidgetVehicleBitmap(repo.vehicleImageBytes.value)?.let { ImageProvider(it) }
        val prefs = runCatching { repo.configStore.preferencesFlow.first() }.getOrNull()
        val palette = WidgetLayoutSupport.palette(false)

        val (accentColor, accentBg) = when {
            dash == null -> palette.chipContent to palette.chipBg
            (dash.socPercent ?: 100.0) < 20.0 -> palette.dangerTint to palette.dangerBg
            (dash.socPercent ?: 100.0) < 50.0 -> palette.waitTint to palette.waitBg
            else -> palette.readyTint to palette.readyBg
        }

        provideContent {
            GlanceTheme {
                val size = LocalSize.current
                val corner = 20.dp
                when {
                    size.height < 90.dp -> VehicleStripContent(dash, palette, accentColor, accentBg, corner)
                    size.width < 105.dp -> VehicleNarrowVerticalContent(dash, palette, accentColor, corner)
                    size.width < 210.dp -> VehicleSquareContent(dash, lastSyncAtMs, palette, accentColor, corner)
                    else -> VehicleWideContent(
                        dash = dash,
                        lastSyncAtMs = lastSyncAtMs,
                        palette = palette,
                        accentColor = accentColor,
                        corner = corner,
                        imageProvider = vehicleImage,
                    )
                }
            }
        }
    }
}

@Composable
private fun VehicleStripContent(
    dash: VehicleDashboardUi?,
    palette: WidgetLayoutSupport.Palette,
    accentColor: ColorProvider,
    accentBg: ColorProvider,
    corner: Dp
) {
    val socText = dash?.socPercent?.let { "${it.roundToInt()}%" } ?: "--%"
    val rangeText = dash?.remainingRangeKm?.let { "${it.roundToInt()} km" } ?: "—"
    val insideTemp = dash?.insideTempC?.takeIf { it.isFinite() }?.let { "${it.roundToInt()}°C" }
    val line1 = listOfNotNull(rangeText, insideTemp).joinToString(" · ")
    val line2 = if (dash?.isCharging == true) {
        dash.chargingPowerKw?.let { String.format(Locale.US, "充电中 · %.1f kW", it) } ?: "充电中"
    } else {
        listOfNotNull(
            dash?.title ?: "换电助手",
            WidgetTextFormatter.formatShortLock(dash?.lockStatusCode)
        ).joinToString(" · ")
    }
    val line2Color = if (dash?.isCharging == true) palette.readyTint else palette.secondaryText

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.background)
            .cornerRadius(corner)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = GlanceModifier
                .background(accentBg)
                .cornerRadius(12.dp)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = socText,
                style = TextStyle(color = accentColor, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
        }
        Spacer(GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = line1,
                style = TextStyle(color = palette.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Text(
                text = line2,
                style = TextStyle(color = line2Color, fontSize = 10.sp, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        WidgetLayoutSupport.CompactRefreshBadge(palette)
    }
}

@Composable
private fun VehicleNarrowVerticalContent(
    dash: VehicleDashboardUi?,
    palette: WidgetLayoutSupport.Palette,
    accentColor: ColorProvider,
    corner: Dp
) {
    val socText = dash?.socPercent?.let { "${it.roundToInt()}%" } ?: "--%"
    val rangeText = dash?.remainingRangeKm?.let { "${it.roundToInt()}km" } ?: "—"
    val statusText = when {
        dash == null -> "未配置"
        dash.isCharging -> "充电中"
        else -> WidgetTextFormatter.formatShortLock(dash.lockStatusCode) ?: dash.primaryStatusLabel
    }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.background)
            .cornerRadius(corner)
            .padding(8.dp)
            .clickable(actionStartActivity<MainActivity>()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(GlanceModifier.defaultWeight())
        Text(
            text = socText,
            style = TextStyle(color = accentColor, fontSize = 20.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        Text(
            text = rangeText,
            style = TextStyle(color = palette.primaryText, fontSize = 11.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        Spacer(GlanceModifier.defaultWeight())
        Text(
            text = statusText,
            style = TextStyle(color = palette.secondaryText, fontSize = 9.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
    }
}

@Composable
private fun VehicleSquareContent(
    dash: VehicleDashboardUi?,
    lastSyncAtMs: Long?,
    palette: WidgetLayoutSupport.Palette,
    accentColor: ColorProvider,
    corner: Dp
) {
    val socFraction = ((dash?.socPercent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    val socText = dash?.socPercent?.let { "${it.roundToInt()}%" } ?: "--%"
    val rangeStr = dash?.remainingRangeKm?.let { "${it.roundToInt()} km" } ?: "—"
    val actualSub = dash?.remainingActualRangeKm?.let { "实估 ${it.roundToInt()} km" } ?: "表显续航"
    val syncHm = WidgetTextFormatter.formatSyncHm(lastSyncAtMs)
    val footerLeft = if (dash == null) {
        "点击配置服务器"
    } else {
        WidgetTextFormatter.formatTempSummary(dash.insideTempC, dash.outsideTempC)
            ?: dash.mileageKm?.let { "总里程 ${it.roundToInt()} km" }
            ?: "实时遥测"
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.background)
            .cornerRadius(corner)
            .padding(12.dp)
            .clickable(actionStartActivity<MainActivity>())
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = dash?.title ?: "换电助手",
                    style = TextStyle(color = palette.primaryText, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Text(
                    text = vehicleStatusText(dash),
                    style = TextStyle(
                        color = if (dash?.isCharging == true) palette.readyTint else palette.secondaryText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            WidgetLayoutSupport.CompactRefreshBadge(palette)
        }

        Spacer(GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.Bottom
        ) {
            Text(
                text = socText,
                style = TextStyle(color = accentColor, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Spacer(GlanceModifier.defaultWeight())
            Column(horizontalAlignment = Alignment.Horizontal.End) {
                Text(
                    text = rangeStr,
                    style = TextStyle(color = palette.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Text(
                    text = actualSub,
                    style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                    maxLines = 1
                )
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        LinearProgressIndicator(
            progress = socFraction,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            color = accentColor,
            backgroundColor = palette.trackBg
        )

        Spacer(GlanceModifier.defaultWeight())

        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(palette.surfaceSecondary)
                .cornerRadius(10.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = footerLeft,
                style = TextStyle(color = palette.primaryText, fontSize = 10.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            if (syncHm != null) {
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    text = syncHm,
                    style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun VehicleWideContent(
    dash: VehicleDashboardUi?,
    lastSyncAtMs: Long?,
    palette: WidgetLayoutSupport.Palette,
    accentColor: ColorProvider,
    corner: Dp,
    imageProvider: ImageProvider? = null,
) {
    val syncHm = WidgetTextFormatter.formatSyncHm(lastSyncAtMs)
    val badgeText = when {
        dash == null -> "未配置"
        dash.isCharging -> dash.chargingPowerKw?.let { String.format(Locale.US, "充电 %.1f kW", it) } ?: "充电中"
        dash.lockStatusCode != null -> dash.lockStatusLabel
        else -> dash.primaryStatusLabel
    }
    val (badgeTint, badgeBg) = when {
        dash == null -> palette.secondaryText to palette.surfaceSecondary
        dash.isCharging || dash.lockStatusCode == 1 -> palette.readyTint to palette.readyBg
        dash.lockStatusCode == 0 -> palette.waitTint to palette.waitBg
        else -> palette.chipContent to palette.chipBg
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.background)
            .cornerRadius(corner)
            .padding(14.dp)
            .clickable(actionStartActivity<MainActivity>())
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = dash?.title ?: "换电助手",
                style = TextStyle(color = palette.primaryText, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Spacer(GlanceModifier.width(6.dp))
            Box(
                modifier = GlanceModifier
                    .background(badgeBg)
                    .cornerRadius(8.dp)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = TextStyle(color = badgeTint, fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.defaultWeight())
            if (syncHm != null) {
                Text(
                    text = syncHm,
                    style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                    maxLines = 1
                )
                Spacer(GlanceModifier.width(6.dp))
            }
            WidgetLayoutSupport.CompactRefreshBadge(palette)
        }

        Spacer(GlanceModifier.height(4.dp))

        if (dash != null) {
            // Use the original middle gap for a small 2D car on the left and
            // the fixed-priority tire card on the right. The original
            // bottom row (SOC, range, cabin/outside temperature) remains.
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (imageProvider != null) {
                    Box(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .height(56.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            provider = imageProvider,
                            contentDescription = "车辆2D图案",
                            modifier = GlanceModifier.fillMaxSize()
                        )
                    }
                } else {
                    Spacer(GlanceModifier.defaultWeight())
                }
                WidgetTireCard(dash, palette, compact = false)
            }
            Spacer(GlanceModifier.height(4.dp))
        } else {
            Spacer(GlanceModifier.defaultWeight())
        }

        if (dash == null) {
            Text(
                text = "打开 App 完成服务器与账号绑定即可同步车况",
                style = TextStyle(color = palette.secondaryText, fontSize = 12.sp),
                maxLines = 1
            )
        } else {
            val socFraction = ((dash.socPercent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
            val rangeStr = dash.remainingRangeKm?.let { "${it.roundToInt()} km" } ?: "—"
            val actualStr = dash.remainingActualRangeKm?.let { "实估 ${it.roundToInt()} km" } ?: "表显续航"
            val envPrimary = dash.insideTempC?.takeIf { it.isFinite() }?.let { "车内 ${it.roundToInt()}°C" }
                ?: dash.mileageKm?.let { "${it.roundToInt()} km" }
                ?: dash.primaryStatusLabel
            val envSecondary = dash.outsideTempC?.takeIf { it.isFinite() }?.let { "车外 ${it.roundToInt()}°C" }
                ?: dash.mileageKm?.let { "总里程 ${it.roundToInt()} km" }
                ?: "实时遥测"

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.width(64.dp)) {
                    Text(
                        text = dash.socPercent?.let { "${it.roundToInt()}%" } ?: "--%",
                        style = TextStyle(color = accentColor, fontSize = 24.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = socFraction,
                        modifier = GlanceModifier.fillMaxWidth().height(6.dp),
                        color = accentColor,
                        backgroundColor = palette.trackBg
                    )
                }
                Spacer(GlanceModifier.width(10.dp))
                Row(modifier = GlanceModifier.defaultWeight()) {
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .background(palette.surfaceSecondary)
                            .cornerRadius(12.dp)
                            .padding(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = rangeStr,
                            style = TextStyle(color = palette.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = actualStr,
                            style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                            maxLines = 1
                        )
                    }
                    Spacer(GlanceModifier.width(8.dp))
                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .background(palette.surfaceSecondary)
                            .cornerRadius(12.dp)
                            .padding(horizontal = 6.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = envPrimary,
                            style = TextStyle(color = palette.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1
                        )
                        Text(
                            text = envSecondary,
                            style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetTireCard(
    dash: VehicleDashboardUi?,
    palette: WidgetLayoutSupport.Palette,
    compact: Boolean,
    modifier: GlanceModifier = GlanceModifier,
) {
    val leftWidth = if (compact) 29.dp else 36.dp
    val centerWidth = if (compact) 22.dp else 28.dp
    val rightWidth = leftWidth
    val cardHeight = if (compact) 38.dp else 56.dp
    val iconWidth = if (compact) 22.dp else 28.dp
    val iconHeight = if (compact) 19.dp else 24.dp
    val labelSize = if (compact) 6.sp else 7.sp

    Row(
        modifier = modifier.height(cardHeight),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = GlanceModifier.width(leftWidth).height(cardHeight),
            horizontalAlignment = Alignment.Horizontal.End
        ) {
            WidgetTireWheel(dash?.tireFrontLeft, palette, compact, Alignment.Horizontal.End)
            Spacer(GlanceModifier.defaultWeight())
            WidgetTireWheel(dash?.tireRearLeft, palette, compact, Alignment.Horizontal.End)
        }
        Spacer(GlanceModifier.width(4.dp))
        Column(
            modifier = GlanceModifier.width(centerWidth).height(cardHeight),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(GlanceModifier.defaultWeight())
            Text(
                text = "车头",
                style = TextStyle(color = palette.secondaryText, fontSize = labelSize),
                maxLines = 1
            )
            Image(
                provider = ImageProvider(R.drawable.ic_widget_tire_layout),
                contentDescription = "四轮位置",
                modifier = GlanceModifier.width(iconWidth).height(iconHeight),
                colorFilter = ColorFilter.tint(palette.secondaryText)
            )
            Text(
                text = "车尾",
                style = TextStyle(color = palette.secondaryText, fontSize = labelSize),
                maxLines = 1
            )
            Spacer(GlanceModifier.defaultWeight())
        }
        Spacer(GlanceModifier.width(4.dp))
        Column(
            modifier = GlanceModifier.width(rightWidth).height(cardHeight),
            horizontalAlignment = Alignment.Horizontal.Start
        ) {
            WidgetTireWheel(dash?.tireFrontRight, palette, compact, Alignment.Horizontal.Start)
            Spacer(GlanceModifier.defaultWeight())
            WidgetTireWheel(dash?.tireRearRight, palette, compact, Alignment.Horizontal.Start)
        }
    }
}

@Composable
private fun WidgetTireWheel(
    info: WheelTireInfo?,
    palette: WidgetLayoutSupport.Palette,
    compact: Boolean,
    alignment: Alignment.Horizontal,
) {
    val pressureColor = when {
        info?.pressureAlarm == true -> palette.dangerTint
        info?.pressureBar == null -> palette.secondaryText
        else -> palette.primaryText
    }
    val temperatureColor = when {
        info?.temperatureAlarm == true -> palette.dangerTint
        info?.temperatureC == null -> palette.secondaryText
        else -> palette.secondaryText
    }
    Column(
        horizontalAlignment = alignment
    ) {
        Text(
            text = widgetTirePressureText(info),
            style = TextStyle(
                color = pressureColor,
                fontSize = if (compact) 8.sp else 9.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
        Text(
            text = widgetTireTemperatureText(info),
            style = TextStyle(
                color = temperatureColor,
                fontSize = if (compact) 7.sp else 8.sp
            ),
            maxLines = 1
        )
    }
}

private fun widgetTirePressureText(info: WheelTireInfo?): String {
    val pressure = info?.pressureBar?.takeIf { it != Float.MIN_VALUE && it.isFinite() }
        ?: return "--"
    return String.format(Locale.US, "%.1fbar", pressure.coerceAtLeast(0f))
}

private fun widgetTireTemperatureText(info: WheelTireInfo?): String {
    val temperature = info?.temperatureC?.takeIf { it != Int.MIN_VALUE } ?: return "--"
    return "${temperature.coerceIn(-50, 205)}℃"
}

private fun decodeWidgetVehicleBitmap(bytes: ByteArray?): Bitmap? {
    if (bytes == null || bytes.isEmpty()) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (bounds.outWidth / sample > 360 || bounds.outHeight / sample > 360) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }.getOrNull()
}

private fun vehicleStatusText(dash: VehicleDashboardUi?): String {
    if (dash == null) return "未配置"
    if (dash.isCharging) {
        return dash.chargingPowerKw?.let {
            String.format(Locale.US, "充电中 · %.1f kW", it)
        } ?: "充电中"
    }
    val lockPart = if (dash.lockStatusCode != null) dash.lockStatusLabel else null
    val statePart = when {
        dash.hasActiveSpecialStatus -> dash.primaryStatusLabel
        dash.isDriving -> "行驶中"
        dash.isConnected -> "在线"
        else -> "离线"
    }
    return listOfNotNull(lockPart, statePart).joinToString(" · ")
}

class VehicleStatusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VehicleStatusWidget()
}

class VehicleStatusCompactWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = VehicleStatusWidget()
}

class RefreshWidgetsCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        WidgetRefreshWorker.enqueueImmediate(context)
    }
}
