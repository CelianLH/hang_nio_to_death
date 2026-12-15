package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.ElectricBolt
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.AppDesignStyle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ClassicPalette
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.HoldToExecuteBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.IconHoldProgressRing
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalDesignStyle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.domain.ExternalNavigation
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.map.MapTrackPolyline
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleScreen(
    viewModel: VehicleViewModel,
    onOpenSettings: () -> Unit,
    onOpenControlSheet: (() -> Unit)? = null,
    onOpenChargingCurve: (() -> Unit)? = null,
    onOpenTrips: (() -> Unit)? = null,
    onOpenSwaps: (() -> Unit)? = null,
    onOpenRouteSend: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val designStyle = LocalDesignStyle.current
    val context = LocalContext.current

    var pendingConfirmAction by remember { mutableStateOf<VehicleControlAction?>(null) }

    pendingConfirmAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingConfirmAction = null },
            title = { Text(action.title) },
            text = {
                Text(
                    if (action.isHighRisk) {
                        "高风险操作：即将向实车发送「${action.title}」指令。该请求单飞防重放且不自动重试，请确认周围环境安全。"
                    } else {
                        "即将向实车发送「${action.title}」指令，请求仅发送一次且不自动重试。"
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingConfirmAction = null
                    viewModel.executeAction(action)
                }) { Text("确认发送") }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmAction = null }) { Text("取消") }
            }
        )
    }

    PullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                        Text(state.errorMessage.orEmpty(), color = tokens.red, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (!state.actionFeedback.isNullOrBlank()) {
                item(key = "feedback") {
                    NioCard(backgroundColor = tokens.green.copy(alpha = 0.12f)) {
                        Text(state.actionFeedback.orEmpty(), color = tokens.green, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (!state.isConfigured) {
                item(key = "onboarding") {
                    OnboardingCard(onOpenSettings = onOpenSettings)
                }
                return@LazyColumn
            }

            val dash = state.dashboard
            if (dash == null) {
                item(key = "empty_dash") {
                    NioCard {
                        NioSectionHeader(
                            title = "等待首次车辆数据",
                            subtitle = "请确保后端已完成账号绑定与一次轮询"
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = viewModel::refresh, modifier = Modifier.weight(1f)) {
                                Text("刷新状态")
                            }
                            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Settings, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("后端/登录")
                            }
                        }
                    }
                }
                return@LazyColumn
            }

            // 1. Hero Card (adapts cleanly to Classic vs MaterialYou)
            item(key = "hero") {
                VehicleHeroCard(
                    dash = dash,
                    designStyle = designStyle,
                    imageBytes = state.vehicleImageBytes,
                    canToggleLock = state.isControlConfigured && !state.isActionInFlight &&
                        (dash.lockStatusCode == 0 || dash.lockStatusCode == 1),
                    onLockPillClick = {
                        if (dash.lockStatusCode == 1) {
                            if (onOpenControlSheet != null) onOpenControlSheet()
                            else pendingConfirmAction = VehicleControlAction.UNLOCK_DOORS
                        } else {
                            pendingConfirmAction = VehicleControlAction.LOCK
                        }
                    }
                )
            }

            // 2. Active Swap Queue Banner
            if (state.activeOrders.isNotEmpty()) {
                items(state.activeOrders.size, key = { index -> "order-${state.activeOrders[index].orderNo}" }) { index ->
                    ActiveOrderCard(order = state.activeOrders[index])
                }
            }

            // 3. Charging Card (visible while charging or live samples exist)
            if (dash.isCharging || (dash.chargingPowerKw ?: 0.0) > 0.1) {
                item(key = "charging") {
                    NioCard(onClick = onOpenChargingCurve) {
                        NioSectionHeader(
                            title = "实时充电进度",
                            subtitle = dash.chargeLimitPercent?.let { "充电上限 ${it.roundToInt()}%" } ?: "采集自车辆实时遥测",
                            trailing = {
                                NioStatusPill(
                                    text = "充电中",
                                    tint = tokens.green,
                                    icon = Icons.Outlined.BatteryChargingFull,
                                    pulsing = true
                                )
                            }
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            MetricMiniColumn("功率", dash.chargingPowerKw?.let { String.format(Locale.US, "%.1f kW", it) } ?: "—")
                            MetricMiniColumn("电压", dash.chargingVoltage?.let { String.format(Locale.US, "%.1f V", it) } ?: "—")
                            MetricMiniColumn("电流", dash.chargingCurrent?.let { String.format(Locale.US, "%.1f A", it) } ?: "—")
                        }
                    }
                }
            }

            // 4. Climate & Telemetry Card
            item(key = "climate") {
                NioCard {
                    NioSectionHeader(
                        title = "车辆环境与遥测",
                        trailing = {
                            val sseTint = when (state.sseStatus) {
                                BackendEventStreamStatus.CONNECTED -> tokens.green
                                BackendEventStreamStatus.AUTHENTICATION_FAILED -> tokens.red
                                BackendEventStreamStatus.RECONNECTING, BackendEventStreamStatus.CONNECTING -> tokens.amber
                                else -> tokens.textSecondary
                            }
                            NioStatusPill(text = state.sseStatus.title, tint = sseTint, pulsing = state.sseStatus == BackendEventStreamStatus.CONNECTED)
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                    NioMetricRow(
                        label = "车内温度",
                        value = dash.insideTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—",
                        icon = Icons.Outlined.Thermostat
                    )
                    NioMetricRow(
                        label = "车外温度",
                        value = dash.outsideTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—",
                        icon = Icons.Outlined.AcUnit
                    )
                    NioMetricRow(
                        label = "总里程",
                        value = dash.mileageKm?.let { String.format(Locale.US, "%.0f km", it) } ?: "—",
                        icon = Icons.Outlined.DirectionsCar
                    )
                    state.lastSyncAtMs?.let { ts ->
                        val formatted = remember(ts) {
                            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ts))
                        }
                        NioMetricRow(label = "最近同步", value = formatted)
                    }
                }
            }

            // 5. Quick Vehicle Control Row (long-press clockwise ring OR tap confirm)
            item(key = "quick_control") {
                NioCard {
                    NioSectionHeader(
                        title = "快捷车控",
                        subtitle = if (state.isControlConfigured) {
                            "轻点弹出确认 · 长按进度环直接发送（解锁仅支持确认弹窗）"
                        } else {
                            "前往设置填写车控 Key 后可发送真实指令"
                        },
                        trailing = if (onOpenControlSheet != null && state.isControlConfigured) {
                            {
                                TextButton(onClick = onOpenControlSheet) { Text("更多车控") }
                            }
                        } else null
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val lockOrUnlock = if (dash.lockStatusCode == 1) VehicleControlAction.UNLOCK_DOORS else VehicleControlAction.LOCK
                        QuickControlButton(
                            modifier = Modifier.weight(1f),
                            action = lockOrUnlock,
                            enabled = state.isControlConfigured && !state.isActionInFlight,
                            allowHoldDirect = !lockOrUnlock.isHighRisk,
                            onTap = { pendingConfirmAction = lockOrUnlock },
                            onHoldComplete = { viewModel.executeAction(lockOrUnlock) }
                        )
                        QuickControlButton(
                            modifier = Modifier.weight(1f),
                            action = VehicleControlAction.AC_ON,
                            enabled = state.isControlConfigured && !state.isActionInFlight,
                            allowHoldDirect = true,
                            onTap = { pendingConfirmAction = VehicleControlAction.AC_ON },
                            onHoldComplete = { viewModel.executeAction(VehicleControlAction.AC_ON) }
                        )
                        QuickControlButton(
                            modifier = Modifier.weight(1f),
                            action = VehicleControlAction.FIND,
                            enabled = state.isControlConfigured && !state.isActionInFlight,
                            allowHoldDirect = true,
                            onTap = { pendingConfirmAction = VehicleControlAction.FIND },
                            onHoldComplete = { viewModel.executeAction(VehicleControlAction.FIND) }
                        )
                    }
                }
            }

            // 6. Vehicle Location & Recent Path Map Card
            dash.location?.let { coord ->
                item(key = "map") {
                    val polylines = remember(state.recentPathSegments) {
                        val palette = listOf(0xFF3D70B8L, 0xFFB86924L, 0xFF7563B0L, 0xFF26855CL)
                        state.recentPathSegments.takeLast(4).mapIndexed { i, seg ->
                            MapTrackPolyline(
                                id = seg.id,
                                label = "近期行程",
                                points = seg.points.map { com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon(it.latitude, it.longitude) },
                                colorArgb = palette[i % palette.size]
                            )
                        }
                    }
                    NioCard {
                        NioSectionHeader(
                            title = "车辆位置",
                            subtitle = if (polylines.isNotEmpty()) "附带近期采样轨迹" else null,
                            trailing = {
                                TextButton(onClick = {
                                    ExternalNavigation.openExternalMap(
                                        context = context,
                                        latitude = coord.latitude,
                                        longitude = coord.longitude,
                                        label = dash.title,
                                        startNavigation = true
                                    )
                                }) {
                                    Icon(Icons.Outlined.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("导航前往")
                                }
                            }
                        )
                        Spacer(Modifier.height(10.dp))
                        PlatformMapProvider.VehicleMapView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(MaterialTheme.shapes.medium),
                            center = coord,
                            polylines = polylines,
                            pins = listOf(MapPin("vehicle", dash.title, coord, 0xFF7563B0L)),
                            onRecenterClick = null
                        )
                    }
                }
            }

            // 7. Feature Shortcuts Card (Trips / Charging / Swaps / Send Route)
            item(key = "shortcuts") {
                NioCard {
                    NioSectionHeader(title = "记录与出行服务")
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ShortcutTile(
                            modifier = Modifier.weight(1f),
                            title = "行程与轨迹",
                            icon = Icons.Outlined.Route,
                            enabled = onOpenTrips != null,
                            onClick = { onOpenTrips?.invoke() }
                        )
                        ShortcutTile(
                            modifier = Modifier.weight(1f),
                            title = "充电曲线",
                            icon = Icons.Outlined.Timeline,
                            enabled = onOpenChargingCurve != null,
                            onClick = { onOpenChargingCurve?.invoke() }
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ShortcutTile(
                            modifier = Modifier.weight(1f),
                            title = "换电账单",
                            icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                            enabled = onOpenSwaps != null,
                            onClick = { onOpenSwaps?.invoke() }
                        )
                        ShortcutTile(
                            modifier = Modifier.weight(1f),
                            title = "规划发车机",
                            icon = Icons.Outlined.Map,
                            enabled = onOpenRouteSend != null,
                            onClick = { onOpenRouteSend?.invoke() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingCard(onOpenSettings: () -> Unit) {
    val tokens = LocalNioTokens.current
    NioCard {
        Text(
            text = "连接车辆后端",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = tokens.textPrimary
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "蔚来 / 乐道账号凭据保留在你自托管的 Rust 后端；Android 客户端通过 HTTPS/SSE 实时展示车辆与换电站状态，同时支持「经典质感」与「Material You」双风格一键切换。",
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary
        )
        Spacer(Modifier.height(14.dp))
        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
            Text("前往设置并登录")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleHeroCard(
    dash: VehicleDashboardUi,
    designStyle: AppDesignStyle,
    imageBytes: ByteArray?,
    canToggleLock: Boolean,
    onLockPillClick: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val batteryTint = ClassicPalette.batteryTint(dash.socPercent, tokens)
    val statusTint = when {
        dash.isSwapping || (dash.fotaStatusCode ?: 0) > 0 -> tokens.amber
        dash.isRepairing || dash.isSvtActive -> tokens.red
        dash.isCharging -> tokens.green
        dash.isDriving -> tokens.blue
        dash.isConnected -> tokens.green
        else -> tokens.textSecondary
    }

    NioCard(
        backgroundColor = if (designStyle == AppDesignStyle.MATERIAL_YOU) {
            MaterialTheme.colorScheme.surfaceContainerLow
        } else tokens.surface
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = dash.title,
                style = if (designStyle == AppDesignStyle.MATERIAL_YOU) {
                    MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                },
                color = tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (dash.lockStatusCode != null) {
                val locked = dash.lockStatusCode == 1
                NioStatusPill(
                    text = dash.lockStatusLabel,
                    tint = if (locked) tokens.green else tokens.amber,
                    icon = if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    onClick = if (canToggleLock) onLockPillClick else null,
                    modifier = Modifier.widthIn(min = 92.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            NioStatusPill(
                text = dash.brand.displayLabel,
                tint = tokens.blue,
                modifier = Modifier.widthIn(min = 92.dp)
            )
            NioStatusPill(
                text = dash.primaryStatusLabel,
                tint = statusTint,
                pulsing = dash.hasActiveSpecialStatus || dash.isDriving || dash.isCharging,
                modifier = Modifier.widthIn(min = 92.dp)
            )
            if (!dash.colorLabel.isNullOrBlank()) {
                Text(
                    text = dash.colorLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        val bitmap = produceState<ImageBitmap?>(initialValue = null, key1 = imageBytes) {
            value = withContext(Dispatchers.Default) {
                imageBytes?.takeIf { it.isNotEmpty() }?.let {
                    runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull()
                }
            }
        }.value
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = dash.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(155.dp)
            )
            Spacer(Modifier.height(12.dp))
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tokens.surfaceSecondary),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Outlined.DirectionsCar,
                        contentDescription = null,
                        tint = tokens.blue,
                        modifier = Modifier.size(34.dp)
                    )
                    Text(
                        text = dash.modelType?.let { "$it 实时遥测" } ?: "实时车辆视图",
                        style = MaterialTheme.typography.titleMedium,
                        color = tokens.textSecondary
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // SOC & Range Hero Numbers
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = dash.socPercent?.let { "${it.roundToInt()}%" } ?: "—",
                    style = if (designStyle == AppDesignStyle.MATERIAL_YOU) {
                        MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold)
                    } else {
                        MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.Bold)
                    },
                    color = batteryTint
                )
                Text(
                    text = "电池电量 SOC",
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.textSecondary
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                MetricMiniColumn(
                    label = "表显续航",
                    value = dash.remainingRangeKm?.let { "${it.roundToInt()} km" } ?: "—"
                )
                MetricMiniColumn(
                    label = "预估实际",
                    value = dash.remainingActualRangeKm?.let { "${it.roundToInt()} km" } ?: "—"
                )
            }
        }

        dash.socPercent?.let { soc ->
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (soc / 100.0).toFloat().coerceIn(0f, 1f) },
                color = batteryTint,
                trackColor = tokens.surfaceSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
        }
    }
}

@Composable
private fun ActiveOrderCard(order: ActiveServiceOrder) {
    val tokens = LocalNioTokens.current
    NioCard(backgroundColor = tokens.amber.copy(alpha = 0.12f)) {
        NioSectionHeader(
            title = order.stationName ?: "换电服务订单",
            subtitle = order.orderStatusName ?: order.orderType,
            trailing = {
                NioStatusPill(
                    text = order.queueNumber?.let { "$it 号位" } ?: "进行中",
                    tint = tokens.amber,
                    icon = Icons.Outlined.ElectricBolt,
                    pulsing = true
                )
            }
        )
        Spacer(Modifier.height(8.dp))
        order.vehiclesAhead?.let {
            NioMetricRow("前方排队车辆", "$it 辆", tokens.amber)
        }
        order.estimatedWaitMinutes?.let {
            NioMetricRow("预计等待", "$it 分钟")
        }
        order.queueStatusText?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
        }
    }
}

@Composable
private fun QuickControlButton(
    modifier: Modifier = Modifier,
    action: VehicleControlAction,
    enabled: Boolean,
    allowHoldDirect: Boolean,
    onTap: () -> Unit,
    onHoldComplete: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val icon = when (action) {
        VehicleControlAction.LOCK -> Icons.Outlined.Lock
        VehicleControlAction.UNLOCK_DOORS, VehicleControlAction.UNLOCK_START -> Icons.Outlined.LockOpen
        VehicleControlAction.AC_ON, VehicleControlAction.AC_OFF -> Icons.Outlined.AcUnit
        else -> Icons.Outlined.Search
    }
    HoldToExecuteBox(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.surfaceSecondary)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        holdEnabled = allowHoldDirect,
        enabled = enabled,
        onTap = onTap,
        onLongPressComplete = onHoldComplete
    ) { progress, isHolding ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                IconHoldProgressRing(
                    progress = progress,
                    isVisible = isHolding,
                    color = if (action.isHighRisk) tokens.red else tokens.blue,
                    modifier = Modifier.fillMaxSize()
                )
                Icon(
                    imageVector = icon,
                    contentDescription = action.title,
                    tint = if (enabled) tokens.blue else tokens.textSecondary
                )
            }
            Text(
                text = action.title,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) tokens.textPrimary else tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetricMiniColumn(label: String, value: String) {
    val tokens = LocalNioTokens.current
    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.textPrimary
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tokens.textSecondary
        )
    }
}

@Composable
private fun ShortcutTile(
    modifier: Modifier = Modifier,
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalNioTokens.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 52.dp),
        shape = RoundedCornerShape(14.dp),
        color = tokens.surfaceSecondary,
        border = if (tokens.cardBorderWidth > 0.dp) BorderStroke(1.dp, tokens.hairline) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (enabled) tokens.blue else tokens.textSecondary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = if (enabled) tokens.textPrimary else tokens.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
