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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.map.MapTrackPolyline
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTrip
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripLocation
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripsListScreen(
    viewModel: InsightsViewModel,
    onOpenTripDetail: (String) -> Unit
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val tokens = LocalNioTokens.current

    LaunchedEffect(Unit) {
        if (state.trips.isEmpty()) viewModel.loadTrips(reset = true)
    }

    PullToRefreshBox(
        isRefreshing = state.isLoadingTrips,
        onRefresh = { viewModel.loadTrips(reset = true) },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.trips.isEmpty() && !state.isLoadingTrips) {
                item {
                    NioCard {
                        Text("暂无行程记录", color = tokens.textSecondary)
                    }
                }
            } else {
                items(state.trips, key = { it.id }) { trip ->
                    TripSummaryCard(trip = trip, onClick = { onOpenTripDetail(trip.id) })
                }
                if (state.tripsHasMore) {
                    item {
                        OutlinedButton(
                            onClick = { viewModel.loadTrips(reset = false) },
                            enabled = !state.isLoadingTrips,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (state.isLoadingTrips) "加载更多…" else "加载更早行程")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripSummaryCard(trip: VehicleTrip, onClick: () -> Unit) {
    val tokens = LocalNioTokens.current
    NioCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = formatIsoDateTime(trip.startedAt),
                    style = MaterialTheme.typography.labelLarge,
                    color = tokens.textSecondary
                )
                Text(
                    text = "${trip.durationMinutes} 分钟" + (if (trip.isCombined) " · 合并行程" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
            Text(
                text = formatDistanceKm(trip.distanceKilometers),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = tokens.blue
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "起：${formatLocationName(trip.startLocation, "起点待更新")}",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary
        )
        Text(
            text = "终：${formatLocationName(trip.endLocation, "终点待更新")}",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textPrimary
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            trip.averageSpeedKph?.let {
                Text(String.format(Locale.US, "均速 %.0f km/h", it), style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
            }
            trip.energyConsumedKwh?.let {
                Text(String.format(Locale.US, "耗电 %.2f kWh", it), style = MaterialTheme.typography.labelSmall, color = tokens.green)
            }
            trip.avgConsumptionKwhPer100km?.let {
                Text(String.format(Locale.US, "%.1f kWh/100km", it), style = MaterialTheme.typography.labelSmall, color = tokens.blue)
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

    LaunchedEffect(tripId) {
        viewModel.loadTripTrack(tripId)
    }

    val trip = remember(tripId, state.trips) { viewModel.findTripById(tripId) }
    val track = state.selectedTripTrack?.takeIf { it.journeyId == tripId || it.points.isNotEmpty() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (trip == null) {
            item {
                NioCard {
                    Text("未找到对应行程数据", color = tokens.textSecondary)
                }
            }
            return@LazyColumn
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
                        state.tripTrackNotFound -> "仅起终点定位（后端暂无官方轨迹点）"
                        else -> "起终点坐标视图"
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
                            .clip(MaterialTheme.shapes.medium),
                        center = startCoord,
                        polylines = polylines,
                        pins = pins,
                        onRecenterClick = null
                    )
                } else {
                    Text("该行程暂无 GPS 轨迹和起终点坐标。", color = tokens.textSecondary)
                }
            }
        }

        item {
            NioCard {
                NioSectionHeader(
                    title = formatDistanceKm(trip.distanceKilometers),
                    subtitle = "${formatIsoDateTime(trip.startedAt)} – ${formatIsoDateTime(trip.endedAt)}",
                    trailing = {
                        NioStatusPill("${trip.durationMinutes} 分钟", tokens.blue)
                    }
                )
                Spacer(Modifier.height(8.dp))
                NioMetricRow("起点", formatLocationName(trip.startLocation, "起点待更新"))
                NioMetricRow("终点", formatLocationName(trip.endLocation, "终点待更新"))
                trip.energyConsumedKwh?.let {
                    NioMetricRow("行程耗电", String.format(Locale.US, "%.2f kWh", it), tokens.green)
                }
                trip.avgConsumptionKwhPer100km?.let {
                    NioMetricRow("百公里电耗", String.format(Locale.US, "%.1f kWh/100km", it), tokens.blue)
                }
                trip.averageSpeedKph?.let {
                    NioMetricRow("平均速度", String.format(Locale.US, "%.0f km/h", it))
                }
                trip.maximumSpeedKph?.let {
                    NioMetricRow("最高速度", String.format(Locale.US, "%.0f km/h", it))
                }
            }
        }

        val speeds = track?.points?.mapNotNull { it.speedKph?.takeIf { s -> s.isFinite() && s >= 0 } }.orEmpty()
        if (speeds.size >= 3) {
            item {
                NioCard {
                    NioSectionHeader(title = "速度变化趋势 (km/h)")
                    Spacer(Modifier.height(10.dp))
                    SpeedTrendCanvas(speeds = speeds, lineColor = tokens.blue)
                }
            }
        }

        if (trip.rapidAccelerationCount != null || trip.rapidDecelerationCount != null || trip.rapidSwerveCount != null) {
            item {
                NioCard {
                    NioSectionHeader(title = "驾驶行为事件")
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
    Canvas(modifier = Modifier.fillMaxWidth().height(110.dp).padding(vertical = 4.dp)) {
        val w = size.width
        val h = size.height
        val denom = max(1, speeds.lastIndex).toFloat()
        val path = Path()
        speeds.forEachIndexed { idx, v ->
            val x = (idx / denom) * w
            val y = h - ((v / maxSpeed).toFloat().coerceIn(0f, 1f) * h)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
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
