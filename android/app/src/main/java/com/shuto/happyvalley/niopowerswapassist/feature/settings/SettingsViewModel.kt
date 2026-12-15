package com.shuto.happyvalley.niopowerswapassist.feature.settings

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.AppDesignStyle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.ServiceStatus
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import com.shuto.happyvalley.niopowerswapassist.core.security.UserPreferences
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SettingsUiState(
    val baseUrlInput: String = BackendConfig.DEFAULT_BASE_URL,
    val apiKeyInput: String = "",
    val controlKeyInput: String = "",
    val designStyle: AppDesignStyle = AppDesignStyle.CLASSIC,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val preferredBatteryType: String = "全部",
    val isTestingConnection: Boolean = false,
    val healthResult: String? = null,
    val serviceStatus: ServiceStatus? = null,
    val isPolling: Boolean = false,
    val pollResultMessage: String? = null,
    val smsMobile: String = "",
    val smsChallengeId: String = "",
    val smsCode: String = "",
    val isSendingSms: Boolean = false,
    val isLoggingIn: Boolean = false,
    val smsFeedback: String? = null,
    val noticeMessage: String? = null,
    val errorMessage: String? = null,
    val sseStatus: BackendEventStreamStatus = BackendEventStreamStatus.IDLE,
    val sseLastEventName: String? = null,
    val sseLastEventId: String? = null,
    val sseLastError: String? = null
)

class SettingsViewModel(
    private val repository: AppRepository
) : ViewModel() {

    private val formState = MutableStateFlow(SettingsUiState())

    val uiState: StateFlow<SettingsUiState> = combine(
        formState,
        repository.configStore.preferencesFlow,
        repository.sseStatus,
        repository.sseLastEventName,
        repository.sseLastEventId,
        repository.sseLastError
    ) { values ->
        val form = values[0] as SettingsUiState
        val prefs = values[1] as UserPreferences
        val sseStatus = values[2] as BackendEventStreamStatus
        val sseName = values[3] as? String
        val sseId = values[4] as? String
        val sseError = values[5] as? String
        form.copy(
            designStyle = prefs.designStyle,
            themeMode = prefs.themeMode,
            preferredBatteryType = prefs.preferredBatteryType,
            sseStatus = sseStatus,
            sseLastEventName = sseName,
            sseLastEventId = sseId,
            sseLastError = sseError
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsUiState())

    init {
        viewModelScope.launch {
            val config = repository.configStore.configFlow.first()
            formState.update {
                it.copy(
                    baseUrlInput = config.baseUrl,
                    apiKeyInput = config.apiKey,
                    controlKeyInput = config.controlKey
                )
            }
        }
    }

    fun updateBaseUrl(value: String) = formState.update {
        it.copy(baseUrlInput = BackendConfig.sanitizeSecretInput(value), errorMessage = null)
    }

    fun updateApiKey(value: String) {
        val hadInnerLineBreak = BackendConfig.containsInnerLineBreak(value)
        val sanitized = BackendConfig.sanitizeSecretInput(value)
        formState.update {
            it.copy(
                apiKeyInput = sanitized,
                errorMessage = if (hadInnerLineBreak) {
                    "检测到粘贴内容包含多行换行，已自动移除换行符，请展开核对 API Key"
                } else {
                    null
                }
            )
        }
    }

    fun updateControlKey(value: String) {
        val hadInnerLineBreak = BackendConfig.containsInnerLineBreak(value)
        val sanitized = BackendConfig.sanitizeSecretInput(value)
        formState.update {
            it.copy(
                controlKeyInput = sanitized,
                errorMessage = if (hadInnerLineBreak) {
                    "检测到粘贴内容包含多行换行，已自动移除换行符，请展开核对车控 Key"
                } else {
                    null
                }
            )
        }
    }

    fun updateSmsMobile(value: String) = formState.update {
        it.copy(smsMobile = BackendConfig.sanitizeSecretInput(value), errorMessage = null)
    }

    fun updateSmsCode(value: String) = formState.update {
        it.copy(smsCode = BackendConfig.sanitizeSecretInput(value), errorMessage = null)
    }
    fun clearMessages() = formState.update { it.copy(noticeMessage = null, errorMessage = null) }

    fun setDesignStyle(style: AppDesignStyle) {
        viewModelScope.launch { repository.configStore.setDesignStyle(style) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.configStore.setThemeMode(mode) }
    }

    fun setPreferredBatteryType(type: String) {
        viewModelScope.launch { repository.configStore.setPreferredBatteryType(type) }
    }

    fun saveBackendConfig() {
        val current = formState.value
        viewModelScope.launch {
            val saved = repository.configStore.saveBackendConfig(
                baseUrl = current.baseUrlInput,
                apiKey = current.apiKeyInput,
                controlKey = current.controlKeyInput
            )
            saved.onSuccess { cfg ->
                formState.update {
                    it.copy(
                        baseUrlInput = cfg.baseUrl,
                        apiKeyInput = cfg.apiKey,
                        controlKeyInput = cfg.controlKey,
                        noticeMessage = "后端配置已加密保存（Android Keystore AES-256-GCM）",
                        errorMessage = null
                    )
                }
                testConnection()
            }.onFailure { err ->
                formState.update { it.copy(errorMessage = err.message ?: "配置格式无效") }
            }
        }
    }

    fun testConnection() {
        viewModelScope.launch {
            formState.update { it.copy(isTestingConnection = true, errorMessage = null) }
            runCatching { repository.testConnection() }
                .onSuccess { (health, status) ->
                    formState.update {
                        it.copy(
                            isTestingConnection = false,
                            healthResult = health,
                            serviceStatus = status,
                            noticeMessage = "连接正常 · 历史快照 ${status.snapshotCount} 条"
                        )
                    }
                }
                .onFailure { err ->
                    formState.update {
                        it.copy(
                            isTestingConnection = false,
                            errorMessage = err.message ?: "后端连接测试失败"
                        )
                    }
                }
        }
    }

    fun triggerManualPoll() {
        val hasFixedStationPoller = formState.value.serviceStatus?.stationConfigured == true
        viewModelScope.launch {
            formState.update { it.copy(isPolling = true, errorMessage = null, pollResultMessage = null) }
            if (hasFixedStationPoller) {
                runCatching { repository.triggerPoll() }
                    .onSuccess { outcome ->
                        formState.update {
                            it.copy(
                                isPolling = false,
                                pollResultMessage = "${outcome.outcome}: ${outcome.message}"
                            )
                        }
                    }
                    .onFailure { err ->
                        formState.update {
                            it.copy(isPolling = false, errorMessage = err.message ?: "手动轮询失败")
                        }
                    }
            } else {
                runCatching {
                    repository.refreshVehicleAndOrders()
                    runCatching { repository.refreshCurrentStation() }
                    repository.testConnection()
                }.onSuccess { (health, status) ->
                    formState.update {
                        it.copy(
                            isPolling = false,
                            healthResult = health,
                            serviceStatus = status,
                            pollResultMessage = "已同步最新车况与换电站实时状态"
                        )
                    }
                }.onFailure { err ->
                    formState.update {
                        it.copy(isPolling = false, errorMessage = err.message ?: "实时同步失败")
                    }
                }
            }
        }
    }

    fun sendSmsChallenge() {
        val mobile = formState.value.smsMobile.trim()
        if (!Regex("^1[3-9][0-9]{9}$").matches(mobile)) {
            formState.update { it.copy(errorMessage = "请输入有效的 11 位中国大陆手机号") }
            return
        }
        viewModelScope.launch {
            formState.update { it.copy(isSendingSms = true, errorMessage = null, smsFeedback = null) }
            runCatching { repository.sendSmsChallenge(mobile) }
                .onSuccess { challenge ->
                    formState.update {
                        it.copy(
                            isSendingSms = false,
                            smsChallengeId = challenge.challengeId,
                            smsFeedback = "验证码已发送，有效期 ${challenge.expiresInSeconds} 秒"
                        )
                    }
                }
                .onFailure { err ->
                    formState.update {
                        it.copy(isSendingSms = false, errorMessage = err.message ?: "获取验证码失败")
                    }
                }
        }
    }

    fun loginWithSmsCode() {
        val state = formState.value
        val code = state.smsCode.trim()
        if (state.smsChallengeId.isBlank()) {
            formState.update { it.copy(errorMessage = "请先获取短信验证码") }
            return
        }
        if (!Regex("^[0-9]{4,8}$").matches(code)) {
            formState.update { it.copy(errorMessage = "请输入收到的数字验证码") }
            return
        }
        viewModelScope.launch {
            formState.update { it.copy(isLoggingIn = true, errorMessage = null) }
            runCatching { repository.loginWithCode(state.smsChallengeId, code) }
                .onSuccess { result ->
                    formState.update {
                        it.copy(
                            isLoggingIn = false,
                            smsCode = "",
                            smsFeedback = "登录成功（${result.resultCode}），后端已重载车辆客户端",
                            noticeMessage = "账号登录成功，正在刷新车辆状态"
                        )
                    }
                    testConnection()
                }
                .onFailure { err ->
                    formState.update {
                        it.copy(isLoggingIn = false, errorMessage = err.message ?: "验证码登录失败")
                    }
                }
        }
    }

    fun notificationDiagnostics(context: Context): String {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val liveNote = if (Build.VERSION.SDK_INT >= 36) {
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            if (nm?.canPostPromotedNotifications() == true) {
                "Android 16 实时更新胶囊已开启"
            } else {
                "Android 16 实时更新尚未授权（可在系统通知设置中打开）"
            }
        } else {
            "标准进度通知模式（Android ${Build.VERSION.RELEASE}）"
        }
        return (if (enabled) "通知权限已开启" else "通知权限未开启") + " · $liveNote"
    }

    fun buildAppNotificationSettingsIntent(context: Context): android.content.Intent =
        android.content.Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(repository) as T
    }
}
