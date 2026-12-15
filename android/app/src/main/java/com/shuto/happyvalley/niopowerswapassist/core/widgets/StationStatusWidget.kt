package com.shuto.happyvalley.niopowerswapassist.core.widgets

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.shuto.happyvalley.niopowerswapassist.MainActivity
import com.shuto.happyvalley.niopowerswapassist.NioAssistApplication
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.AppDesignStyle
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotStatus
import com.shuto.happyvalley.niopowerswapassist.core.domain.CoordTransform
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import kotlinx.coroutines.flow.first
import java.util.Locale

class StationStatusWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = WidgetLayoutSupport.RESPONSIVE_SIZE_MODE

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as NioAssistApplication
        val repo = app.container.repository
        if (repo.activeStation.value == null) {
            runCatching { repo.loadCachedState() }
        }
        val station = repo.activeStation.value
        val prefs = runCatching { repo.configStore.preferencesFlow.first() }.getOrNull()
        val isMaterial = prefs?.designStyle == AppDesignStyle.MATERIAL_YOU
        val preferredTier = prefs?.preferredBatteryType ?: BatteryReadinessMapper.ALL_BATTERY_TYPES
        val visible = station?.let { BatteryReadinessMapper.filterBatteries(it.batteries, preferredTier) }.orEmpty()
        val readyCount = visible.count { it.status == BatterySlotStatus.READY }
        val chargingCount = visible.count { it.status == BatterySlotStatus.CHARGING }
        val resolvedDistanceKm = station?.distanceKm ?: run {
            val car = repo.dashboard.value?.location?.takeIf { it.isValid }
            val saved = station?.let { st ->
                repo.savedStations.value.firstOrNull { it.stationId == st.stationId }
            }
            val lat = saved?.latitude
            val lon = saved?.longitude
            if (car != null && lat != null && lon != null && LatLon(lat, lon).isValid) {
                CoordTransform.haversineMeters(car.latitude, car.longitude, lat, lon) / 1000.0
            } else null
        }
        val shortName = station?.stationName?.let(WidgetTextFormatter::shortStationName)
            ?.takeIf { it.isNotBlank() } ?: "换电站库存"
        val palette = WidgetLayoutSupport.palette(isMaterial)

        provideContent {
            GlanceTheme {
                val size = LocalSize.current
                val corner = if (isMaterial) 22.dp else 18.dp
                when {
                    size.height < 90.dp -> StationStripContent(station, shortName, readyCount, chargingCount, palette, corner)
                    size.width < 105.dp -> StationNarrowVerticalContent(station, shortName, readyCount, chargingCount, palette, corner)
                    size.width < 210.dp -> StationSquareContent(
                        station = station,
                        shortName = shortName,
                        preferredTier = preferredTier,
                        distanceKm = resolvedDistanceKm,
                        readyCount = readyCount,
                        chargingCount = chargingCount,
                        palette = palette,
                        corner = corner
                    )
                    else -> StationWideContent(
                        station = station,
                        shortName = shortName,
                        preferredTier = preferredTier,
                        distanceKm = resolvedDistanceKm,
                        readyCount = readyCount,
                        chargingCount = chargingCount,
                        palette = palette,
                        corner = corner
                    )
                }
            }
        }
    }
}

@Composable
private fun StationStripContent(
    station: StationSnapshotUi?,
    shortName: String,
    readyCount: Int,
    chargingCount: Int,
    palette: WidgetLayoutSupport.Palette,
    corner: Dp
) {
    val heroTint = if (readyCount > 0) palette.readyTint else palette.waitTint
    val heroBg = if (readyCount > 0) palette.readyBg else palette.waitBg

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(palette.background)
            .cornerRadius(corner)
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = GlanceModifier
                .background(heroBg)
                .cornerRadius(12.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (station == null) "--" else "$readyCount",
                style = TextStyle(color = heroTint, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Text(
                text = "可换",
                style = TextStyle(color = heroTint, fontSize = 9.sp, fontWeight = FontWeight.Medium),
                maxLines = 1
            )
        }
        Spacer(GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = shortName,
                style = TextStyle(color = palette.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1
            )
            Text(
                text = if (station == null) "点此同步站况" else "充 $chargingCount · ${WidgetTextFormatter.formatQueueShort(station.vehiclesAhead)}",
                style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                maxLines = 1
            )
        }
        Spacer(GlanceModifier.width(4.dp))
        WidgetLayoutSupport.CompactRefreshBadge(palette)
    }
}

@Composable
private fun StationNarrowVerticalContent(
    station: StationSnapshotUi?,
    shortName: String,
    readyCount: Int,
    chargingCount: Int,
    palette: WidgetLayoutSupport.Palette,
    corner: Dp
) {
    val heroTint = if (readyCount > 0) palette.readyTint else palette.waitTint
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
            text = if (station == null) "--" else "$readyCount",
            style = TextStyle(color = heroTint, fontSize = 22.sp, fontWeight = FontWeight.Bold),
            maxLines = 1
        )
        Text(
            text = "块可换",
            style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
            maxLines = 1
        )
        Spacer(GlanceModifier.defaultWeight())
        Text(
            text = shortName,
            style = TextStyle(color = palette.primaryText, fontSize = 10.sp, fontWeight = FontWeight.Medium),
            maxLines = 1
        )
        Text(
            text = if (station == null) "点此刷新" else "充$chargingCount",
            style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
            maxLines = 1
        )
    }
}

@Composable
private fun StationSquareContent(
    station: StationSnapshotUi?,
    shortName: String,
    preferredTier: String,
    distanceKm: Double?,
    readyCount: Int,
    chargingCount: Int,
    palette: WidgetLayoutSupport.Palette,
    corner: Dp
) {
    val heroTint = if (readyCount > 0) palette.readyTint else palette.waitTint
    val queueTint = if ((station?.vehiclesAhead ?: 0) > 0) palette.waitTint else palette.readyTint
    val queueBg = if ((station?.vehiclesAhead ?: 0) > 0) palette.waitBg else palette.readyBg
    val metaText = listOfNotNull(
        preferredTier.takeIf { it.isNotBlank() },
        distanceKm?.let { String.format(Locale.US, "%.1f km", it) }
    ).joinToString(" · ")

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
                    text = shortName,
                    style = TextStyle(color = palette.primaryText, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                        maxLines = 1
                    )
                }
            }
            Spacer(GlanceModifier.width(6.dp))
            WidgetLayoutSupport.CompactRefreshBadge(palette)
        }

        Spacer(GlanceModifier.defaultWeight())

        if (station == null) {
            Text(
                text = "暂无缓存，点此刷新",
                style = TextStyle(color = palette.secondaryText, fontSize = 12.sp),
                maxLines = 1
            )
            Spacer(GlanceModifier.defaultWeight())
        } else {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.Bottom
            ) {
                Text(
                    text = "$readyCount",
                    style = TextStyle(color = heroTint, fontSize = 32.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(GlanceModifier.width(5.dp))
                Column {
                    Text(
                        text = "块可换",
                        style = TextStyle(color = palette.primaryText, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = "充电中 $chargingCount 块",
                        style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                        maxLines = 1
                    )
                }
            }

            Spacer(GlanceModifier.defaultWeight())

            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(queueBg)
                    .cornerRadius(10.dp)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = WidgetTextFormatter.formatQueueShort(station.vehiclesAhead),
                    style = TextStyle(color = queueTint, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Spacer(GlanceModifier.defaultWeight())
                Text(
                    text = WidgetTextFormatter.formatWaitShort(station.estimatedWaitMinutes, station.isScannable),
                    style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun StationWideContent(
    station: StationSnapshotUi?,
    shortName: String,
    preferredTier: String,
    distanceKm: Double?,
    readyCount: Int,
    chargingCount: Int,
    palette: WidgetLayoutSupport.Palette,
    corner: Dp
) {
    val heroTint = if (readyCount > 0) palette.readyTint else palette.waitTint
    val meta = listOfNotNull(
        "规格：$preferredTier",
        distanceKm?.let { String.format(Locale.US, "%.1f km", it) }
    ).joinToString(" · ")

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
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = shortName,
                    style = TextStyle(color = palette.primaryText, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
                Text(
                    text = meta,
                    style = TextStyle(color = palette.secondaryText, fontSize = 11.sp),
                    maxLines = 1
                )
            }
            Spacer(GlanceModifier.width(6.dp))
            WidgetLayoutSupport.CompactRefreshBadge(palette)
        }

        Spacer(GlanceModifier.defaultWeight())

        if (station == null) {
            Text(
                text = "暂无换电站缓存，点此刷新",
                style = TextStyle(color = palette.secondaryText, fontSize = 12.sp),
                maxLines = 1
            )
        } else {
            val ahead = station.vehiclesAhead
            val queueTint = if ((ahead ?: 0) > 0) palette.waitTint else palette.readyTint
            val queueBg = if ((ahead ?: 0) > 0) palette.waitBg else palette.readyBg

            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(if (readyCount > 0) palette.readyBg else palette.waitBg)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "$readyCount 块",
                        style = TextStyle(color = heroTint, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = "可换满电",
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
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "$chargingCount 块",
                        style = TextStyle(color = palette.waitTint, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = "充电中",
                        style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                        maxLines = 1
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .background(queueBg)
                        .cornerRadius(12.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = WidgetTextFormatter.formatQueueShort(ahead),
                        style = TextStyle(color = queueTint, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    Text(
                        text = WidgetTextFormatter.formatWaitShort(station.estimatedWaitMinutes, station.isScannable),
                        style = TextStyle(color = palette.secondaryText, fontSize = 10.sp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

class StationStatusWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StationStatusWidget()
}

class StationStatusCompactWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StationStatusWidget()
}
