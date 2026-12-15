package com.shuto.happyvalley.niopowerswapassist.feature.station

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ClassicPalette
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotModel
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotStatus
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StationScreen(
    viewModel: StationViewModel,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current

    var showPickerSheet by remember { mutableStateOf(false) }
    var showConfirmOrder by remember { mutableStateOf(false) }

    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) {
            viewModel.ensureLoaded()
        }
    }

    LaunchedEffect(showPickerSheet) {
        if (showPickerSheet) {
            viewModel.onPickerOpened()
        }
    }

    if (showConfirmOrder && state.station != null) {
        val current = state.station!!
        AlertDialog(
            onDismissRequest = { showConfirmOrder = false },
            title = { Text("确认创建真实换电订单") },
            text = {
                Text("将为「${current.stationName}」创建真实换电排队订单。请求单飞发送且不自动重试，请在确认需要换电后下单。")
            },
            confirmButton = {
                Button(onClick = {
                    showConfirmOrder = false
                    viewModel.createSwapOrder(current.stationId)
                }) { Text("确认下单") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmOrder = false }) { Text("取消") }
            }
        )
    }

    state.createdOrder?.let { order ->
        AlertDialog(
            onDismissRequest = viewModel::dismissOrderOutcome,
            title = { Text("换电订单已创建") },
            text = { Text("订单号：${order.orderId}\n目标电池层级：${order.requestedBatteryCapLevel}") },
            confirmButton = {
                Button(onClick = viewModel::dismissOrderOutcome) { Text("确定") }
            }
        )
    }

    if (showPickerSheet) {
        ModalBottomSheet(onDismissRequest = { showPickerSheet = false }) {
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

    PullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = viewModel::refreshStation,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.isConfigured) {
                item(key = "not_configured") {
                    NioCard {
                        NioSectionHeader(title = "尚未配置后端", subtitle = "完成后端与账号绑定后可实时查看附近换电站")
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                            Text("前往配置")
                        }
                    }
                }
                return@LazyColumn
            }

            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                        Text(state.errorMessage.orEmpty(), color = tokens.red, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            // Station selector bar
            item(key = "selector_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showPickerSheet = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("切换 / 搜索站点", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = viewModel::switchToNearest,
                        enabled = state.isUsingSelectedStation || state.station == null,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Outlined.NearMe, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("最近站", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (quickStations.isNotEmpty() && (state.nearbyStations.isNotEmpty() || quickStations.size > 1)) {
                item(key = "quick_station_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickStations.forEach { (stationId, label) ->
                            FilterChip(
                                selected = state.station?.stationId == stationId,
                                onClick = { viewModel.selectStation(stationId) },
                                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            }

            val station = state.station
            if (station == null) {
                item(key = "empty_station") {
                    NioCard {
                        NioSectionHeader(title = "暂无换电站快照", subtitle = "点击右上或下拉刷新读取最近换电站")
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = viewModel::switchToNearest, modifier = Modifier.fillMaxWidth()) {
                            Text("读取最近换电站")
                        }
                    }
                }
                return@LazyColumn
            }

            // Station Summary Card
            item(key = "station_header") {
                val resolvedDistanceKm = station.distanceKm
                    ?: state.nearbyStations.firstOrNull { it.stationId == station.stationId }?.straightLineDistanceKm
                    ?: state.savedStationDistancesKm[station.stationId]
                StationHeaderCard(
                    station = station,
                    distanceKm = resolvedDistanceKm,
                    readyCount = state.readyCount,
                    chargingCount = state.chargingCount,
                    occupiedCount = state.occupiedCount,
                    canOrder = state.isControlConfigured && !state.isCreatingOrder,
                    onOrderClick = { showConfirmOrder = true },
                    onEstimateEnergy = viewModel::estimateEnergyToCurrentStation,
                    isEstimating = state.isEstimatingEnergy,
                    energyEstimate = state.energyEstimate
                )
            }

            // Capacity Filter Chips (60/85 kWh ONVO + NIO 70/75/100/102/150 kWh)
            item(key = "battery_filter") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    state.filterOptions.forEach { option ->
                        FilterChip(
                            selected = state.preferredBatteryType == option,
                            onClick = { viewModel.selectBatteryFilter(option) },
                            label = { Text(option) }
                        )
                    }
                }
            }

            // Battery Slot Groups
            if (state.groupedBatteries.isEmpty()) {
                item(key = "empty_batteries") {
                    NioCard {
                        Text(
                            text = "当前筛选规格（${state.preferredBatteryType}）下暂无电池槽位数据，可切换为「全部」查看站内所有电池。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = tokens.textSecondary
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
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = tokens.green
                                    )
                                }
                            )
                            Spacer(Modifier.height(10.dp))
                            slots.forEachIndexed { idx, slot ->
                                if (idx > 0) HorizontalDivider(color = tokens.hairline, modifier = Modifier.padding(vertical = 8.dp))
                                BatterySlotRow(slot = slot)
                            }
                        }
                    }
                }
            }

            // Fee Schedule Card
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
private fun StationHeaderCard(
    station: StationSnapshotUi,
    distanceKm: Double?,
    readyCount: Int,
    chargingCount: Int,
    occupiedCount: Int,
    canOrder: Boolean,
    onOrderClick: () -> Unit,
    onEstimateEnergy: () -> Unit,
    isEstimating: Boolean,
    energyEstimate: com.shuto.happyvalley.niopowerswapassist.core.network.StraightLineEnergyEstimate?
) {
    val tokens = LocalNioTokens.current
    NioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = station.stationName,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = tokens.textPrimary
                )
                distanceKm?.let { km ->
                    Text(
                        text = String.format(Locale.US, "距车 %.1f km", km),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            NioStatusPill(
                text = if (station.isScannable) "可换电服务" else "维护/暂停",
                tint = if (station.isScannable) tokens.green else tokens.red
            )
        }

        if (station.statusTags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                station.statusTags.forEach { tag ->
                    NioStatusPill(text = tag, tint = tokens.blue)
                }
            }
        }

        station.notification?.let { notice ->
            Spacer(Modifier.height(8.dp))
            Text(notice, style = MaterialTheme.typography.bodySmall, color = tokens.amber)
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatBadge(Modifier.weight(1f), "可换满电", "$readyCount 块", tokens.green)
            StatBadge(Modifier.weight(1f), "充电中", "$chargingCount 块", tokens.amber)
            StatBadge(Modifier.weight(1f), "占用/空仓", "$occupiedCount 仓", tokens.textSecondary)
        }

        Spacer(Modifier.height(10.dp))
        station.vehiclesAhead?.let { NioMetricRow("前方排队", "$it 辆", if (it > 0) tokens.amber else tokens.green) }
        station.estimatedWaitMinutes?.let { NioMetricRow("预计排队时间", "$it 分钟") }
        station.navigationCount?.let { NioMetricRow("正在导航前往", "$it 辆车") }
        station.waitingDescription?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
        }

        energyEstimate?.let { est ->
            Spacer(Modifier.height(8.dp))
            val roadKm = est.roadDistanceKm ?: est.straightLineDistanceKm
            val kwhText = est.estimatedEnergyKwh?.let { String.format(Locale.US, "约 %.2f kWh", it) } ?: "待更多行程采样"
            NioMetricRow(
                label = if (est.roadDistanceKm != null) "路程与预计电耗" else "直线与预计电耗",
                value = String.format(Locale.US, "%.1f km · %s", roadKm, kwhText),
                valueColor = tokens.blue
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onEstimateEnergy,
                enabled = !isEstimating,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isEstimating) "计算中…" else "估算抵达电耗", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (canOrder) {
                Button(
                    onClick = onOrderClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("一键换电下单", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun StatBadge(modifier: Modifier, label: String, value: String, color: androidx.compose.ui.graphics.Color) {
    val tokens = LocalNioTokens.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = tokens.surfaceSecondary
    ) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = color)
            Text(label, style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
        }
    }
}

@Composable
private fun BatterySlotRow(slot: BatterySlotModel) {
    val tokens = LocalNioTokens.current
    val tint = when (slot.status) {
        BatterySlotStatus.READY -> tokens.green
        BatterySlotStatus.CHARGING -> tokens.amber
        BatterySlotStatus.OCCUPIED -> tokens.textSecondary
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "#${slot.slotId}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = tint
                    )
                }
                Column {
                    Text(
                        text = "${slot.progressText} · ${slot.status.label}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = tokens.textPrimary
                    )
                    val meta = buildList {
                        slot.remainingMinutes?.takeIf { it > 0 }?.let { add("预计还需 $it 分钟") }
                        slot.chargingTimeDesc?.takeIf { it.isNotBlank() }?.let { add(it) }
                        slot.productionDate?.let { add("出厂 $it") }
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                    }
                }
            }
            NioStatusPill(text = slot.progressText, tint = ClassicPalette.batteryTint(slot.chargingProgress, tokens))
        }
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = { (slot.chargingProgress / 100.0).toFloat().coerceIn(0f, 1f) },
            color = tint,
            trackColor = tokens.surfaceSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun StationFeeCard(station: StationSnapshotUi) {
    val tokens = LocalNioTokens.current
    val currentPeriod = remember(station) { station.currentPeriod() }
    val nextPeriod = remember(station, currentPeriod) { currentPeriod?.let { station.nextPeriod(it) } }
    NioCard {
        NioSectionHeader(
            title = "当前计费标准",
            subtitle = currentPeriod?.let { "当前时段 ${it.timePeriod}" }
        )
        Spacer(Modifier.height(8.dp))
        station.currentFees.forEach { item ->
            NioMetricRow(
                label = item.name,
                value = "${item.currency}${item.fee} ${item.unit}".trim(),
                valueColor = if (item.isTotal) tokens.blue else tokens.textPrimary
            )
        }
        nextPeriod?.let { nxt ->
            Spacer(Modifier.height(6.dp))
            val totalStr = nxt.totalValue?.let { String.format(Locale.US, "%s%.2f %s", nxt.totalItem?.currency ?: "¥", it, nxt.totalItem?.unit ?: "") } ?: ""
            Text(
                text = "下一时段 ${nxt.timePeriod} $totalStr",
                style = MaterialTheme.typography.bodySmall,
                color = tokens.blue
            )
        }
        if (station.feePeriods.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("全天分时价格表", style = MaterialTheme.typography.labelLarge, color = tokens.textSecondary)
            Spacer(Modifier.height(4.dp))
            station.feePeriods.forEach { period ->
                val isActive = currentPeriod?.timePeriod == period.timePeriod
                val totalStr = period.totalValue?.let { String.format(Locale.US, "¥%.2f", it) } ?: "—"
                NioMetricRow(
                    label = if (isActive) "${period.timePeriod}（当前）" else period.timePeriod,
                    value = totalStr,
                    valueColor = if (isActive) tokens.green else tokens.textPrimary
                )
            }
        }
        station.feeNotices.forEach { note ->
            Text(note, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, modifier = Modifier.padding(top = 4.dp))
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
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "picker-title") {
            Text(
                text = "选择或搜索换电站",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = tokens.textPrimary
            )
        }
        item(key = "picker-actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onSelectNearest,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.NearMe, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("自动匹配最近站", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onLoadNearby,
                    enabled = !state.isLoadingNearby,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isLoadingNearby) "检索中…" else "车旁周边站", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!state.pickerErrorMessage.isNullOrBlank()) {
            item(key = "picker-error") {
                NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                    Text(
                        text = state.pickerErrorMessage.orEmpty(),
                        color = tokens.red,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onLoadNearby,
                        enabled = !state.isLoadingNearby
                    ) {
                        Text(if (state.isLoadingNearby) "检索中…" else "重试周边站")
                    }
                }
            }
        }
        item(key = "picker-search") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = onQueryChange,
                    label = { Text("输入站名关键字（全国搜索）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onSearchSubmit, enabled = !state.isSearching) {
                    Text(if (state.isSearching) "搜…" else "搜索")
                }
            }
        }
        if (state.searchResults.isNotEmpty()) {
            item(key = "search-header") {
                Text("搜索结果", style = MaterialTheme.typography.titleSmall, color = tokens.blue)
            }
            if (state.searchSource == "local") {
                item(key = "search-local-hint") {
                    Text(
                        text = "后端优先返回已缓存站点；可查看下方「车辆周边站点」或输入更具体站名（商圈/路名）触发云端搜索",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
            }
            items(state.searchResults, key = { "search-${it.stationId}" }) { item ->
                StationPickRow(item.name, item.address ?: item.stationId) {
                    onPickStation(item.stationId)
                }
            }
        } else if (state.hasSearched && !state.isSearching) {
            item(key = "search-empty") {
                Text(
                    text = "未搜到匹配换电站，可尝试输入商圈或路名关键字",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
        }
        if (state.nearbyStations.isNotEmpty()) {
            item(key = "nearby-header") {
                Text("车辆周边站点", style = MaterialTheme.typography.titleSmall, color = tokens.blue)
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
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
        }
        if (state.savedStations.isNotEmpty()) {
            item(key = "saved-header") {
                Text("后端记录换电站", style = MaterialTheme.typography.titleSmall, color = tokens.textSecondary)
            }
            items(state.savedStations, key = { "saved-${it.stationId}" }) { item ->
                val distText = state.savedStationDistancesKm[item.stationId]?.let {
                    String.format(Locale.US, "约 %.1f km", it)
                }
                val detail = item.stationAddress?.takeIf { it.isNotBlank() } ?: item.stationId
                val subtitle = listOfNotNull(distText, detail).joinToString(" · ")
                StationPickRow(item.stationName, subtitle) {
                    onPickStation(item.stationId)
                }
            }
        }
    }
}

@Composable
private fun StationPickRow(title: String, subtitle: String, onClick: () -> Unit) {
    val tokens = LocalNioTokens.current
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = tokens.surfaceSecondary,
        border = if (tokens.cardBorderWidth > 0.dp) BorderStroke(1.dp, tokens.hairline) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = tokens.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
        }
    }
}
