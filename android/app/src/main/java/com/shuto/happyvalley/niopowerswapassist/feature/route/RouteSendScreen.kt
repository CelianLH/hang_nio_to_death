package com.shuto.happyvalley.niopowerswapassist.feature.route

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.network.PlannedRouteOption
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSendScreen(
    viewModel: RouteViewModel,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current

    var activePickerRole by remember { mutableStateOf<RoutePointRole?>(null) }

    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) viewModel.initialize()
    }

    state.activePopup?.let { popup ->
        AlertDialog(
            onDismissRequest = viewModel::dismissPopup,
            title = { Text("车机路线确认") },
            text = { Text(popup.content ?: "请确认是否继续将路线发送至车机") },
            confirmButton = {
                val rightAction = popup.rightBtnAction
                if (!popup.rightBtnText.isNullOrBlank() && rightAction != null) {
                    Button(onClick = { viewModel.confirmPopupChoice(rightAction) }) {
                        Text(popup.rightBtnText)
                    }
                } else {
                    Button(onClick = viewModel::dismissPopup) { Text("确定") }
                }
            },
            dismissButton = {
                val leftAction = popup.leftBtnAction
                if (!popup.leftBtnText.isNullOrBlank() && leftAction != null) {
                    TextButton(onClick = { viewModel.confirmPopupChoice(leftAction) }) {
                        Text(popup.leftBtnText)
                    }
                }
            }
        )
    }

    activePickerRole?.let { role ->
        ModalBottomSheet(onDismissRequest = { activePickerRole = null }) {
            PoiPickerSheetContent(
                role = role,
                state = state,
                onQueryChange = viewModel::updatePoiQuery,
                onSearch = viewModel::searchPoi,
                onPickPoi = { poi ->
                    viewModel.applyPoint(role, poi)
                    activePickerRole = null
                },
                onSaveFavorite = viewModel::saveFavorite,
                onDeleteFavorite = viewModel::deleteFavorite
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.isConfigured) {
            item {
                NioCard {
                    NioSectionHeader(title = "尚未配置后端", subtitle = "配置后端后即可规划路线并一键发送至车机")
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("前往配置")
                    }
                }
            }
            return@LazyColumn
        }

        if (state.isEndpointUnsupported) {
            item {
                NioCard(backgroundColor = tokens.amber.copy(alpha = 0.12f)) {
                    Text(
                        text = "当前账号/车型暂不支持「规划发车机」接口（上游返回 HTTP 404）。蔚来主线车型可用，乐道平台发车机路由待后续实测适配。",
                        color = tokens.amber,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item {
                NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                    Text(state.errorMessage.orEmpty(), color = tokens.red, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        state.switchOutcome?.let { sw ->
            if (!sw.enabled) {
                item {
                    NioCard(backgroundColor = tokens.amber.copy(alpha = 0.12f)) {
                        Text(
                            text = "上游当前未开启发送到车机功能开关（enabled=false），仍可预览路线规划。",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.amber
                        )
                    }
                }
            }
        }

        // Composer Card
        item {
            NioCard {
                NioSectionHeader(
                    title = "路线编排",
                    subtitle = "坐标自动对齐车机，可组合起点 / 途经点 / 目的地",
                    trailing = {
                        NioStatusPill(
                            text = if (state.customOrigin == null) "车位出发" else "自定义起点",
                            tint = tokens.blue
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("起点", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                        Text(
                            text = state.customOrigin?.name ?: "使用车辆当前位置",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = tokens.textPrimary
                        )
                    }
                    if (state.customOrigin != null) {
                        IconButton(onClick = viewModel::clearOrigin) {
                            Icon(Icons.Outlined.Close, contentDescription = "清除起点")
                        }
                    }
                    OutlinedButton(onClick = { activePickerRole = RoutePointRole.ORIGIN }) {
                        Text("修改起点")
                    }
                }

                if (state.waypoints.isNotEmpty()) {
                    HorizontalDivider(color = tokens.hairline, modifier = Modifier.padding(vertical = 8.dp))
                    state.waypoints.forEachIndexed { idx, wp ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "途经 ${idx + 1}：${wp.name}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            if (idx > 0) {
                                IconButton(onClick = { viewModel.moveWaypointUp(idx) }) {
                                    Icon(Icons.Outlined.ArrowUpward, contentDescription = "上移途经点")
                                }
                            }
                            IconButton(onClick = { viewModel.removeWaypoint(idx) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "移除途经点")
                            }
                        }
                    }
                }

                HorizontalDivider(color = tokens.hairline, modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("目的地", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                        Text(
                            text = state.destination?.name ?: "请选择目的地",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = if (state.destination == null) tokens.amber else tokens.textPrimary
                        )
                    }
                    Button(onClick = { activePickerRole = RoutePointRole.DESTINATION }) {
                        Text(if (state.destination == null) "选择终点" else "更换终点")
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自动规划沿途加电/换电站", style = MaterialTheme.typography.bodyMedium, color = tokens.textPrimary)
                    Switch(
                        checked = state.includeChargeStops,
                        onCheckedChange = viewModel::setIncludeChargeStops
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { activePickerRole = RoutePointRole.WAYPOINT },
                        enabled = state.waypoints.size < 5,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("添加途经点", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = viewModel::planNow,
                        enabled = state.canPlanOrSend && !state.isPlanning,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Route, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.isPlanning) "规划中…" else "重新规划", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = viewModel::sendToVehicle,
                    enabled = state.canPlanOrSend && !state.isSending && !state.isPlanning,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isSending) "正在发送至车机…" else "一键发送路线到车机")
                }
            }
        }

        // Send Feedback Card
        state.sendOutcome?.takeIf { it.popupMessage == null }?.let { outcome ->
            item {
                val summary = outcome.plannedRoute
                NioCard(backgroundColor = tokens.green.copy(alpha = 0.12f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = tokens.green)
                        Text(
                            text = outcome.toastMsg ?: "已发送至车机（${outcome.status}）",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = tokens.green
                        )
                    }
                    if (summary != null) {
                        Spacer(Modifier.height(8.dp))
                        summary.tagDesc?.let { NioMetricRow("方案标签", it) }
                        summary.driveDistanceDesc?.let { NioMetricRow("总里程", it) }
                        summary.planDurationDesc?.let { NioMetricRow("预计耗时", it) }
                        if (summary.chargeStationNames.isNotEmpty()) {
                            NioMetricRow("沿途补能站", summary.chargeStationNames.joinToString("、"))
                        }
                    }
                }
            }
        }

        // Planned Route Options
        if (state.plans.isNotEmpty()) {
            item {
                Text("可选规划方案（点击选择后发送）", style = MaterialTheme.typography.titleSmall, color = tokens.textSecondary)
            }
            items(state.plans.size) { index ->
                PlannedOptionCard(
                    plan = state.plans[index],
                    selected = index == state.selectedPlanIndex,
                    onSelect = { viewModel.selectPlan(index) }
                )
            }
        }
    }
}

@Composable
private fun PlannedOptionCard(
    plan: PlannedRouteOption,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val tokens = LocalNioTokens.current
    Surface(
        onClick = onSelect,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) tokens.blue.copy(alpha = 0.12f) else tokens.surface,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) tokens.blue else tokens.hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = plan.tagDesc ?: "推荐方案",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (selected) tokens.blue else tokens.textPrimary
                )
                if (plan.hasRisk == true) {
                    NioStatusPill("电量提示", tokens.amber, Icons.Outlined.WarningAmber)
                }
            }
            val summaryText = listOfNotNull(
                plan.driveDistanceDesc,
                plan.planDurationDesc ?: plan.driveDurationDesc,
                plan.chargeDesc,
                plan.tollChargeDesc
            ).joinToString(" · ")
            if (summaryText.isNotBlank()) {
                Text(summaryText, style = MaterialTheme.typography.bodyMedium, color = tokens.textSecondary)
            }
            if (plan.chargeStations.isNotEmpty()) {
                Text(
                    text = "补能建议：${plan.chargeStations.joinToString(" → ") { it.name }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.green
                )
            }
            plan.steps.take(4).forEach { step ->
                val detail = listOfNotNull(
                    step.distanceDesc,
                    step.remainSoc?.let { "剩余 SOC $it%" }
                ).joinToString(" · ")
                Text(
                    text = "• ${step.title}" + (if (detail.isNotBlank()) "（$detail）" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (step.riskMsg != null) tokens.amber else tokens.textSecondary
                )
            }
        }
    }
}

@Composable
private fun PoiPickerSheetContent(
    role: RoutePointRole,
    state: RouteUiState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onPickPoi: (SendRoutePoiInput) -> Unit,
    onSaveFavorite: (SendRoutePoiInput) -> Unit,
    onDeleteFavorite: (String) -> Unit
) {
    val tokens = LocalNioTokens.current
    val roleLabel = when (role) {
        RoutePointRole.ORIGIN -> "选择出发起点"
        RoutePointRole.WAYPOINT -> "添加途经点"
        RoutePointRole.DESTINATION -> "选择目的地"
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "poi-title") {
            Text(roleLabel, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = tokens.textPrimary)
        }
        item(key = "poi-search") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.poiQuery,
                    onValueChange = onQueryChange,
                    label = { Text("输入地名 / 商场 / 公司关键字") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onSearch, enabled = !state.isSearchingPoi) {
                    Text(if (state.isSearchingPoi) "搜…" else "搜索")
                }
            }
        }

        state.vehicleLocation?.let { loc ->
            item(key = "poi-vehicle-loc") {
                OutlinedButton(
                    onClick = {
                        onPickPoi(
                            SendRoutePoiInput(
                                name = "车辆当前位置",
                                latitude = loc.latitude,
                                longitude = loc.longitude
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("使用当前车辆坐标")
                }
            }
        }

        if (state.poiSearchResults.isNotEmpty()) {
            item(key = "poi-search-header") { Text("搜索结果", style = MaterialTheme.typography.titleSmall, color = tokens.blue) }
            items(state.poiSearchResults, key = { it.id }) { item ->
                val poi = SendRoutePoiInput(
                    name = item.name,
                    address = item.address,
                    latitude = item.position.latitude,
                    longitude = item.position.longitude
                )
                Surface(
                    onClick = { onPickPoi(poi) },
                    shape = MaterialTheme.shapes.small,
                    color = tokens.surfaceSecondary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = tokens.textPrimary)
                            Text(item.address, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, maxLines = 2)
                        }
                        IconButton(onClick = { onSaveFavorite(poi) }) {
                            Icon(Icons.Outlined.BookmarkBorder, contentDescription = "收藏地点")
                        }
                    }
                }
            }
        }

        if (state.favoritePois.isNotEmpty()) {
            item(key = "poi-fav-header") { Text("常用收藏地点", style = MaterialTheme.typography.titleSmall, color = tokens.green) }
            items(state.favoritePois, key = { it.id }) { fav ->
                Surface(
                    onClick = {
                        onPickPoi(
                            SendRoutePoiInput(
                                name = fav.name,
                                address = fav.address,
                                latitude = fav.latitude,
                                longitude = fav.longitude,
                                resourceId = fav.resourceId,
                                stationType = fav.stationType
                            )
                        )
                    },
                    shape = MaterialTheme.shapes.small,
                    color = tokens.surfaceSecondary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(fav.name, style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary)
                            fav.address?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary, maxLines = 1) }
                        }
                        IconButton(onClick = { onDeleteFavorite(fav.id) }) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除收藏")
                        }
                    }
                }
            }
        }

        val validStations = state.savedStations.filter { it.latitude != null && it.longitude != null }
        if (validStations.isNotEmpty()) {
            item(key = "poi-stations-header") { Text("已知换电站", style = MaterialTheme.typography.titleSmall, color = tokens.textSecondary) }
            items(validStations, key = { "st-${it.stationId}" }) { station ->
                Surface(
                    onClick = {
                        onPickPoi(
                            SendRoutePoiInput(
                                name = station.stationName,
                                address = station.stationAddress,
                                latitude = station.latitude!!,
                                longitude = station.longitude!!,
                                resourceId = station.stationId,
                                stationType = "resource"
                            )
                        )
                    },
                    shape = MaterialTheme.shapes.small,
                    color = tokens.surfaceSecondary,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.EvStation, contentDescription = null, tint = tokens.blue)
                        Column {
                            Text(station.stationName, style = MaterialTheme.typography.bodyLarge, color = tokens.textPrimary)
                            station.stationAddress?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary) }
                        }
                    }
                }
            }
        }
    }
}
