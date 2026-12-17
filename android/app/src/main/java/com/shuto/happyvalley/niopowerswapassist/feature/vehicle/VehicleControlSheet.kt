package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToast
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.HoldToExecuteBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.IconHoldProgressRing
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassChip
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassConfirmDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSlider
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSwitch
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlPolicy
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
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
    ) -> Unit,
    onClose: () -> Unit = {},
    onClearFeedback: () -> Unit = {},
    onOpenRemoteVideo: (() -> Unit)? = null
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val dash = state.dashboard
    val canSend = state.isControlConfigured && !state.isActionInFlight
    val drivingBlocked = dash?.isDriving == true

    var acTemp by remember { mutableFloatStateOf((dash?.acTargetTempC ?: 23.0).toFloat().coerceIn(16f, 30f)) }
    var acRecirculation by remember { mutableStateOf<Int?>(dash?.acRecirculation) }
    androidx.compose.runtime.LaunchedEffect(dash?.acTargetTempC) {
        dash?.acTargetTempC?.let { acTemp = it.toFloat().coerceIn(16f, 30f) }
    }
    androidx.compose.runtime.LaunchedEffect(dash?.acRecirculation) {
        dash?.acRecirculation?.let { acRecirculation = it }
    }
    fun tempAction(): VehicleControlAction =
        if (dash?.isAcMaxCoolingOn == true || dash?.isAcMaxHeatingOn == true || dash?.isAcDefrostOn == true)
            VehicleControlAction.AC_SET_AUTO_TEMP else VehicleControlAction.AC_SET_TEMP
    fun sendTemperature(value: Float) {
        onExecuteAction(tempAction(), false, value.toDouble(), null)
    }
    fun applyRecirculation(value: Int?) {
        acRecirculation = value
        if (dash?.isAcOn == true) {
            onExecuteAction(VehicleControlAction.AC_ON, false, acTemp.toDouble(), value)
        }
    }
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
            append("\n\n指令仅发送一次，请确认后执行。")
        }
        GlassConfirmDialog(
            title = req.action.title,
            message = details,
            confirmText = "确认执行",
            onConfirm = {
                val request = req
                pendingRequest = null
                onExecuteAction(
                    request.action,
                    request.expandMirrors,
                    request.acTemperatureCelsius,
                    request.acRecirculation
                )
            },
            onDismissRequest = { pendingRequest = null },
            destructive = req.action.isHighRisk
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
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "远程车辆控制",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "轻点弹出二次确认 · 长按常规指令外圈直发",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dash?.lockStatusCode != null) {
                        val locked = dash.lockStatusCode == 1
                        NioStatusPill(
                            text = dash.lockStatusLabel,
                            tint = if (locked) tokens.green else tokens.amber
                        )
                    }
                    GlassButton(
                        text = "完成",
                        onClick = onClose,
                        modifier = Modifier.widthIn(min = 76.dp),
                        tone = GlassButtonTone.Primary,
                        height = 38.dp
                    )
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item {
                NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        GlassTextButton(text = "关闭", onClick = onClearFeedback, color = colors.red)
                    }
                }
            }
        }
        if (!state.actionFeedback.isNullOrBlank()) {
            item {
                NioCard(backgroundColor = colors.green.copy(alpha = 0.12f)) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.actionFeedback.orEmpty(), color = colors.green, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        GlassTextButton(text = "关闭", onClick = onClearFeedback, color = colors.green)
                    }
                }
            }
        }
        if (state.isActionInFlight) {
            item {
                NioStatusPill(text = "指令执行中…", tint = tokens.amber, pulsing = true)
            }
        }

        if (!state.isControlConfigured) {
            item {
                NioCard(backgroundColor = tokens.amber.copy(alpha = 0.14f)) {
                    Text(
                        text = "尚未完成车控配置，请先在「设置」中完成连接。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.amber
                    )
                }
            }
        }

        if (drivingBlocked) {
            item {
                NioCard(backgroundColor = tokens.amber.copy(alpha = 0.12f)) {
                    Text(
                        text = "车辆行驶中：解锁、车窗透气、后备箱、闪灯鸣笛、守卫模式、车外实况与后视镜操作暂不支持，按钮已置灰。",
                        style = MaterialTheme.typography.bodySmall,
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
                    val locked = dash?.lockStatusCode == 1
                    if (locked) {
                        ControlHoldTile(
                            modifier = Modifier.weight(1f),
                            title = VehicleControlAction.UNLOCK_DOORS.title,
                            icon = Icons.Outlined.LockOpen,
                            tint = tokens.amber,
                            enabled = canSend,
                        blocked = drivingBlocked,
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
                        blocked = drivingBlocked,
                            holdEnabled = false,
                            onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.UNLOCK_START) },
                            onHoldComplete = {}
                        )
                    } else {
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
                    }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(18f, 22f, 26f, 30f).forEach { preset ->
                        GlassChip(
                            text = "${preset.toInt()}°",
                            selected = acTemp == preset,
                            onClick = {
                                acTemp = preset
                                sendTemperature(preset)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                GlassSlider(
                    value = acTemp,
                    onValueChange = { raw ->
                        acTemp = ((raw * 2.0f).roundToInt() / 2.0f).coerceIn(16.0f, 30.0f)
                    },
                    valueRange = 16.0f..30.0f,
                    onValueChangeFinished = { sendTemperature(acTemp) }
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GlassChip(text = "默认循环", selected = acRecirculation == null, onClick = { applyRecirculation(null) })
                    GlassChip(text = "内循环", selected = acRecirculation == 1, onClick = { applyRecirculation(1) })
                    GlassChip(text = "外循环", selected = acRecirculation == 0, onClick = { applyRecirculation(0) })
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val acOn = dash?.isAcOn == true
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = if (acOn) "关闭空调" else "开启空调",
                        icon = if (acOn) Icons.Outlined.PowerSettingsNew else Icons.Outlined.AcUnit,
                        tint = if (acOn) tokens.graphite else tokens.blue,
                        enabled = canSend,
                        holdEnabled = true,
                        onTap = {
                            pendingRequest = if (acOn) {
                                PendingControlRequest(VehicleControlAction.AC_OFF)
                            } else {
                                PendingControlRequest(
                                    action = VehicleControlAction.AC_ON,
                                    acTemperatureCelsius = acTemp.toDouble(),
                                    acRecirculation = acRecirculation
                                )
                            }
                        },
                        onHoldComplete = {
                            if (acOn) {
                                onExecuteAction(VehicleControlAction.AC_OFF, false, null, null)
                            } else {
                                onExecuteAction(
                                    VehicleControlAction.AC_ON,
                                    false,
                                    acTemp.toDouble(),
                                    acRecirculation
                                )
                            }
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val modes = listOf(
                        Triple("强劲制冷", VehicleControlAction.AC_MAX_COOLING, dash?.isAcMaxCoolingOn == true),
                        Triple("强劲制热", VehicleControlAction.AC_MAX_HEATING, dash?.isAcMaxHeatingOn == true),
                        Triple("一键除霜", VehicleControlAction.AC_DEFROST, dash?.isAcDefrostOn == true)
                    )
                    modes.forEach { (label, action, active) ->
                        GlassChip(
                            text = label,
                            selected = active,
                            onClick = { onExecuteAction(action, false, null, null) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        dash?.isAcMaxCoolingOn == true -> "当前处于强劲制冷，温度调节使用自动温度通道"
                        dash?.isAcMaxHeatingOn == true -> "当前处于强劲制热，温度调节使用自动温度通道"
                        dash?.isAcDefrostOn == true -> "当前处于除霜，温度调节使用自动温度通道"
                        else -> "支持开启/关闭、设定 16–30 °C、强劲制冷、强劲制热与一键除霜"
                    },
                    color = tokens.textTertiary,
                    style = MaterialTheme.typography.labelSmall
                )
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
                    GlassSwitch(
                        checked = expandMirrorsOnGuard,
                        onCheckedChange = { expandMirrorsOnGuard = it }
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val guardOn = dash?.isGuardOn == true
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = if (guardOn) VehicleControlAction.GUARD_OFF.title else VehicleControlAction.GUARD_ON.title,
                        icon = Icons.Outlined.Security,
                        tint = if (guardOn) tokens.graphite else tokens.blue,
                        enabled = canSend,
                        blocked = drivingBlocked,
                        holdEnabled = true,
                        onTap = {
                            pendingRequest = PendingControlRequest(
                                action = if (guardOn) VehicleControlAction.GUARD_OFF else VehicleControlAction.GUARD_ON,
                                expandMirrors = if (guardOn) false else expandMirrorsOnGuard
                            )
                        },
                        onHoldComplete = {
                            onExecuteAction(
                                if (guardOn) VehicleControlAction.GUARD_OFF else VehicleControlAction.GUARD_ON,
                                if (guardOn) false else expandMirrorsOnGuard,
                                null,
                                null
                            )
                        }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.MIRROR_EXPAND.title,
                        icon = Icons.Outlined.FlipCameraAndroid,
                        tint = tokens.violet,
                        enabled = canSend,
                        blocked = drivingBlocked,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.MIRROR_EXPAND) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.MIRROR_EXPAND, false, null, null) }
                    )
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = VehicleControlAction.MIRROR_FOLD.title,
                        icon = Icons.Outlined.FlipCameraAndroid,
                        tint = tokens.violet,
                        enabled = canSend,
                        blocked = drivingBlocked,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(VehicleControlAction.MIRROR_FOLD) },
                        onHoldComplete = { onExecuteAction(VehicleControlAction.MIRROR_FOLD, false, null, null) }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val findOn = dash?.isFindMeOn == true
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = if (findOn) VehicleControlAction.FIND_STOP.title else VehicleControlAction.FIND.title,
                        icon = Icons.Outlined.Search,
                        tint = if (findOn) tokens.graphite else tokens.blue,
                        enabled = canSend,
                        blocked = drivingBlocked,
                        holdEnabled = true,
                        onTap = {
                            pendingRequest = PendingControlRequest(
                                if (findOn) VehicleControlAction.FIND_STOP else VehicleControlAction.FIND
                            )
                        },
                        onHoldComplete = {
                            onExecuteAction(
                                if (findOn) VehicleControlAction.FIND_STOP else VehicleControlAction.FIND,
                                false,
                                null,
                                null
                            )
                        }
                    )
                }
            }
        }

        // Section 4: Exterior live video
        if (onOpenRemoteVideo != null) {
            item {
                NioCard {
                    NioSectionHeader(title = "车外实况", subtitle = "实时视频 · 前后左右视角 · 后视镜展开折叠")
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ControlHoldTile(
                            modifier = Modifier.weight(1f),
                            title = "打开车外实况",
                            icon = Icons.Outlined.Visibility,
                            tint = tokens.blue,
                            enabled = canSend,
                        blocked = drivingBlocked,
                            holdEnabled = false,
                            onTap = onOpenRemoteVideo,
                            onHoldComplete = {}
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "远程视频 · 需要车辆已开启远程视频服务 · 行驶中不可用",
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.textTertiary
                    )
                }
            }
        }

        // Section 4: Windows & Tailgate
        item {
            NioCard {
                NioSectionHeader(title = "车窗与后备箱", subtitle = "行驶中不支持操作")
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val anyWindowOpen = dash?.let {
                        it.windowFrontLeftOpen || it.windowFrontRightOpen ||
                            it.windowRearLeftOpen || it.windowRearRightOpen
                    } == true
                    val windowAction = if (anyWindowOpen) VehicleControlAction.WINDOW_CLOSE else VehicleControlAction.WINDOW_VENT
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = windowAction.title,
                        icon = Icons.Outlined.AirlineSeatReclineNormal,
                        tint = tokens.blue,
                        enabled = canSend,
                        blocked = drivingBlocked,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(windowAction) },
                        onHoldComplete = { onExecuteAction(windowAction, false, null, null) }
                    )
                    val trunkOpen = dash?.tailgateOpen == true
                    val trunkAction = if (trunkOpen) VehicleControlAction.TRUNK_CLOSE else VehicleControlAction.TRUNK_OPEN
                    ControlHoldTile(
                        modifier = Modifier.weight(1f),
                        title = trunkAction.title,
                        icon = Icons.Outlined.FlipCameraAndroid,
                        tint = tokens.amber,
                        enabled = canSend,
                        blocked = drivingBlocked,
                        holdEnabled = true,
                        onTap = { pendingRequest = PendingControlRequest(trunkAction) },
                        onHoldComplete = { onExecuteAction(trunkAction, false, null, null) }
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
    blocked: Boolean = false,
    onTap: () -> Unit,
    onHoldComplete: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val visualEnabled = enabled && !blocked
    HoldToExecuteBox(
        modifier = modifier,
        holdEnabled = holdEnabled && !blocked,
        enabled = enabled,
        onTap = { if (blocked) InAppToast.show("车辆行驶时不可用") else onTap() },
        onLongPressComplete = { if (!blocked) onHoldComplete() }
    ) { progress, isHolding ->
        GlassBox(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            fill = LocalGlassColors.current.glassFillStrong,
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    IconHoldProgressRing(
                        progress = progress,
                        isVisible = isHolding,
                        color = tint,
                        modifier = Modifier.fillMaxSize()
                    )
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = if (visualEnabled) tint else tokens.textSecondary
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (visualEnabled) tokens.textPrimary else tokens.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}
