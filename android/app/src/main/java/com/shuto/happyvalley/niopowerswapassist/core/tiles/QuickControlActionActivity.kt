package com.shuto.happyvalley.niopowerswapassist.core.tiles

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.NioAssistApplication
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioAssistTheme
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.ControlPinDialog
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.security.UserPreferences
import kotlinx.coroutines.launch

/**
 * Confirmation modal shown when user taps a Quick Settings Tile, preventing accidental blind control.
 */
class QuickControlActionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawAction = intent.getStringExtra(EXTRA_ACTION_API_NAME)
        val action = VehicleControlAction.entries.firstOrNull { it.apiAction == rawAction }
        if (action == null) {
            finish()
            return
        }
        val app = application as NioAssistApplication
        val repo = app.container.repository

        setContent {
            val prefs by repo.configStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
            val directConfig by repo.directConfig.collectAsStateWithLifecycle()
            val backendMode by repo.configStore.backendModeFlow.collectAsStateWithLifecycle(initialValue = BackendMode.REMOTE)
            NioAssistTheme(themeMode = prefs.themeMode) {
                val tokens = LocalNioTokens.current
                val scope = rememberCoroutineScope()
                var controlReady by remember { mutableStateOf(false) }
                var isRunning by remember { mutableStateOf(false) }
                var resultMsg by remember { mutableStateOf<String?>(null) }
                var showPinDialog by remember { mutableStateOf(false) }
                var pinValidating by remember { mutableStateOf(false) }
                var pinError by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(backendMode, directConfig) {
                    controlReady = if (backendMode == BackendMode.REMOTE) {
                        runCatching { repo.configStore.currentConfig().isControlConfigured }.getOrDefault(false)
                    } else {
                        directConfig?.isConfigured == true
                    }
                }

                NioCard(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = action.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = tokens.textPrimary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = when {
                            resultMsg != null -> resultMsg.orEmpty()
                            !controlReady -> "尚未完成车控配置，请打开 App 在「设置」中完成连接。"
                            else -> "即将发送「${action.title}」指令。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassButton(
                            text = if (resultMsg != null) "关闭" else "取消",
                            onClick = { finish() },
                            modifier = Modifier.weight(1f)
                        )

                        if (controlReady && resultMsg == null) {
                            GlassButton(
                                text = if (isRunning) "发送中…" else "确认执行",
                                enabled = !isRunning,
                                onClick = {
                                    val needsPinPrompt = action.requiresPin &&
                                        backendMode != BackendMode.REMOTE &&
                                        directConfig?.controlPin.isNullOrBlank()
                                    if (needsPinPrompt) {
                                        showPinDialog = true
                                        pinError = null
                                    } else {
                                        isRunning = true
                                        scope.launch {
                                            runCatching { repo.executeVehicleAction(action) }
                                                .onSuccess { out ->
                                                    isRunning = false
                                                    resultMsg = "指令已发送"
                                                }
                                                .onFailure { err ->
                                                    isRunning = false
                                                    resultMsg = err.message ?: "执行失败"
                                                }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                tone = GlassButtonTone.Primary
                            )
                        }
                    }
                }

                if (showPinDialog) {
                    ControlPinDialog(
                        validating = pinValidating,
                        errorMessage = pinError,
                        onDismiss = {
                            if (!pinValidating) {
                                showPinDialog = false
                                pinError = null
                            }
                        },
                        onConfirm = { pin ->
                            if (!pinValidating) {
                                pinValidating = true
                                pinError = null
                                scope.launch {
                                    val validation = runCatching { repo.verifyControlPin(pin) }
                                    if (validation.isFailure) {
                                        pinValidating = false
                                        pinError = validation.exceptionOrNull()?.message ?: "车控 PIN 校验失败"
                                    } else if (validation.getOrNull() != true) {
                                        pinValidating = false
                                        pinError = "车控 PIN 不正确，请重新输入"
                                    } else {
                                        runCatching { repo.configStore.setDirectControlPin(pin) }
                                            .onSuccess {
                                                pinValidating = false
                                                showPinDialog = false
                                                isRunning = true
                                                scope.launch {
                                                    runCatching { repo.executeVehicleAction(action) }
                                                        .onSuccess { out ->
                                                            isRunning = false
                                                            resultMsg = "指令已发送"
                                                        }
                                                        .onFailure { err ->
                                                            isRunning = false
                                                            resultMsg = err.message ?: "执行失败"
                                                        }
                                                }
                                            }
                                            .onFailure { err ->
                                                pinValidating = false
                                                pinError = err.message ?: "车控 PIN 保存失败"
                                            }
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_ACTION_API_NAME = "extra_action_api_name"
    }
}
