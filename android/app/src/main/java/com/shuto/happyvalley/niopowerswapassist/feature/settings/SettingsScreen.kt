package com.shuto.happyvalley.niopowerswapassist.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.BuildConfig
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.AppDesignStyle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val context = LocalContext.current

    var showApiKey by remember { mutableStateOf(false) }
    var showControlKey by remember { mutableStateOf(false) }
    var notifTick by remember { mutableStateOf(0) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { notifTick++ }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.errorMessage.isNullOrBlank()) {
            NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                Text(
                    text = state.errorMessage.orEmpty(),
                    color = tokens.red,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        if (!state.noticeMessage.isNullOrBlank()) {
            NioCard(backgroundColor = tokens.green.copy(alpha = 0.12f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = tokens.green)
                    Text(
                        text = state.noticeMessage.orEmpty(),
                        color = tokens.green,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        // 1. Dual Design Style & Theme Mode Switcher
        NioCard {
                NioSectionHeader(
                    title = "界面风格（秒级无重启切换）",
                    subtitle = "共用全部数据与内核，随时比较两种设计语言",
                    trailing = {
                        NioStatusPill(
                            text = state.designStyle.label,
                            tint = tokens.blue,
                            icon = Icons.Outlined.Palette
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppDesignStyle.entries.forEach { style ->
                        val selected = state.designStyle == style
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = MaterialTheme.shapes.medium,
                            color = if (selected) tokens.blue.copy(alpha = 0.14f) else tokens.surfaceSecondary,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) tokens.blue else tokens.hairline
                            ),
                            onClick = { viewModel.setDesignStyle(style) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = style.label,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (selected) tokens.blue else tokens.textPrimary
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = style.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = state.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size)
                        ) {
                            Text(mode.label)
                        }
                    }
                }
        }

        // 2. Backend Config
        NioCard {
                NioSectionHeader(
                    title = "后端服务器配置",
                    subtitle = "凭据经 Android Keystore AES-256-GCM 加密保存",
                    trailing = {
                        NioStatusPill(
                            text = state.sseStatus.title,
                            tint = when (state.sseStatus) {
                                BackendEventStreamStatus.CONNECTED -> tokens.green
                                BackendEventStreamStatus.AUTHENTICATION_FAILED -> tokens.red
                                BackendEventStreamStatus.CONNECTING, BackendEventStreamStatus.RECONNECTING -> tokens.amber
                                else -> tokens.textSecondary
                            },
                            pulsing = state.sseStatus == BackendEventStreamStatus.CONNECTED
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = state.baseUrlInput,
                    onValueChange = viewModel::updateBaseUrl,
                    label = { Text("后端地址 (HTTP / HTTPS)") },
                    placeholder = { Text("http://192.168.1.100:8080") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.apiKeyInput,
                    onValueChange = viewModel::updateApiKey,
                    label = { Text("API Key（32–512 字符）") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                if (showApiKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "显示或隐藏 API Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.controlKeyInput,
                    onValueChange = viewModel::updateControlKey,
                    label = { Text("车控 Key（可选，用于锁车/空调/下单）") },
                    singleLine = true,
                    visualTransformation = if (showControlKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showControlKey = !showControlKey }) {
                            Icon(
                                if (showControlKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = "显示或隐藏车控 Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = viewModel::saveBackendConfig,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Key, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("保存配置")
                    }
                    OutlinedButton(
                        onClick = viewModel::testConnection,
                        enabled = !state.isTestingConnection,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (state.isTestingConnection) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.height(16.dp).width(16.dp))
                        } else {
                            Icon(Icons.Outlined.CloudDone, contentDescription = null)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("测试连接")
                    }
                }
                state.serviceStatus?.let { svc ->
                    Spacer(Modifier.height(10.dp))
                    NioMetricRow("健康检查", state.healthResult ?: "ok", tokens.green)
                    NioMetricRow("车辆配置", if (svc.vehicleConfigured) "已绑定" else "未配置")
                    val stationConfigLabel = when {
                        svc.stationConfigured && svc.stationTemplateConfigured -> "动态查站 + 单站轮询"
                        svc.stationTemplateConfigured -> "动态查站已就绪"
                        svc.stationConfigured -> "单站轮询已就绪"
                        else -> "未配置"
                    }
                    NioMetricRow("换电站配置", stationConfigLabel)
                    NioMetricRow("已采快照 / 换电记录", "${svc.snapshotCount} / ${svc.confirmedCount}")
                    NioMetricRow("轮询周期", "${svc.pollIntervalSeconds} 秒")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = viewModel::triggerManualPoll,
                        enabled = !state.isPolling,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                svc.stationConfigured && state.isPolling -> "正在执行后端轮询…"
                                svc.stationConfigured -> "立即触发单站轮询"
                                state.isPolling -> "正在同步实时数据…"
                                else -> "立即同步车况与换电站"
                            }
                        )
                    }
                }
                if (!state.pollResultMessage.isNullOrBlank()) {
                    Text(
                        text = state.pollResultMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
        }

        // 3. Account SMS Login
        NioCard {
                NioSectionHeader(
                    title = "蔚来 / 乐道账号短信登录",
                    subtitle = "验证码直连你的后端完成绑定；App 本地不保存手机号与 Token"
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.smsMobile,
                        onValueChange = viewModel::updateSmsMobile,
                        label = { Text("11 位手机号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = viewModel::sendSmsChallenge,
                        enabled = !state.isSendingSms
                    ) {
                        Text(if (state.isSendingSms) "发送中" else "获取验证码")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.smsCode,
                        onValueChange = viewModel::updateSmsCode,
                        label = { Text("短信验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = viewModel::loginWithSmsCode,
                        enabled = !state.isLoggingIn
                    ) {
                        Text(if (state.isLoggingIn) "登录中" else "提交登录")
                    }
                }
                if (!state.smsFeedback.isNullOrBlank()) {
                    Text(
                        text = state.smsFeedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.green,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
        }

        // 4. Preferred Battery Tier (NIO + ONVO)
        NioCard {
                NioSectionHeader(
                    title = "换电站默认筛选电池规格",
                    subtitle = "同时兼容蔚来 (70/75/100/102/150) 与乐道 (60/85 kWh)"
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BatteryReadinessMapper.defaultFilterOptions.forEach { option ->
                        FilterChip(
                            selected = state.preferredBatteryType == option,
                            onClick = { viewModel.setPreferredBatteryType(option) },
                            label = { Text(option) }
                        )
                    }
                }
        }

        // 5. Notifications & Diagnostics
        val diag = remember(notifTick) { viewModel.notificationDiagnostics(context) }
        val hasPostNotif = remember(notifTick) {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        NioCard {
                NioSectionHeader(
                    title = "通知与系统诊断",
                    subtitle = diag
                )
                Spacer(Modifier.height(10.dp))
                NioMetricRow("应用版本", "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                NioMetricRow("地图引擎", PlatformMapProvider.engineName)
                NioMetricRow("SSE 实时流状态", state.sseStatus.title)
                if (!state.sseLastEventName.isNullOrBlank()) {
                    NioMetricRow("最近事件", "${state.sseLastEventName} (${state.sseLastEventId ?: "-"})")
                }
                val sseError = state.sseLastError
                if (!sseError.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = tokens.amber.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "最近流提示",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = tokens.amber
                            )
                            Text(
                                text = sseError,
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.textPrimary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!hasPostNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Button(
                            onClick = { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.NotificationsActive, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("授权通知")
                        }
                    }
                    OutlinedButton(
                        onClick = { context.startActivity(viewModel.buildAppNotificationSettingsIntent(context)) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("系统通知设置")
                    }
            }
        }
    }
}
