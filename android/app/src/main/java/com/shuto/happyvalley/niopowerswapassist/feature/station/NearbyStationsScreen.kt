package com.shuto.happyvalley.niopowerswapassist.feature.station

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassIconButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.ExternalNavigation
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import java.util.Locale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility

@Composable
fun NearbyStationsScreen(
    viewModel: StationViewModel,
    onSelectStation: (String) -> Unit,
    onSendToVehicle: (String, Double, Double) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (state.nearbyStations.isEmpty()) viewModel.loadNearbyAroundVehicle()
    }
    val vehicle = state.vehicleLocation
    val pins = state.nearbyStations.filter { it.latitude.isFinite() && it.longitude.isFinite() }
        .mapIndexed { index, station ->
            MapPin(
                id = station.stationId,
                title = station.name ?: station.stationId,
                position = LatLon(station.latitude, station.longitude),
                colorArgb = if (index == 0) 0xFF26855CL else 0xFF3D70B8L,
                subtitle = String.format(Locale.US, "%.1f km", station.straightLineDistanceKm)
            )
        }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            NioCard(cornerRadius = 24.dp, contentPadding = PaddingValues(16.dp)) {
                NioSectionHeader(
                    title = "车辆周边换电站",
                    subtitle = "车电分离 · 逐站查看实况 / 导航",
                    trailing = {
                        GlassIconButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = "刷新周边",
                            onClick = viewModel::loadNearbyAroundVehicle,
                            size = 38.dp
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                PlatformMapProvider.VehicleMapView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clip(RoundedCornerShape(22.dp)),
                    center = vehicle,
                    polylines = emptyList(),
                    pins = pins,
                    onRecenterClick = viewModel::loadNearbyAroundVehicle
                )
            }
        }
        if (state.isLoadingNearby) {
            item { Text("正在检索车辆周边换电站…", color = colors.textSecondary) }
        }
        if (!state.pickerErrorMessage.isNullOrBlank()) {
            item {
                NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                    Text(state.pickerErrorMessage.orEmpty(), color = tokens.red, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!state.isLoadingNearby && state.hasLoadedNearby && state.nearbyStations.isEmpty()) {
            item {
                NioCard {
                    Text("当前车辆视野内暂无换电站，可稍后刷新或使用站名搜索。", color = colors.textSecondary)
                }
            }
        }
        items(state.nearbyStations, key = { it.stationId }) { station ->
            NioCard(cornerRadius = 22.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            station.name ?: station.stationId,
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            String.format(Locale.US, "直线距离约 %.1f km", station.straightLineDistanceKm),
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                        state.nearbyEnergyEstimates[station.stationId]?.let { est ->
                            val km = est.roadDistanceKm ?: est.straightLineDistanceKm
                            Text(
                                String.format(Locale.US, "约 %.1f kWh · %.1f km", est.estimatedEnergyKwh ?: 0.0, km),
                                color = tokens.green,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton(
                            text = if (state.nearbyEnergyEstimates[station.stationId] == null) "估算电耗" else "重新估算",
                            onClick = { viewModel.estimateNearbyStation(station) }
                        )
                    }
                    Text(
                        station.stationId,
                        color = colors.textTertiary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "查看实况",
                        onClick = { onSelectStation(station.stationId) },
                        modifier = Modifier.weight(1f),
                        tone = GlassButtonTone.Primary,
                        leadingIcon = Icons.Outlined.Visibility,
                        height = 42.dp
                    )
                    GlassButton(
                        text = "导航",
                        onClick = {
                            ExternalNavigation.openExternalMap(
                                context = context,
                                latitude = station.latitude,
                                longitude = station.longitude,
                                label = station.name ?: station.stationId
                            )
                        },
                        modifier = Modifier.weight(1f),
                        leadingIcon = Icons.Outlined.Navigation,
                        height = 42.dp
                    )
                    GlassButton(
                        text = "发车机",
                        onClick = {
                            onSendToVehicle(
                                station.name ?: station.stationId,
                                station.latitude,
                                station.longitude
                            )
                        },
                        modifier = Modifier.weight(1f),
                        height = 42.dp
                    )
                }
            }
        }
    }
}
