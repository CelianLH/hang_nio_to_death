package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.AirlineSeatReclineNormal
import androidx.compose.material.icons.outlined.FlipCameraAndroid
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.HoldToExecuteBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.IconHoldProgressRing
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import java.util.Locale
import kotlin.math.roundToInt

private data class PendingControlRequest(
    val action: VehicleControlAction,
    val expandMirrors: Boolean = false,
    val acTemperatureCelsius: Double? = null,
    val acRecirculation: Int? = null
)

@Composable
fun VehicleControlSheetContent(
    state: VehicleUiState,
    onExecuteAction: (
        action: VehicleControlAction,
        expandMirrors: Boolean,
        temperatureCelsius: Double?,
        recirculation: Int?
    ) -> Unit
) {
    val tokens = LocalNioTokens.current
    val dash = state.dashboard
    val canSend = state.isControlConfigured && !state.isActionInFlight

    var acTemp by remember { mutableFloatStateOf(23.0f) }
    var acRecirculation by remember { mutableStateOf<Int?>(null) }
    var expandMirrorsOnGuard by remember { mutableStateOf(false) }
    var pendingRequest by remember { mutableStateOf<PendingControlRequest?>(null) }

    pendingRequest?.let { req ->
        val details = buildString {
            append(
                if (req.action.isHighRisk) {
                    "高风险操作：即将向实车发送「${req.action.title}」。"
                } else {
                    "即将向实车发送「${req.action.title}」指令。"
                }
            )
            req.acTemperatureCelsius?.let { append("\n目标温度：${String.format(Locale.US, "%.1f °C", it)}") }
            req.acRecirculation?.let { append(if (it == 1) "\n空气循环：内循环" else "\n空气循环：外循环") }
            if (req.expandMirrors) append("\n附加操作：同步展开后视镜")
            append("\n\n请求单飞执行，失败时不会自动重发。")
        }
        AlertDialog(
            onDismissRequest = { pendingRequest = null },
            title = { Text(req.action.title) },
            text = { Text(details) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRequest = null
                        onExecuteAction(
                            req.action,
                            req.expandMirrors,
                            req.acTemperatureCelsius,
                            req.acRecirculation
                        )
                    },
                    colors = if (req.action.isHighRisk) {
                        ButtonDefaults.buttonColors(containerColor = tokens.red)
                    } else ButtonDefaults.buttonColors()
                ) { Text("确认执行") }
            },
            dismissButton = {
                TextButton(onClick = { pendingRequest = null }) { Text("取消") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "远程车辆控制",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "轻点弹出二次确认 · 长按常规指令外圈直发",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
                if (dash?.lockStatusCode != null) {
                    val locked = dash.lockStatusCode == 1
                    NioStatusPill(
                        text = dash.lockStatusLabel,
                        tint = if (locked) tokens.green else tokens.amber
                    )
                }
            }
        }

        if (!state.isControlConfigured) {
            item {
                NioCard(backgroundColor = tokens.amber.copy(alpha = 0.14f)) {
                    Text(
                        text = "尚未配置车控 Key（X-Vehicle-Control-Key），请先在「设置」中填入。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.amber
                    )
                }
            }
        }

        // Section 1: Doors & Start
        item {
            NioCard {
                NioSectionHeader(title = "门锁与启动", subtitle = "解锁类高风险操作必须弹窗确认")
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.LOCK.title,
                        icon = Icons.Outlined.Lock,
                        tint = tokens.green,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.LOCK) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.LOCK, false, null, null) }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.UNLOCK_DOORS.title,
                        icon = Icons.Outlined.LockOpen,
                        tint = tokens.amber,
                        enabled = canSend,
                        holdEnabled = false,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.UNLOCK_DOORS) },
                        onHoldComplete = {}
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.UNLOCK_START.title,
                        icon = Icons.Outlined.Key,
                        tint = tokens.red,
                        enabled = canSend,
                        holdEnabled = false,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.UNLOCK_START) },
                        onHoldComplete = {}
                    )
                }
            }
        }

        // Section 2: Climate & Seat Heating
        item {
            NioCard(backgroundColor = tokens.climate) {
                NioSectionHeader(
                    title = "座舱空调与舒适",
                    subtitle = dash?.insideTempC?.let {
                        String.format(Locale.US, "当前车内 %.1f °C", it)
                    } ?: "支持设定 16–30 °C 目标温度",
                    trailing = {
                        NioStatusPill(
                            text = String.format(Locale.US, "%.1f °C", acTemp),
                            tint = tokens.amber,
                            icon = Icons.Outlined.Thermostat
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                Slider(
                    value = acTemp,
                    onValueChange = { raw ->
                        acTemp = ((raw * 2.0f).roundToInt() / 2.0f).coerceIn(16.0f, 30.0f)
                    },
                    valueRange = 16.0f..30.0f,
                    steps = 27
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilterChip(
                        selected = acRecirculation == null,
                        onClick = { acRecirculation = null },
                        label = { Text("默认循环") }
                    )
                    FilterChip(
                        selected = acRecirculation == 1,
                        onClick = { acRecirculation = 1 },
                        label = { Text("内循环") }
                    )
                    FilterChip(
                        selected = acRecirculation == 0,
                        onClick = { acRecirculation = 0 },
                        label = { Text("外循环") }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = "开启空调",
                        icon = Icons.Outlined.AcUnit,
                        tint = tokens.blue,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = {
                            pendingRequest = PendingControlRequest(
                                action = VehicleControlAction.AC_ON,
                                acTemperatureCelsius = acTemp.toDouble(),
                                acRecirculation = acRecirculation
                            )
                        },
                        onHoldComplete = {
                            onExecuteAction(
                                VehicleControlAction.AC_ON,
                                false,
                                acTemp.toDouble(),
                                acRecirculation
                            )
                        }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = "关闭空调",
                        icon = Icons.Outlined.PowerSettingsNew,
                        tint = tokens.graphite,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.AC_OFF) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.AC_OFF, false, null, null) }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = "关闭座椅加热",
                        icon = Icons.Outlined.AirlineSeatReclineNormal,
                        tint = tokens.amber,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.SEAT_HEAT_OFF) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.SEAT_HEAT_OFF, false, null, null) }
                    )
                }
            }
        }

        // Section 3: Guard Mode, Mirrors & Find Car
        item {
            NioCard {
                NioSectionHeader(title = "守卫模式 · 后视镜 · 寻车")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "切换守卫模式时同步展开后视镜",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary
                    )
                    Switch(
                        checked = expandMirrorsOnGuard,
                        onCheckedChange = { expandMirrorsOnGuard = it }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.GUARD_ON.title,
                        icon = Icons.Outlined.Security,
                        tint = tokens.blue,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = {
                            pendingRequest = PendingControlRequest(
                                action = VehicleControlAction.GUARD_ON,
                                expandMirrors = expandMirrorsOnGuard
                            )
                        },
                        onHoldComplete = {
                            onExecuteAction(VehicleControlAction.GUARD_ON, expandMirrorsOnGuard, null, null)
                        }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.GUARD_OFF.title,
                        icon = Icons.Outlined.Security,
                        tint = tokens.graphite,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = {
                            pendingRequest = PendingControlRequest(
                                action = VehicleControlAction.GUARD_OFF,
                                expandMirrors = expandMirrorsOnGuard
                            )
                        },
                        onHoldComplete = {
                            onExecuteAction(VehicleControlAction.GUARD_OFF, expandMirrorsOnGuard, null, null)
                        }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.MIRROR_EXPAND.title,
                        icon = Icons.Outlined.FlipCameraAndroid,
                        tint = tokens.violet,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.MIRROR_EXPAND) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.MIRROR_EXPAND, false, null, null) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.FIND.title,
                        icon = Icons.Outlined.Search,
                        tint = tokens.blue,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.FIND) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.FIND, false, null, null) }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.FIND_STOP.title,
                        icon = Icons.Outlined.Search,
                        tint = tokens.graphite,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.FIND_STOP) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.FIND_STOP, false, null, null) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ControlHoldTile(
    modifier: Modifier,
    title: String,
    icon: ImageVector,
    tint: Color,
    enabled: Boolean,
    holdEnabled: Boolean,
    onTap: () -> Unit,
    onHoldComplete: () -> Unit
) {
    val tokens = LocalNioTokens.current
    HoldToExecuteBox(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.surfaceSecondary)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        holdEnabled = holdEnabled,
        enabled = enabled,
        onTap = onTap,
        onLongPressComplete = onHoldComplete
    ) { progress, isHolding ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                IconHoldProgressRing(
                    progress = progress,
                    isVisible = isHolding,
                    color = tint,
                    modifier = Modifier.fillMaxSize()
                )
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (enabled) tint else tokens.textSecondary
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) tokens.textPrimary else tokens.textSecondary,
                maxLines = 1
            )
        }
    }
}
