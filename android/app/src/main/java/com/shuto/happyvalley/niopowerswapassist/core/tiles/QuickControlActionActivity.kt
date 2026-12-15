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
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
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
            NioAssistTheme(designStyle = prefs.designStyle, themeMode = prefs.themeMode) {
                val tokens = LocalNioTokens.current
                val scope = rememberCoroutineScope()
                var controlReady by remember { mutableStateOf(false) }
                var isRunning by remember { mutableStateOf(false) }
                var resultMsg by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(Unit) {
                    controlReady = repo.configStore.currentConfig().isControlConfigured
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
                            !controlReady -> "尚未配置车控 Key，请打开 App 在「设置」中完成配置。"
                            else -> "即将向实车发送「${action.title}」指令。仅发送一次，不会自动重试。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { finish() },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (resultMsg != null) "关闭" else "取消") }

                        if (controlReady && resultMsg == null) {
                            Button(
                                enabled = !isRunning,
                                onClick = {
                                    isRunning = true
                                    scope.launch {
                                        runCatching { repo.executeVehicleAction(action) }
                                            .onSuccess { out ->
                                                isRunning = false
                                                resultMsg = "指令已发送：${out.status}"
                                            }
                                            .onFailure { err ->
                                                isRunning = false
                                                resultMsg = err.message ?: "执行失败"
                                            }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text(if (isRunning) "发送中…" else "确认执行") }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_ACTION_API_NAME = "extra_action_api_name"
    }
}
