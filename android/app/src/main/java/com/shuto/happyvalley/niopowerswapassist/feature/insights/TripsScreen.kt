package com.shuto.happyvalley.niopowerswapassist.feature.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassPullToRefreshBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.map.MapTrackPolyline
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTrip
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripLocation
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun TripsListScreen(
    viewModel: InsightsViewModel,
    onOpenTripDetail: (String) -> Unit
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current

    LaunchedEffect(Unit) {
        viewModel.loadTrips(reset = true)
    }

    GlassPullToRefreshBox(
        isRefreshing = state.isLoadingTrips,
        onRefresh = { viewModel.loadTrips(reset = true) },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                        Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        GlassButton(text = "重试", onClick = { viewModel.loadTrips(reset = true) })
                    }
                }
            }

            if (state.trips.isEmpty() && !state.isLoadingTrips) {
                item(key = "empty") {
                    NioCard {
                        Text("暂无行程记录", color = colors.textSecondary)
                        Text(
                            "完成出行并同步数据后，会在这里显示里程、能耗与轨迹。",
                            color = colors.textTertiary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            } else {
                val grouped = state.trips.groupBy { trip ->
                    try {
                        Instant.parse(trip.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
                    } catch (_: Throwable) {
                        null
                    }
                }
                grouped.forEach { (date, trips) ->
                    item(key = "day-$date") {
                        Text(
                            text = date?.format(DateTimeFormatter.ofPattern("yyyy/MM/dd · EEEE", Locale.CHINA)) ?: "更早",
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                    }
                    items(trips, key = { it.id }) { trip ->
                        TripSummaryCard(trip = trip, onClick = { onOpenTripDetail(trip.id) })
                    }
                }
                if (state.tripsHasMore) {
                    item(key = "more") {
                        GlassButton(
                            text = if (state.isLoadingTrips) "加载中…" else "加载更早行程",
                            onClick = { viewModel.loadTrips(reset = false) },
                            enabled = !state.isLoadingTrips,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TripSummaryCard(trip: VehicleTrip, onClick: () -> Unit) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    NioCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = formatTimeOfDay(trip.startedAt),
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = "${trip.durationMinutes} 分钟" + (if (trip.isCombined) " · 合并行程" else ""),
                    color = colors.textTertiary,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Text(
                text = formatDistanceKm(trip.distanceKilometers),
                color = tokens.blue,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("起：${formatLocationName(trip.startLocation, "起点待更新")}", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
        Text("终：${formatLocationName(trip.endLocation, "终点待更新")}", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            trip.averageSpeedKph?.let {
                Text(String.format(Locale.US, "均速 %.0f km/h", it), color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
            trip.energyConsumedKwh?.let {
                Text(String.format(Locale.US, "耗电 %.2f kWh", it), color = tokens.green, style = MaterialTheme.typography.labelSmall)
            }
            trip.avgConsumptionKwhPer100km?.let {
                Text(String.format(Locale.US, "%.1f kWh/100km", it), color = tokens.blue, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun TripTrackDetailScreen(
    viewModel: InsightsViewModel,
    tripId: String
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current

    LaunchedEffect(tripId) { viewModel.loadTripTrack(tripId) }

    val trip = remember(tripId, state.trips) { viewModel.findTripById(tripId) }
    // B3: only accept a track that belongs to this trip.
    val track = state.selectedTripTrack?.takeIf { it.journeyId == tripId }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (trip == null) {
            item {
                NioCard {
                    Text("未找到对应行程数据", color = colors.textSecondary)
                    Spacer(Modifier.height(8.dp))
                    GlassButton(text = "重新加载行程", onClick = { viewModel.loadTrips(reset = true) })
                }
            }
            return@LazyColumn
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item {
                NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                    Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    GlassButton(text = "重试轨迹", onClick = { viewModel.loadTripTrack(tripId) })
                }
            }
        }

        val validTrackPoints = track?.points?.mapNotNull { pt ->
            LatLon(pt.latitude, pt.longitude).takeIf { it.isValid }
        }.orEmpty()
        val startCoord = validTrackPoints.firstOrNull()
            ?: trip.startLocation.let { loc ->
                if (loc.latitude != null && loc.longitude != null) LatLon(loc.latitude, loc.longitude).takeIf { it.isValid } else null
            }
        val endCoord = validTrackPoints.lastOrNull()
            ?: trip.endLocation.let { loc ->
                if (loc.latitude != null && loc.longitude != null) LatLon(loc.latitude, loc.longitude).takeIf { it.isValid } else null
            }
        val npPercent = track?.points?.mapNotNull { it.npStatus }?.takeIf { it.isNotEmpty() }?.let { list ->
            val active = list.count { it > 0 }
            if (active > 0) ((active * 100.0) / list.size).roundToInt() else null
        }

        item {
            NioCard {
                NioSectionHeader(
                    title = "行程地图与 GPS 轨迹",
                    subtitle = when {
                        state.isLoadingTrack -> "正在加载轨迹采样点…"
                        validTrackPoints.isNotEmpty() -> "官方轨迹 · ${validTrackPoints.size} 点" + (npPercent?.let { " · 领航 $it%" } ?: "")
                        state.tripTrackNotFound -> "仅起终点定位（暂无官方轨迹点）"
                        else -> "起终点坐标视图"
                    },
                    trailing = {
                        GlassButton(
                            text = "重载",
                            onClick = { viewModel.loadTripTrack(tripId) },
                            enabled = !state.isLoadingTrack,
                            height = 40.dp
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                val polylines = if (validTrackPoints.size >= 2) {
                    listOf(MapTrackPolyline("trip-$tripId", "轨迹", validTrackPoints, 0xFF3D70B8L))
                } else emptyList()
                val pins = buildList {
                    startCoord?.let { add(MapPin("start", "起点", it, 0xFF26855CL)) }
                    endCoord?.let { add(MapPin("end", "终点", it, 0xFFBD3630L)) }
                }
                if (polylines.isNotEmpty() || pins.isNotEmpty()) {
                    PlatformMapProvider.VehicleMapView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(22.dp)),
                        center = startCoord,
                        polylines = polylines,
                        pins = pins,
                        onRecenterClick = null
                    )
                } else {
                    Text("该行程暂无 GPS 轨迹和起终点坐标。", color = colors.textSecondary)
                }
            }
        }

        item {
            NioCard {
                NioSectionHeader(
                    title = formatDistanceKm(trip.distanceKilometers),
                    subtitle = "${formatIsoDateTime(trip.startedAt)} – ${formatIsoDateTime(trip.endedAt)}",
                    trailing = { NioStatusPill("${trip.durationMinutes} 分钟", tokens.blue) }
                )
                Spacer(Modifier.height(8.dp))
                NioMetricRow("起点", formatLocationName(trip.startLocation, "起点待更新"))
                NioMetricRow("终点", formatLocationName(trip.endLocation, "终点待更新"))
                trip.energyConsumedKwh?.let { NioMetricRow("行程耗电", String.format(Locale.US, "%.2f kWh", it), tokens.green) }
                trip.avgConsumptionKwhPer100km?.let { NioMetricRow("百公里电耗", String.format(Locale.US, "%.1f kWh/100km", it), tokens.blue) }
                trip.averageSpeedKph?.let { NioMetricRow("平均速度", String.format(Locale.US, "%.0f km/h", it)) }
                trip.maximumSpeedKph?.let { NioMetricRow("最高速度", String.format(Locale.US, "%.0f km/h", it)) }
                trip.odometerKilometers?.let {
                    NioMetricRow("到达总里程", String.format(Locale.US, "%.0f km", it), tokens.textSecondary)
                }
            }
        }

        val speeds = track?.points?.mapNotNull { it.speedKph?.takeIf { s -> s.isFinite() && s >= 0 } }.orEmpty()
        if (speeds.size >= 3) {
            item {
                NioCard {
                    NioSectionHeader(title = "速度变化趋势 (km/h)", subtitle = "峰值 ${String.format(Locale.US, "%.0f", speeds.maxOrNull() ?: 0.0)} km/h")
                    Spacer(Modifier.height(10.dp))
                    SpeedTrendCanvas(speeds = speeds, lineColor = tokens.blue)
                }
            }
        }

        if (trip.rapidAccelerationCount != null || trip.rapidDecelerationCount != null || trip.rapidSwerveCount != null) {
            item {
                NioCard {
                    NioSectionHeader(title = "驾驶平顺度")
                    Spacer(Modifier.height(6.dp))
                    trip.rapidAccelerationCount?.let { NioMetricRow("急加速", "$it 次") }
                    trip.rapidDecelerationCount?.let { NioMetricRow("急减速", "$it 次") }
                    trip.rapidSwerveCount?.let { NioMetricRow("急转弯", "$it 次") }
                }
            }
        }
    }
}

@Composable
private fun SpeedTrendCanvas(speeds: List<Double>, lineColor: Color) {
    val maxSpeed = remember(speeds) { max(speeds.maxOrNull() ?: 1.0, 20.0) }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .padding(vertical = 4.dp)
    ) {
        val w = size.width
        val h = size.height
        val denom = max(1, speeds.lastIndex).toFloat()
        val path = Path()
        val fill = Path()
        speeds.forEachIndexed { idx, v ->
            val x = (idx / denom) * w
            val y = h - ((v / maxSpeed).toFloat().coerceIn(0f, 1f) * h)
            if (idx == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, h)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(w, h)
        fill.close()
        drawPath(
            path = fill,
            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                listOf(lineColor.copy(alpha = 0.22f), lineColor.copy(alpha = 0.01f))
            )
        )
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

private fun formatLocationName(loc: VehicleTripLocation, fallback: String): String =
    loc.poi?.takeIf { it.isNotBlank() }
        ?: loc.roadName?.takeIf { it.isNotBlank() }
        ?: loc.address?.takeIf { it.isNotBlank() }
        ?: loc.district?.takeIf { it.isNotBlank() }
        ?: fallback

private fun formatDistanceKm(km: Double): String = when {
    km >= 10.0 -> String.format(Locale.US, "%.1f km", km)
    km >= 0.1 -> String.format(Locale.US, "%.2f km", km)
    else -> "${(km * 1000).roundToInt()} m"
}

private fun formatTimeOfDay(iso: String): String = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm 出发", Locale.CHINA))
} catch (_: Throwable) {
    "出发"
}
