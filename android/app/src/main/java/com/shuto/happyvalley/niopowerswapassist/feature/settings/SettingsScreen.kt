package com.shuto.happyvalley.niopowerswapassist.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.BottomNavStyle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassChip
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDivider
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassConfirmDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSegmented
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSwitch
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextField
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenLogin: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val context = LocalContext.current

    var showApiKey by remember { mutableStateOf(false) }
    var showControlKey by remember { mutableStateOf(false) }
    var notifTick by remember { mutableStateOf(0) }
    var confirmClearDirect by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { notifTick++ }

    val configured = state.baseUrlInput.isNotBlank() && state.apiKeyInput.isNotBlank()
    val controlReady = state.controlKeyInput.isNotBlank()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "source_mode") {
            NioCard {
                NioSectionHeader(
                    title = "数据来源",
                    subtitle = "选择车辆数据的连接方式"
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BackendMode.entries.forEach { mode ->
                        GlassChip(
                            text = mode.title,
                            selected = state.backendMode == mode,
                            onClick = { viewModel.setBackendMode(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when (state.backendMode) {
                        BackendMode.EMBEDDED ->
                            "在本机登录 NIO 账号，直接读取车辆状态和执行车控。"
                        BackendMode.REMOTE ->
                            "连接你自己部署的服务，由服务保存账号并同步车辆数据。"
                        BackendMode.MANUAL ->
                            "使用已有的 NIO 访问凭据读取车辆状态。"
                    },
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                if (state.backendMode != BackendMode.MANUAL) {
                    Spacer(Modifier.height(8.dp))
                    GlassButton(
                        text = if (state.backendMode == BackendMode.EMBEDDED) "登录 NIO 账号" else "登录服务账号",
                        onClick = onOpenLogin,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Primary,
                        leadingIcon = Icons.Outlined.Phone
                    )
                }
            }
        }

        item(key = "hero") {
            NioCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
                Text(
                    text = when (state.backendMode) {
                        BackendMode.EMBEDDED -> if (state.directConfigured) "NIO 账号已登录" else "登录 NIO 账号"
                        BackendMode.MANUAL -> "手动凭据"
                        BackendMode.REMOTE -> when {
                            state.serviceStatus != null -> "服务已就绪"
                            configured -> "服务待验证"
                            else -> "连接自托管服务"
                        }
                    },
                    color = colors.textPrimary,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when (state.backendMode) {
                        BackendMode.EMBEDDED -> "登录后即可读取车辆状态和执行车控，登录信息加密保存在本机。"
                        BackendMode.MANUAL -> "使用已保存的 NIO 访问凭据读取车辆状态。"
                        BackendMode.REMOTE -> "由你部署的服务同步车辆数据；本机只保存连接密钥。"
                    },
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(14.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val primaryReady = if (state.backendMode == BackendMode.REMOTE) {
                        configured
                    } else {
                        state.directConfigured
                    }
                    NioStatusPill(
                        text = when (state.backendMode) {
                            BackendMode.EMBEDDED -> if (state.directConfigured) "NIO 已登录" else "等待登录"
                            BackendMode.MANUAL -> if (state.directConfigured) "凭据已填写" else "等待凭据"
                            BackendMode.REMOTE -> if (configured) "配置已填写" else "等待配置"
                        },
                        tint = if (primaryReady) tokens.green else tokens.amber,
                        icon = Icons.Outlined.CheckCircle
                    )
                    val canControlNow = if (state.backendMode == BackendMode.REMOTE) {
                        configured && controlReady
                    } else {
                        state.directConfigured
                    }
                    NioStatusPill(
                        text = if (canControlNow) "车控可用" else "只读模式",
                        tint = if (canControlNow) tokens.blue else tokens.textSecondary,
                        icon = Icons.Outlined.Key
                    )
                    NioStatusPill(
                        text = if (state.backendMode != BackendMode.REMOTE) {
                            if (state.directConfigured) "本机直连" else "本机未配置"
                        } else {
                            state.sseStatus.title
                        },
                        tint = if (state.backendMode != BackendMode.REMOTE) {
                            if (state.directConfigured) tokens.green else tokens.amber
                        } else {
                            when (state.sseStatus) {
                                BackendEventStreamStatus.CONNECTED -> tokens.green
                                BackendEventStreamStatus.AUTHENTICATION_FAILED -> tokens.red
                                BackendEventStreamStatus.CONNECTING, BackendEventStreamStatus.RECONNECTING -> tokens.amber
                                else -> tokens.textSecondary
                            }
                        },
                        pulsing = state.sseStatus == BackendEventStreamStatus.CONNECTED
                    )
                    if (state.backendMode == BackendMode.REMOTE) {
                        GlassTextButton(text = "重连", onClick = viewModel::retryRealtime)
                    }
                }
                if (state.backendMode != BackendMode.REMOTE && state.directConfigured) {
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = if (state.backendMode == BackendMode.EMBEDDED) "退出登录" else "清除本机凭据",
                        onClick = { confirmClearDirect = true },
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Secondary
                    )
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item(key = "error") {
                NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                    Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!state.noticeMessage.isNullOrBlank()) {
            item(key = "notice") {
                NioCard(backgroundColor = colors.green.copy(alpha = 0.12f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = colors.green)
                        Text(state.noticeMessage.orEmpty(), color = colors.green, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item(key = "theme") {
            NioCard {
                NioSectionHeader(
                    title = "外观",
                    subtitle = "主题与底部导航样式"
                )
                Spacer(Modifier.height(12.dp))
                GlassSegmented(
                    options = ThemeMode.entries.map { it.label },
                    selectedIndex = ThemeMode.entries.indexOf(state.themeMode).coerceAtLeast(0),
                    onSelected = { viewModel.setThemeMode(ThemeMode.entries[it]) }
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "底部导航样式",
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(8.dp))
                GlassSegmented(
                    options = BottomNavStyle.entries.map { it.title },
                    selectedIndex = BottomNavStyle.entries.indexOf(state.bottomNavStyle).coerceAtLeast(0),
                    onSelected = { viewModel.setBottomNavStyle(BottomNavStyle.entries[it]) }
                )
            }
        }

        if (state.backendMode == BackendMode.REMOTE) {
        item(key = "backend") {
            NioCard {
                NioSectionHeader(
                    title = "自托管服务",
                    subtitle = "连接密钥仅保存在本机并加密",
                    trailing = {
                        NioStatusPill(
                            text = if (configured) "已填写" else "未完成",
                            tint = if (configured) tokens.green else tokens.amber
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))
                GlassTextField(
                    value = state.baseUrlInput,
                    onValueChange = viewModel::updateBaseUrl,
                    label = "服务地址",
                    placeholder = "https://your-server.example.com",
                    leadingIcon = Icons.Outlined.CloudDone
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("允许自签名证书", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                        Text("仅在完全信任该服务时开启。", color = tokens.amber, style = MaterialTheme.typography.labelSmall)
                    }
                    Spacer(Modifier.width(10.dp))
                    GlassSwitch(
                        checked = state.allowInsecureTlsInput,
                        onCheckedChange = viewModel::updateAllowInsecureTls
                    )
                }
                Spacer(Modifier.height(10.dp))
                GlassTextField(
                    value = state.apiKeyInput,
                    onValueChange = viewModel::updateApiKey,
                    label = "服务访问密钥",
                    placeholder = "粘贴服务访问密钥",
                    leadingIcon = Icons.Outlined.Key,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        GlassTextButton(
                            text = if (showApiKey) "隐藏" else "显示",
                            onClick = { showApiKey = !showApiKey }
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                GlassTextField(
                    value = state.controlKeyInput,
                    onValueChange = viewModel::updateControlKey,
                    label = "车控访问密钥（可选）",
                    placeholder = "留空则仅查看车辆状态",
                    leadingIcon = Icons.Outlined.Key,
                    visualTransformation = if (showControlKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        GlassTextButton(
                            text = if (showControlKey) "隐藏" else "显示",
                            onClick = { showControlKey = !showControlKey }
                        )
                    }
                )
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "保存并连接",
                        onClick = viewModel::saveBackendConfig,
                        modifier = Modifier.weight(1f),
                        tone = GlassButtonTone.Primary,
                        leadingIcon = Icons.Outlined.Key
                    )
                    GlassButton(
                        text = if (state.isTestingConnection) "验证中…" else "验证已保存配置",
                        onClick = viewModel::testConnection,
                        modifier = Modifier.weight(1f),
                        enabled = !state.isTestingConnection,
                        tone = GlassButtonTone.Secondary,
                        leadingIcon = Icons.Outlined.CloudDone
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    GlassTextButton(
                        text = "清除连接密钥",
                        onClick = viewModel::clearCredentials,
                        color = colors.red
                    )
                }
            }
        }

        state.serviceStatus?.let { svc ->
            item(key = "status") {
                NioCard {
                    NioSectionHeader(
                        title = "服务状态",
                        subtitle = "当前服务运行与同步状态"
                    )
                    Spacer(Modifier.height(8.dp))
                    val serviceOk = state.healthResult.isNullOrBlank() || state.healthResult == "ok"
                    NioMetricRow("服务状态", if (serviceOk) "正常" else "需检查", if (serviceOk) tokens.green else tokens.amber)
                    NioMetricRow("车辆配置", if (svc.vehicleConfigured) "已绑定" else "未配置")
                    val stationConfigLabel = when {
                        svc.stationConfigured && svc.stationTemplateConfigured -> "站点同步已就绪"
                        svc.stationTemplateConfigured -> "站点搜索已就绪"
                        svc.stationConfigured -> "常用站点已就绪"
                        else -> "未配置"
                    }
                    NioMetricRow("换电站数据", stationConfigLabel)
                    NioMetricRow("已同步数据 / 换电记录", "${svc.snapshotCount} / ${svc.confirmedCount}")
                    NioMetricRow("同步间隔", "${svc.pollIntervalSeconds} 秒")
                    Spacer(Modifier.height(10.dp))
                    GlassDivider()
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = when {
                            state.isPolling -> "正在同步…"
                            else -> "立即同步车况与换电站"
                        },
                        onClick = viewModel::triggerManualPoll,
                        enabled = !state.isPolling,
                        modifier = Modifier.fillMaxWidth(),
                        leadingIcon = Icons.Outlined.Refresh
                    )
                    if (!state.pollResultMessage.isNullOrBlank()) {
                        Text(
                            text = state.pollResultMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }

        }
        if (state.backendMode == BackendMode.MANUAL) {
        item(key = "direct") {
            var showDirectToken by remember { mutableStateOf(false) }
            var showDirectSecret by remember { mutableStateOf(false) }
            NioCard {
                NioSectionHeader(
                    title = "手动连接凭据",
                    subtitle = "使用已有的 NIO 访问凭据读取车辆状态"
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NioStatusPill(
                        text = if (state.directConfigured) "已启用" else "未配置",
                        tint = if (state.directConfigured) tokens.green else tokens.amber
                    )
                    NioStatusPill(
                        text = if (state.directConfigured && state.directVehicleId.isNotBlank()) "凭据完整" else "凭据不完整",
                        tint = if (state.directConfigured) tokens.blue else tokens.amber
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "访问凭据可能会过期，过期后需要重新填写。",
                    color = colors.textTertiary,
                    style = MaterialTheme.typography.labelSmall
                )
                Spacer(Modifier.height(10.dp))
                GlassTextField(
                    value = state.directToken,
                    onValueChange = viewModel::updateDirectToken,
                    label = "访问令牌",
                    placeholder = "NIO 访问令牌",
                    leadingIcon = Icons.Outlined.Key,
                    visualTransformation = if (showDirectToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        GlassTextButton(
                            text = if (showDirectToken) "隐藏" else "显示",
                            onClick = { showDirectToken = !showDirectToken }
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextField(
                        value = state.directVehicleId,
                        onValueChange = viewModel::updateDirectVehicleId,
                        label = "车辆标识",
                        placeholder = "车辆标识",
                        leadingIcon = Icons.Outlined.DirectionsCar,
                        modifier = Modifier.weight(1f)
                    )
                    GlassTextField(
                        value = state.directDeviceId,
                        onValueChange = viewModel::updateDirectDeviceId,
                        label = "设备标识",
                        placeholder = "设备标识",
                        leadingIcon = Icons.Outlined.PhoneAndroid,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                GlassTextField(
                    value = state.directAppSecret,
                    onValueChange = viewModel::updateDirectAppSecret,
                    label = "应用密钥",
                    placeholder = "请输入应用密钥",
                    leadingIcon = Icons.Outlined.Lock,
                    visualTransformation = if (showDirectSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        GlassTextButton(
                            text = if (showDirectSecret) "隐藏" else "显示",
                            onClick = { showDirectSecret = !showDirectSecret }
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextField(
                        value = state.directAppVer,
                        onValueChange = viewModel::updateDirectAppVer,
                        label = "应用版本",
                        placeholder = "6.9.0",
                        modifier = Modifier.weight(1f)
                    )
                    GlassTextField(
                        value = state.directDisplayName,
                        onValueChange = viewModel::updateDirectDisplayName,
                        label = "车辆名称",
                        placeholder = "我的蔚来",
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextField(
                        value = state.directModelType,
                        onValueChange = viewModel::updateDirectModelType,
                        label = "车型",
                        placeholder = "ET5T",
                        modifier = Modifier.weight(1f)
                    )
                    GlassTextField(
                        value = state.directModelTypeYear,
                        onValueChange = viewModel::updateDirectModelTypeYear,
                        label = "年款",
                        placeholder = "G1.2",
                        modifier = Modifier.weight(1f)
                    )
                    GlassTextField(
                        value = state.directTargetBatteryCapLevel.toString(),
                        onValueChange = viewModel::updateDirectTargetBatteryCapLevel,
                        label = "电池等级",
                        placeholder = "1",
                        modifier = Modifier.weight(0.7f)
                    )
                }
                if (!state.directTestResult.isNullOrBlank()) {
                    Text(state.directTestResult.orEmpty(), color = tokens.green, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(
                        text = "保存凭据",
                        onClick = viewModel::saveDirectConfig,
                        modifier = Modifier.weight(1f),
                        tone = GlassButtonTone.Primary
                    )
                    GlassButton(
                        text = if (state.isTestingDirect) "验证中…" else "验证连接",
                        onClick = viewModel::testDirectConnection,
                        enabled = !state.isTestingDirect,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        }
        if (state.backendMode != BackendMode.REMOTE) {
            item(key = "control_pin") {
                NioCard {
                    NioSectionHeader(
                        title = "车控 PIN",
                        subtitle = "车控 PIN 通过车控操作弹窗校验输入；本页只提供移除"
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "移除后，下次点击需要 PIN 的车控按钮时会重新弹出 PIN 校验窗口，校验通过后才会继续。",
                        color = colors.textTertiary,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = "移除车控 PIN",
                        onClick = viewModel::removeDirectControlPin,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Secondary
                    )
                }
            }
        }

        item(key = "battery") {
            NioCard {
                NioSectionHeader(
                    title = "换电站默认电池规格",
                    subtitle = "兼容蔚来 70/75/100/102/150 与乐道 60/85 kWh"
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BatteryReadinessMapper.defaultFilterOptions.forEach { option ->
                        GlassChip(
                            text = option,
                            selected = state.preferredBatteryType == option,
                            onClick = { viewModel.setPreferredBatteryType(option) }
                        )
                    }
                }
            }
        }

        item(key = "notifications") {
            val hasPostNotif = remember(notifTick) {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            }
            NioCard {
                NioSectionHeader(title = "通知", subtitle = "管理充电与换电提醒通知")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!hasPostNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        GlassButton(
                            text = "授权通知",
                            onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.weight(1f),
                            leadingIcon = Icons.Outlined.NotificationsActive
                        )
                    }
                    GlassButton(
                        text = "系统通知设置",
                        onClick = { context.startActivity(viewModel.buildAppNotificationSettingsIntent(context)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item(key = "about") {
            NioCard {
                NioSectionHeader(
                    title = "关于",
                    subtitle = "NIO Power Swap Assist · 社区版 Android 客户端"
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "本应用与蔚来 / 乐道官方无关。所有远程车控、换电下单与路线发送都需要你确认。",
                    color = colors.textTertiary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    if (confirmClearDirect) {
        GlassConfirmDialog(
            title = if (state.backendMode == BackendMode.EMBEDDED) "退出登录" else "清除本机凭据",
            message = "将清除保存在本机的 NIO 登录信息、车辆标识、设备标识、应用密钥和车控 PIN。",
            confirmText = "确认清除",
            onConfirm = {
                confirmClearDirect = false
                viewModel.clearDirectCredentials()
            },
            onDismissRequest = { confirmClearDirect = false },
            destructive = true
        )
    }
}
