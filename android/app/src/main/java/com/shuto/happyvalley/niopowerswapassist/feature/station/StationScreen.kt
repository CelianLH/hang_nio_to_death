package com.shuto.happyvalley.niopowerswapassist.feature.station

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ClassicPalette
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LivePulseDot
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBottomSheet
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassChip
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassConfirmDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDivider
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassProgress
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassPullToRefreshBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextField
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotModel
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotStatus
import com.shuto.happyvalley.niopowerswapassist.core.domain.FeePeriodUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt


@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StationScreen(
    viewModel: StationViewModel,
    onOpenSettings: () -> Unit,
    onOpenNearbyStations: () -> Unit = {},
    openPickerSignal: Int = 0
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current

    var showPickerSheet by remember { mutableStateOf(false) }
    var showConfirmOrder by remember { mutableStateOf(false) }

    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) {
            viewModel.ensureLoaded()
            while (true) {
                kotlinx.coroutines.delay(60_000L)
                viewModel.refreshStation()
            }
        }
    }
    LaunchedEffect(showPickerSheet) {
        if (showPickerSheet) viewModel.onPickerOpened()
    }
    LaunchedEffect(openPickerSignal) {
        if (openPickerSignal > 0) showPickerSheet = true
    }
    LaunchedEffect(state.searchQuery) {
        if (state.searchQuery.isNotBlank()) {
            delay(300)
            viewModel.searchStations()
        }
    }

    if (showConfirmOrder) {
        val current = state.station
        if (current != null) {
            GlassConfirmDialog(
                title = "创建真实换电订单",
                message = "将为「${current.stationName}」创建换电排队订单，请确认确实需要换电后再下单。",
                confirmText = "确认下单",
                onConfirm = {
                    showConfirmOrder = false
                    viewModel.createSwapOrder(current.stationId)
                },
                onDismissRequest = { showConfirmOrder = false },
                destructive = true
            )
        }
    }

    state.createdOrder?.let { order ->
        GlassDialog(
            onDismissRequest = viewModel::dismissOrderOutcome,
            title = "换电订单已创建",
            confirmText = "知道了",
            onConfirm = viewModel::dismissOrderOutcome,
            dismissText = null
        ) {
            Text("订单号", color = colors.textTertiary, style = MaterialTheme.typography.labelMedium)
            Text(order.orderId, color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "目标电池层级：${order.requestedBatteryCapLevel}",
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "订单已提交，请以换电站现场排队信息为准。客户端不会自动重试。",
                color = colors.textTertiary,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (showPickerSheet) {
        GlassBottomSheet(onDismissRequest = { showPickerSheet = false }) {
            StationPickerSheetContent(
                state = state,
                onSelectNearest = {
                    showPickerSheet = false
                    viewModel.switchToNearest()
                },
                onQueryChange = viewModel::updateSearchQuery,
                onSearchSubmit = viewModel::searchStations,
                onLoadNearby = viewModel::loadNearbyAroundVehicle,
                onPickStation = { stationId ->
                    showPickerSheet = false
                    viewModel.selectStation(stationId)
                }
            )
        }
    }

    val quickStations = remember(
        state.nearbyStations,
        state.savedStations,
        state.savedStationDistancesKm,
        state.station?.stationId
    ) {
        buildList {
            state.nearbyStations.forEach { add(it.stationId to (it.name ?: it.stationId)) }
            state.savedStations.forEach { st ->
                val distKm = state.savedStationDistancesKm[st.stationId]
                val isSelected = st.stationId == state.station?.stationId
                if (isSelected || distKm == null || distKm <= 50.0) {
                    add(st.stationId to st.stationName)
                }
            }
        }.distinctBy { it.first }.take(10)
    }

    GlassPullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = viewModel::refreshStation,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!state.isConfigured) {
                item(key = "not_configured") {
                    NioCard {
                        NioSectionHeader(title = "尚未完成服务配置", subtitle = "完成账号登录后可实时查看换电站")
                        Spacer(Modifier.height(12.dp))
                        GlassButton(
                            text = "前往配置",
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth(),
                            tone = GlassButtonTone.Primary
                        )
                    }
                }
                return@LazyColumn
            }

            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                        Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            val station = state.station
            if (station == null) {
                item(key = "empty_station") {
                    NioCard {
                        NioSectionHeader(title = "暂无换电站数据", subtitle = "点击下方按钮读取最近换电站")
                        Spacer(Modifier.height(12.dp))
                        GlassButton(
                            text = "读取最近换电站",
                            onClick = viewModel::switchToNearest,
                            modifier = Modifier.fillMaxWidth(),
                            tone = GlassButtonTone.Primary
                        )
                    }
                }
                return@LazyColumn
            }

            item(key = "station_header") {
                val resolvedDistanceKm = station.distanceKm
                    ?: state.nearbyStations.firstOrNull { it.stationId == station.stationId }?.straightLineDistanceKm
                    ?: state.savedStationDistancesKm[station.stationId]
                StationHeroCard(
                    station = station,
                    distanceKm = resolvedDistanceKm,
                    readyCount = state.readyCount,
                    chargingCount = state.chargingCount,
                    occupiedCount = state.occupiedCount,
                    canOrder = state.isControlConfigured && !state.isCreatingOrder && station.statusText == null,
                    isCreatingOrder = state.isCreatingOrder,
                    onOrderClick = { showConfirmOrder = true },
                    onEstimateEnergy = viewModel::estimateEnergyToCurrentStation,
                    isEstimating = state.isEstimatingEnergy,
                    energyEstimate = state.energyEstimate,
                    onOpenPicker = { showPickerSheet = true },
                    onNearest = viewModel::switchToNearest,
                    onRefresh = viewModel::refreshStation,
                    onOpenSettings = onOpenSettings
                )
            }

            item(key = "station_summary") {
                StationSummaryCard(
                    chargingCount = state.chargingCount,
                    occupiedCount = state.occupiedCount,
                    filteredCount = state.readyCount + state.chargingCount + state.occupiedCount
                )
            }

            item(key = "battery_filter") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.filterOptions.size) { index ->
                        val option = state.filterOptions[index]
                        StationFilterChip(
                            label = option,
                            selected = state.preferredBatteryType == option,
                            onClick = { viewModel.selectBatteryFilter(option) }
                        )
                    }
                }
            }

            if (state.groupedBatteries.isEmpty()) {
                item(key = "empty_batteries") {
                    NioCard {
                        Text(
                            text = "当前筛选规格（${state.preferredBatteryType}）下暂无电池槽位数据，可切换为「全部」查看站内所有电池。",
                            color = colors.textSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else {
                state.groupedBatteries.forEach { (groupName, slots) ->
                    item(key = "group-$groupName") {
                        NioCard {
                            NioSectionHeader(
                                title = groupName,
                                trailing = {
                                    Text(
                                        text = "${slots.count { it.status == BatterySlotStatus.READY }} / ${slots.size} 可换",
                                        color = tokens.green,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            )
                            Spacer(Modifier.height(10.dp))
                            slots.forEachIndexed { idx, slot ->
                                if (idx > 0) {
                                    GlassDivider(Modifier.padding(vertical = 10.dp))
                                }
                                BatterySlotRow(slot = slot)
                            }
                        }
                    }
                }
            }

            if (station.currentFees.isNotEmpty() || station.feePeriods.isNotEmpty()) {
                item(key = "fee_card") {
                    StationFeeCard(station = station)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationHeroCard(
    station: StationSnapshotUi,
    distanceKm: Double?,
    readyCount: Int,
    chargingCount: Int,
    occupiedCount: Int,
    canOrder: Boolean,
    isCreatingOrder: Boolean,
    onOrderClick: () -> Unit,
    onEstimateEnergy: () -> Unit,
    isEstimating: Boolean,
    energyEstimate: com.shuto.happyvalley.niopowerswapassist.core.network.StraightLineEnergyEstimate?,
    onOpenPicker: () -> Unit,
    onNearest: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val onDark = Color.White
    val onDarkSecondary = Color.White.copy(alpha = 0.68f)
    val readyTint = Color(0xFF7DE2B0)
    NioCard(
        cornerRadius = 28.dp,
        backgroundColor = colors.stationNight,
        contentPadding = PaddingValues(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LivePulseDot(color = readyTint, size = 7.dp, isPulsing = station.isScannable)
            Spacer(Modifier.width(7.dp))
            Text(
                text = "换电站实况",
                color = onDarkSecondary,
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(Modifier.weight(1f))
            DarkCircleButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = "刷新换电站",
                onClick = onRefresh
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenPicker),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = station.stationName,
                color = onDark,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Outlined.ExpandMore,
                contentDescription = "切换换电站",
                tint = onDarkSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HeroChip(icon = Icons.Outlined.NearMe, label = "离车最近", onClick = onNearest)
            HeroChip(icon = Icons.Outlined.Map, label = "附近地图", onClick = onOpenPicker)
            HeroChip(icon = Icons.Outlined.Search, label = "搜索站点", onClick = onOpenPicker)
        }

        Spacer(Modifier.height(22.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.weight(1f)) {
                Text(
                    text = "$readyCount",
                    color = readyTint,
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-2.5).sp
                )
                Text(
                    text = " 块电池可换",
                    color = onDarkSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 13.dp)
                )
            }
            Icon(
                imageVector = Icons.Outlined.EvStation,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.22f),
                modifier = Modifier.size(58.dp)
            )
        }
        Text(
            text = "更新于 ${shortTime(station.capturedAt)}" + (distanceKm?.let { " · 距车 ${String.format(Locale.US, "%.1f", it)} km" } ?: ""),
            color = Color.White.copy(alpha = 0.42f),
            style = MaterialTheme.typography.labelSmall
        )

        station.statusText?.let { blocked ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = blocked,
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF3A2A12))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            )
        }
        if (station.statusTags.isNotEmpty() || station.notification != null) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                station.statusTags.forEach { tag ->
                    Text(
                        text = tag,
                        color = onDarkSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
            station.notification?.let {
                Text(it, color = tokens.amber, style = MaterialTheme.typography.labelSmall)
            }
        }

        if (station.vehiclesAhead != null || station.estimatedWaitMinutes != null) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                station.vehiclesAhead?.let {
                    Text("前方 $it 辆", color = if (it > 0) tokens.amber else readyTint, style = MaterialTheme.typography.labelSmall)
                }
                station.estimatedWaitMinutes?.let {
                    Text("预计等待 $it 分钟", color = onDarkSecondary, style = MaterialTheme.typography.labelSmall)
                }
                station.navigationCount?.let {
                    Text("导航中 $it 辆", color = Color.White.copy(alpha = 0.42f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        station.waitingDescription?.let {
            Text(it, color = Color.White.copy(alpha = 0.42f), style = MaterialTheme.typography.labelSmall)
        }

        Spacer(Modifier.height(16.dp))
        GlassButton(
            text = when {
                isCreatingOrder -> "正在创建订单…"
                station.statusText != null -> station.statusText
                !station.isScannable -> "暂不可换电"
                canOrder -> "发起换电"
                else -> "完成车控配置后下单"
            },
            onClick = if (!canOrder) onOpenSettings else onOrderClick,
            enabled = when {
                isCreatingOrder -> false
                station.statusText != null -> false
                !canOrder -> true
                else -> station.isScannable
            },
            modifier = Modifier.fillMaxWidth(),
            height = 52.dp,
            tone = GlassButtonTone.Primary,
            leadingIcon = Icons.Outlined.Bolt
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = energyEstimate?.let { est ->
                    val km = est.roadDistanceKm ?: est.straightLineDistanceKm
                    String.format(Locale.US, "%.1f km · 约 %.1f kWh", km, est.estimatedEnergyKwh ?: 0.0)
                } ?: "估算抵达电耗",
                color = Color.White.copy(alpha = 0.58f),
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = if (isEstimating) "计算中…" else "估算",
                color = Color.White.copy(alpha = 0.78f),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !isEstimating, onClick = onEstimateEnergy)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun HeroChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(14.dp))
        Text(label, color = Color.White.copy(alpha = 0.86f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun DarkCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun StationSummaryCard(chargingCount: Int, occupiedCount: Int, filteredCount: Int) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    NioCard(cornerRadius = 24.dp, contentPadding = PaddingValues(vertical = 14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SummaryMetric(Modifier.weight(1f), "$chargingCount", "充电中", tokens.amber)
            Box(Modifier.width(1.dp).height(38.dp).background(colors.cardStroke))
            SummaryMetric(Modifier.weight(1f), "$occupiedCount", "使用中", tokens.blue)
            Box(Modifier.width(1.dp).height(38.dp).background(colors.cardStroke))
            SummaryMetric(Modifier.weight(1f), "$filteredCount", "当前筛选", colors.textSecondary)
        }
    }
}

@Composable
private fun SummaryMetric(modifier: Modifier, value: String, label: String, tint: Color) {
    val colors = LocalGlassColors.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = colors.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(tint))
            Text(label, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun StationFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalGlassColors.current
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) colors.stationNight else colors.cardSurface, RoundedCornerShape(50))
            .border(
                1.dp,
                if (selected) Color.Transparent else colors.cardStroke,
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else colors.textSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
private fun BatterySlotRow(slot: BatterySlotModel) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val tint = when (slot.status) {
        BatterySlotStatus.READY -> tokens.green
        BatterySlotStatus.CHARGING -> tokens.amber
        BatterySlotStatus.OCCUPIED -> colors.textSecondary
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "#${slot.slotId}",
                        color = tint,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column {
                    Text(
                        text = "${slot.progressText} · ${slot.status.label}",
                        color = colors.textPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    val meta = buildList {
                        slot.remainingMinutes?.takeIf { it > 0 }?.let { add("预计还需 $it 分钟") }
                        slot.chargingTimeDesc?.takeIf { it.isNotBlank() }?.let { add(it) }
                        slot.productionDate?.let { add("出厂 $it") }
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            NioStatusPill(
                text = slot.progressText,
                tint = ClassicPalette.batteryTint(slot.chargingProgress, tokens)
            )
        }
        Spacer(Modifier.height(7.dp))
        GlassProgress(
            progress = (slot.chargingProgress / 100.0).toFloat().coerceIn(0f, 1f),
            tint = tint
        )
    }
}

@Composable
private fun StationFeeCard(station: StationSnapshotUi) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    // Re-evaluate the current period every 30 s (B7: it used to freeze until refresh).
    val nowMinute by produceState(initialValue = 0L) {
        while (true) {
            value = System.currentTimeMillis() / 60_000L
            delay(30_000L)
        }
    }
    val currentPeriod = remember(station, nowMinute) { station.currentPeriod() }
    val nextPeriod = remember(station, currentPeriod) { currentPeriod?.let { station.nextPeriod(it) } }
    NioCard {
        NioSectionHeader(
            title = "当前费率",
            subtitle = currentPeriod?.let { "当前时段 ${it.timePeriod}" } ?: "按站内实时费率"
        )
        val totalFee = currentPeriod?.totalItem ?: station.currentFees.firstOrNull { it.isTotal }
        val totalValue = totalFee?.fee?.toDoubleOrNull()
            ?: currentPeriod?.totalValue
            ?: station.currentFees.filterNot { it.isTotal }.mapNotNull { it.fee.toDoubleOrNull() }.sum()
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "${totalFee?.currency ?: "¥"}${String.format(Locale.US, "%.2f", totalValue)}",
                color = tokens.amber,
                fontSize = 32.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.8).sp
            )
            Text(
                text = " /${totalFee?.unit ?: "度"}",
                color = colors.textTertiary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(bottom = 5.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        StationFeeDayChart(periods = station.feePeriods, current = currentPeriod)
        Spacer(Modifier.height(8.dp))
        GlassDivider()
        Spacer(Modifier.height(6.dp))
        station.currentFees.filterNot { it.isTotal }.forEach { item ->
            NioMetricRow(
                label = item.name,
                value = "${item.currency}${item.fee}/${item.unit}".trim(),
                valueColor = colors.textPrimary
            )
        }
        nextPeriod?.let { nxt ->
            Spacer(Modifier.height(6.dp))
            val totalStr = nxt.totalValue?.let {
                String.format(Locale.US, "%s%.2f %s", nxt.totalItem?.currency ?: "¥", it, nxt.totalItem?.unit ?: "")
            } ?: ""
            Text("下一时段 ${nxt.timePeriod} $totalStr", color = tokens.blue, style = MaterialTheme.typography.bodySmall)
        }
        if (station.feePeriods.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            GlassDivider()
            Spacer(Modifier.height(8.dp))
            Text("全天分时价格表", color = colors.textSecondary, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            station.feePeriods.forEach { period ->
                val isActive = currentPeriod?.timePeriod == period.timePeriod
                val totalStr = period.totalValue?.let { String.format(Locale.US, "¥%.2f", it) } ?: "—"
                NioMetricRow(
                    label = if (isActive) "${period.timePeriod}（当前）" else period.timePeriod,
                    value = totalStr,
                    valueColor = if (isActive) tokens.green else colors.textPrimary
                )
            }
        }
        station.feeNotices.forEach { note ->
            Text(note, color = colors.textTertiary, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun StationFeeDayChart(periods: List<FeePeriodUi>, current: FeePeriodUi?) {
    if (periods.isEmpty()) return
    val colors = LocalGlassColors.current
    val tokens = LocalNioTokens.current
    val values = (0 until 24).map { hour ->
        periods.firstOrNull { it.contains(hour * 60) }?.totalValue ?: 0.0
    }
    val max = values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    Column(Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(54.dp)) {
            val gap = size.width / 24f * 0.22f
            val barWidth = size.width / 24f - gap
            values.forEachIndexed { hour, value ->
                val h = (value / max).toFloat().coerceIn(0.06f, 1f) * size.height
                val isCurrent = current?.contains(hour * 60) == true
                drawRoundRect(
                    color = if (isCurrent) tokens.amber else tokens.blue.copy(alpha = 0.45f),
                    topLeft = androidx.compose.ui.geometry.Offset(hour * size.width / 24f + gap / 2, size.height - h),
                    size = androidx.compose.ui.geometry.Size(barWidth, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2, barWidth / 2)
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("00:00", color = colors.textTertiary, style = MaterialTheme.typography.labelSmall)
            Text("当前时段高亮", color = tokens.amber, style = MaterialTheme.typography.labelSmall)
            Text("24:00", color = colors.textTertiary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun StationPickerSheetContent(
    state: StationUiState,
    onSelectNearest: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onLoadNearby: () -> Unit,
    onPickStation: (String) -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "picker-title") {
            Text(
                text = "选择换电站",
                color = colors.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        item(key = "picker-actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                GlassButton(
                    text = "自动匹配最近站",
                    onClick = onSelectNearest,
                    modifier = Modifier.weight(1f),
                    leadingIcon = Icons.Outlined.NearMe
                )
                GlassButton(
                    text = if (state.isLoadingNearby) "检索中…" else "车旁周边站",
                    onClick = onLoadNearby,
                    enabled = !state.isLoadingNearby,
                    modifier = Modifier.weight(1f),
                    leadingIcon = Icons.Outlined.LocationOn
                )
            }
        }
        if (!state.pickerErrorMessage.isNullOrBlank()) {
            item(key = "picker-error") {
                NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                    Text(state.pickerErrorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    GlassButton(
                        text = if (state.isLoadingNearby) "检索中…" else "重试周边站",
                        onClick = onLoadNearby,
                        enabled = !state.isLoadingNearby
                    )
                }
            }
        }
        item(key = "picker-search") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = state.searchQuery,
                    onValueChange = onQueryChange,
                    placeholder = "输入站名关键字（全国搜索）",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = if (state.isSearching) "搜…" else "搜索",
                    onClick = onSearchSubmit,
                    enabled = !state.isSearching,
                    height = 48.dp
                )
            }
        }

        state.vehicleLocation?.let { vehicle ->
            if (state.nearbyStations.isNotEmpty()) {
                item(key = "picker-map") {
                    val pins = state.nearbyStations.take(10).filter { it.latitude != 0.0 || it.longitude != 0.0 }
                        .mapIndexed { index, station ->
                            MapPin(
                                id = station.stationId,
                                title = station.name ?: station.stationId,
                                position = LatLon(station.latitude, station.longitude),
                                colorArgb = if (index == 0) 0xFF26855CL else 0xFF3D70B8L,
                                subtitle = String.format(Locale.US, "%.1f km", station.straightLineDistanceKm)
                            )
                        }
                    PlatformMapProvider.VehicleMapView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .clip(RoundedCornerShape(24.dp)),
                        center = vehicle,
                        polylines = emptyList(),
                        pins = pins,
                        onRecenterClick = onLoadNearby
                    )
                }
            }
        }

        if (state.searchResults.isNotEmpty()) {
            item(key = "search-header") {
                Text("搜索结果", color = tokens.blue, style = MaterialTheme.typography.titleSmall)
            }
            if (state.searchSource == "local") {
                item(key = "search-local-hint") {
                    Text(
                        text = "优先显示最近同步的站点；可查看下方「车辆周边站点」或搜索站名",
                        color = colors.textTertiary,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            items(state.searchResults, key = { "search-${it.stationId}" }) { item ->
                StationPickRow(item.name, item.address ?: item.stationId) { onPickStation(item.stationId) }
            }
        } else if (state.hasSearched && !state.isSearching) {
            item(key = "search-empty") {
                Text(
                    text = "未搜到匹配换电站，可尝试输入商圈或路名关键字",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (state.nearbyStations.isNotEmpty()) {
            item(key = "nearby-header") {
                Text("车辆周边站点", color = tokens.blue, style = MaterialTheme.typography.titleSmall)
            }
            items(state.nearbyStations, key = { "nearby-${it.stationId}" }) { item ->
                StationPickRow(
                    title = item.name ?: item.stationId,
                    subtitle = String.format(Locale.US, "约 %.1f km", item.straightLineDistanceKm)
                ) { onPickStation(item.stationId) }
            }
        } else if (state.hasLoadedNearby && !state.isLoadingNearby && state.pickerErrorMessage == null) {
            item(key = "nearby-empty") {
                Text(
                    text = "当前车辆视野内暂无返回周边换电站，可点击上方「车旁周边站」重试或使用名称搜索",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (state.savedStations.isNotEmpty()) {
            item(key = "saved-header") {
                Text("已同步换电站", color = colors.textSecondary, style = MaterialTheme.typography.titleSmall)
            }
            items(state.savedStations, key = { "saved-${it.stationId}" }) { item ->
                val distText = state.savedStationDistancesKm[item.stationId]?.let {
                    String.format(Locale.US, "约 %.1f km", it)
                }
                val detail = item.stationAddress?.takeIf { it.isNotBlank() } ?: item.stationId
                StationPickRow(item.stationName, listOfNotNull(distText, detail).joinToString(" · ")) {
                    onPickStation(item.stationId)
                }
            }
        }
    }
}

@Composable
private fun StationPickRow(title: String, subtitle: String, onClick: () -> Unit) {
    val colors = LocalGlassColors.current
    GlassBox(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        fill = colors.glassFillStrong,
        onClick = onClick
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun shortTime(iso: String): String {
    if (iso.isBlank()) return "--:--"
    return try {
        java.time.Instant.parse(iso)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
    } catch (_: Throwable) {
        "--:--"
    }
}
