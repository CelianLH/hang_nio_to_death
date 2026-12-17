package com.shuto.happyvalley.niopowerswapassist.feature.route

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBottomSheet
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDivider
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassIconButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSwitch
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextField
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.SavedRoutePreset
import com.shuto.happyvalley.niopowerswapassist.core.network.PlannedRouteOption
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput

@Composable
fun RouteSendScreen(
    viewModel: RouteViewModel,
    onOpenSettings: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current

    var activePickerRole by remember { mutableStateOf<RoutePointRole?>(null) }
    var showSavePreset by remember { mutableStateOf(false) }
    var presetName by remember { mutableStateOf("") }
    var renamingPreset by remember { mutableStateOf<SavedRoutePreset?>(null) }
    var renameText by remember { mutableStateOf("") }

    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) viewModel.initialize()
    }

    state.activePopup?.let { popup ->
        val rightAction = popup.rightBtnAction
        val leftAction = popup.leftBtnAction
        GlassDialog(
            onDismissRequest = viewModel::dismissPopup,
            title = "车机路线确认",
            confirmText = popup.rightBtnText?.takeIf { it.isNotBlank() } ?: "确定",
            onConfirm = {
                if (rightAction != null) viewModel.confirmPopupChoice(rightAction)
                else viewModel.dismissPopup()
            },
            dismissText = popup.leftBtnText?.takeIf { it.isNotBlank() && leftAction != null },
            onDismiss = {
                if (leftAction != null) viewModel.confirmPopupChoice(leftAction)
                else viewModel.dismissPopup()
            }
        ) {
            Text(
                text = popup.content ?: "请确认是否继续将路线发送至车机",
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "路线只会发送一次，客户端不会自动重试。",
                color = colors.textTertiary,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }

    if (renamingPreset != null) {
        GlassDialog(
            onDismissRequest = { renamingPreset = null },
            title = "重命名常用路线",
            confirmText = "保存",
            onConfirm = {
                renamingPreset?.let { viewModel.renamePreset(it.id, renameText) }
                renamingPreset = null
            }
        ) {
            GlassTextField(
                value = renameText,
                onValueChange = { renameText = it },
                placeholder = "路线名称",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (showSavePreset) {
        GlassDialog(
            onDismissRequest = { showSavePreset = false },
            title = "保存为常用路线",
            confirmText = "保存",
            onConfirm = {
                showSavePreset = false
                viewModel.saveCurrentAsPreset(presetName)
            },
            dismissText = "取消",
            onDismiss = { showSavePreset = false }
        ) {
            GlassTextField(
                value = presetName,
                onValueChange = { presetName = it },
                label = "路线名称",
                placeholder = state.destination?.name ?: "例如：公司回家",
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "最多保存 12 条常用路线，点击卡片载入，点击纸飞机一键发送。",
                color = colors.textTertiary,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }

    activePickerRole?.let { role ->
        GlassBottomSheet(onDismissRequest = { activePickerRole = null }) {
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.isConfigured) {
            item {
                NioCard {
                    NioSectionHeader(title = "尚未完成服务配置", subtitle = "完成配置后即可规划路线并发送至车机")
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

        item(key = "switch") {
            val sw = state.switchOutcome
            val text = when {
                state.isLoadingSwitch -> "正在检查车机接收开关…"
                sw == null -> "车机接收状态未知"
                sw.enabled -> "车机路线接收已开启"
                else -> "当前车辆暂不支持路线发送"
            }
            NioCard(backgroundColor = if (sw?.enabled == true) colors.green.copy(alpha = 0.1f) else colors.amber.copy(alpha = 0.12f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = if (sw?.enabled == true) tokens.green else tokens.amber)
                    Text(text, color = if (sw?.enabled == true) tokens.green else tokens.amber, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.weight(1f))
                    GlassTextButton(text = "重新检查", onClick = viewModel::refreshSwitch)
                }
            }
        }

        if (state.isEndpointUnsupported) {
            item(key = "unsupported") {
                NioCard(backgroundColor = colors.amber.copy(alpha = 0.12f)) {
                    Text(
                        "当前账号或车型暂不支持路线发送。",
                        color = tokens.amber,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (state.sendResultUnknown) {
            item(key = "result_unknown") {
                NioCard(backgroundColor = colors.amber.copy(alpha = 0.12f)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = tokens.amber, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text("发送结果未知", color = tokens.amber, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "连接中断或请求超时，无法确认车机是否已收到路线。请先到车机导航界面确认，确认前不要重复发送。",
                                color = colors.textSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    GlassTextButton(text = "我已确认", onClick = viewModel::acknowledgeUnknownSendResult)
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item(key = "error") {
                NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                    Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (state.presets.isNotEmpty()) {
            item(key = "presets") {
                NioCard {
                    NioSectionHeader(
                        title = "常用路线",
                        subtitle = "点卡片载入 · 点纸飞机一键发车机"
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(state.presets, key = { it.id }) { preset ->
                            PresetCard(
                                preset = preset,
                                onLoad = { viewModel.loadPreset(preset) },
                                onSend = { viewModel.sendPreset(preset) },
                                onRename = {
                                    renamingPreset = preset
                                    renameText = preset.name
                                },
                                onDelete = { viewModel.deletePreset(preset.id) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "composer") {
            NioCard {
                NioSectionHeader(
                    title = "路线编排",
                    subtitle = "起点 / 最多 10 个途经点 / 目的地",
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            NioStatusPill(
                                text = if (state.customOrigin == null) "车位出发" else "自定义起点",
                                tint = tokens.blue
                            )
                            GlassTextButton(
                                text = "存为常用",
                                onClick = {
                                    presetName = state.destination?.name ?: ""
                                    showSavePreset = true
                                },
                                enabled = state.destination != null
                            )
                        }
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("起点", color = colors.textTertiary, style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = state.customOrigin?.name ?: "使用车辆当前位置",
                            color = colors.textPrimary,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (state.customOrigin != null) {
                        GlassIconButton(
                            icon = Icons.Outlined.Close,
                            contentDescription = "清除起点",
                            onClick = viewModel::clearOrigin,
                            size = 36.dp
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    GlassButton(
                        text = "修改起点",
                        onClick = { activePickerRole = RoutePointRole.ORIGIN },
                        height = 42.dp
                    )
                }

                if (state.waypoints.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    GlassDivider()
                    state.waypoints.forEachIndexed { idx, wp ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "途经 ${idx + 1}：${wp.name}",
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (idx > 0) {
                                GlassIconButton(
                                    icon = Icons.Outlined.ArrowUpward,
                                    contentDescription = "上移途经点",
                                    onClick = { viewModel.moveWaypointUp(idx) },
                                    size = 34.dp
                                )
                            }
                            if (idx < state.waypoints.lastIndex) {
                                GlassIconButton(
                                    icon = Icons.Outlined.ArrowDownward,
                                    contentDescription = "下移途经点",
                                    onClick = { viewModel.moveWaypointDown(idx) },
                                    size = 34.dp
                                )
                            }
                            if (state.destination != null) {
                                GlassIconButton(
                                    icon = Icons.Outlined.SwapVert,
                                    contentDescription = "与终点互换",
                                    onClick = { viewModel.swapWaypointWithDestination(idx) },
                                    size = 34.dp
                                )
                            }
                            GlassIconButton(
                                icon = Icons.Outlined.DeleteOutline,
                                contentDescription = "移除途经点",
                                onClick = { viewModel.removeWaypoint(idx) },
                                size = 34.dp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                GlassDivider()
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("目的地", color = colors.textTertiary, style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = state.destination?.name ?: "请选择目的地",
                            color = if (state.destination == null) tokens.amber else colors.textPrimary,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    GlassButton(
                        text = if (state.destination == null) "选择终点" else "更换终点",
                        onClick = { activePickerRole = RoutePointRole.DESTINATION },
                        tone = if (state.destination == null) GlassButtonTone.Primary else GlassButtonTone.Secondary,
                        height = 42.dp
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("自动规划沿途加电 / 换电站", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (state.includeChargeStops) "发送前会自动规划沿途补能站" else "发送前会规划路线，但不自动添加补能站",
                            color = colors.textTertiary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    GlassSwitch(
                        checked = state.includeChargeStops,
                        onCheckedChange = viewModel::setIncludeChargeStops
                    )
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassButton(
                        text = if (state.waypoints.size >= 10) "已添加 10 / 10" else "添加途经点",
                        onClick = { activePickerRole = RoutePointRole.WAYPOINT },
                        enabled = state.waypoints.size < 10,
                        modifier = Modifier.weight(1f),
                        leadingIcon = Icons.Outlined.AddLocationAlt
                    )
                    GlassButton(
                        text = if (state.isPlanning) "规划中…" else "重新规划",
                        onClick = viewModel::planNow,
                        enabled = state.canPlanOrSend && !state.isPlanning,
                        modifier = Modifier.weight(1f),
                        leadingIcon = Icons.Outlined.Route
                    )
                }

                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = when {
                        state.isSending -> "正在发送至车机…"
                        state.isPlanning -> "正在规划加电路线…"
                        state.plans.isNotEmpty() -> "发送规划路线到车机"
                        else -> "自动规划并发送到车机"
                    },
                    onClick = viewModel::sendToVehicle,
                    enabled = state.canPlanOrSend && !state.isSending && !state.isPlanning && !state.sendResultUnknown,
                    modifier = Modifier.fillMaxWidth(),
                    tone = GlassButtonTone.Primary,
                    leadingIcon = Icons.Outlined.Navigation
                )
            }
        }

        state.sendOutcome?.takeIf { it.popupMessage == null }?.let { outcome ->
            item(key = "outcome") {
                val summary = outcome.plannedRoute
                NioCard(backgroundColor = colors.green.copy(alpha = 0.12f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = tokens.green)
                        Text(
                            text = outcome.toastMsg ?: "已发送至车机（${outcome.status}）",
                            color = tokens.green,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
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
                    Text(
                        "蔚来云端已受理，请在车机导航界面确认接收结果。",
                        color = colors.textTertiary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }

        if (state.plans.isNotEmpty()) {
            item(key = "plans-header") {
                Text(
                    "可选规划方案（点击选择后发送）",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.titleSmall
                )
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
private fun PresetCard(
    preset: SavedRoutePreset,
    onLoad: () -> Unit,
    onSend: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalGlassColors.current
    val tokens = LocalNioTokens.current
    GlassBox(
        modifier = Modifier.width(230.dp),
        shape = RoundedCornerShape(22.dp),
        fill = colors.glassFillStrong,
        onClick = onLoad
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                preset.name,
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                preset.subtitle,
                color = colors.textSecondary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NioStatusPill(
                    text = if (preset.includeChargeStops) "含补能" else "不补能",
                    tint = if (preset.includeChargeStops) tokens.green else tokens.textSecondary
                )
                Spacer(Modifier.weight(1f))
                GlassIconButton(
                    icon = Icons.Outlined.Edit,
                    contentDescription = "重命名常用路线",
                    onClick = onRename,
                    size = 32.dp
                )
                GlassIconButton(
                    icon = Icons.Outlined.DeleteOutline,
                    contentDescription = "删除常用路线",
                    onClick = onDelete,
                    size = 30.dp
                )
                GlassIconButton(
                    icon = Icons.Outlined.Navigation,
                    contentDescription = "一键发送到车机",
                    onClick = onSend,
                    size = 30.dp
                )
            }
        }
    }
}

@Composable
private fun PlannedOptionCard(plan: PlannedRouteOption, selected: Boolean, onSelect: () -> Unit) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    GlassBox(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        fill = if (selected) colors.accent.copy(alpha = 0.16f) else colors.glassFill,
        tint = if (selected) colors.accent else androidx.compose.ui.graphics.Color.Transparent,
        onClick = onSelect
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = plan.tagDesc ?: "推荐方案",
                    color = if (selected) tokens.blue else colors.textPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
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
                Text(summaryText, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
            plan.routeId?.takeIf { it.isNotBlank() }?.let {
                Text("路线 ID $it", color = colors.textTertiary, style = MaterialTheme.typography.labelSmall)
            }
            if (plan.chargeStations.isNotEmpty()) {
                Text(
                    "补能建议：${plan.chargeStations.joinToString(" → ") { it.name }}",
                    color = tokens.green,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            plan.steps.forEach { step ->
                val detail = listOfNotNull(step.distanceDesc, step.remainSoc?.let { "剩余 SOC $it%" }).joinToString(" · ")
                Text(
                    "• ${step.title}" + (if (detail.isNotBlank()) "（$detail）" else ""),
                    color = if (step.riskMsg != null) tokens.amber else colors.textSecondary,
                    style = MaterialTheme.typography.labelSmall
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
    val colors = LocalGlassColors.current
    val roleLabel = when (role) {
        RoutePointRole.ORIGIN -> "选择出发起点"
        RoutePointRole.WAYPOINT -> "添加途经点"
        RoutePointRole.DESTINATION -> "选择目的地"
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().imePadding(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "poi-title") {
            Text(roleLabel, color = colors.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        item(key = "poi-search") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = state.poiQuery,
                    onValueChange = onQueryChange,
                    placeholder = "输入地名 / 商场 / 公司关键字",
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    text = if (state.isSearchingPoi) "搜…" else "搜索",
                    onClick = onSearch,
                    enabled = !state.isSearchingPoi,
                    height = 48.dp
                )
            }
        }

        state.vehicleLocation?.let { loc ->
            item(key = "poi-vehicle") {
                GlassButton(
                    text = "使用当前车辆坐标",
                    onClick = {
                        onPickPoi(
                            SendRoutePoiInput(
                                name = "车辆当前位置",
                                latitude = loc.latitude,
                                longitude = loc.longitude
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    leadingIcon = Icons.Outlined.MyLocation
                )
            }
        }

        if (state.poiSearchResults.isNotEmpty()) {
            item(key = "poi-results-header") {
                Text("搜索结果", color = colors.accent, style = MaterialTheme.typography.titleSmall)
            }
            items(state.poiSearchResults, key = { it.id }) { item ->
                val poi = SendRoutePoiInput(
                    name = item.name,
                    address = item.address,
                    latitude = item.position.latitude,
                    longitude = item.position.longitude
                )
                PoiRow(title = item.name, subtitle = item.address, onClick = { onPickPoi(poi) }) {
                    GlassIconButton(
                        icon = Icons.Outlined.BookmarkBorder,
                        contentDescription = "收藏地点",
                        onClick = { onSaveFavorite(poi) },
                        size = 34.dp
                    )
                }
            }
        }

        if (state.favoritePois.isNotEmpty()) {
            item(key = "poi-fav-header") {
                Text("常用收藏地点", color = colors.green, style = MaterialTheme.typography.titleSmall)
            }
            items(state.favoritePois, key = { it.id }) { fav ->
                PoiRow(
                    title = fav.name,
                    subtitle = fav.address ?: "",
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
                    }
                ) {
                    GlassIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除收藏",
                        onClick = { onDeleteFavorite(fav.id) },
                        size = 34.dp
                    )
                }
            }
        }

        val validStations = state.savedStations.filter { it.latitude != null && it.longitude != null }
        if (validStations.isNotEmpty()) {
            item(key = "poi-stations-header") {
                Text("已知换电站（自动计为补能）", color = colors.textSecondary, style = MaterialTheme.typography.titleSmall)
            }
            items(validStations, key = { "st-${it.stationId}" }) { station ->
                PoiRow(
                    title = station.stationName,
                    subtitle = station.stationAddress ?: "",
                    leadingIcon = Icons.Outlined.EvStation,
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
                    }
                )
            }
        }
    }
}

@Composable
private fun PoiRow(
    title: String,
    subtitle: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = LocalGlassColors.current
    val tokens = LocalNioTokens.current
    GlassBox(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        fill = colors.glassFillStrong,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, tint = tokens.blue)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.textPrimary, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                }
            }
            trailing?.invoke()
        }
    }
}
