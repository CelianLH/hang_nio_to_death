package com.shuto.happyvalley.niopowerswapassist.feature.settings

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.BottomNavStyle
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.ServiceStatus
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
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
    val allowInsecureTlsInput: Boolean = false,
    val directToken: String = "",
    val directVehicleId: String = "",
    val directDeviceId: String = "",
    val directAppSecret: String = "",
    val directIdentityDigest: String = "",
    val directAppVer: String = NioDirectConfig.DEFAULT_APP_VER,
    val directHashType: String = "md5",
    val directDisplayName: String = "我的蔚来",
    val directModelType: String = "ET5T",
    val directModelTypeYear: String = "G1.2",
    val directTargetBatteryCapLevel: Int = 1,
    val directEnabled: Boolean = false,
    val directConfigured: Boolean = false,
    val backendMode: BackendMode = BackendMode.REMOTE,
    val isTestingDirect: Boolean = false,
    val directTestResult: String? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val bottomNavStyle: BottomNavStyle = BottomNavStyle.LIQUID_GLASS,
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
        repository.sseLastError,
        repository.configStore.backendModeFlow,
        repository.configStore.directConfigFlow
    ) { values ->
        val form = values[0] as SettingsUiState
        val prefs = values[1] as UserPreferences
        val sseStatus = values[2] as BackendEventStreamStatus
        val sseName = values[3] as? String
        val sseId = values[4] as? String
        val sseError = values[5] as? String
        val mode = values[6] as BackendMode
        val directConfig = values[7] as NioDirectConfig
        form.copy(
            directConfigured = directConfig.isConfigured,
            backendMode = mode,
            directEnabled = mode != BackendMode.REMOTE,
            themeMode = prefs.themeMode,
            bottomNavStyle = prefs.bottomNavStyle,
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
            val direct = repository.configStore.currentDirectConfig()
            formState.update {
                it.copy(
                    baseUrlInput = config.baseUrl,
                    apiKeyInput = config.apiKey,
                    controlKeyInput = config.controlKey,
                    allowInsecureTlsInput = config.allowInsecureTls,
                    directToken = direct.token,
                    directVehicleId = direct.vehicleId,
                    directDeviceId = direct.deviceId,
                    directAppSecret = if (direct.appSecret == NioDirectConfig.DEFAULT_SECRET) "" else direct.appSecret,
                    directIdentityDigest = direct.identityDigest,
                    directAppVer = direct.appVer,
                    directHashType = direct.hashType,
                    directDisplayName = direct.displayName,
                    directModelType = direct.modelType ?: "ET5T",
                    directModelTypeYear = direct.modelTypeYear,
                    directTargetBatteryCapLevel = direct.targetBatteryCapLevel,
                    directEnabled = direct.enabled
                )
            }
        }
    }

    fun updateDirectToken(value: String) = formState.update {
        it.copy(directToken = NioDirectConfig.cleanToken(value), errorMessage = null)
    }

    fun updateDirectVehicleId(value: String) = formState.update {
        it.copy(directVehicleId = NioDirectConfig.cleanVehicleId(value), errorMessage = null)
    }

    fun updateDirectDeviceId(value: String) = formState.update {
        it.copy(directDeviceId = NioDirectConfig.cleanDeviceId(value), errorMessage = null)
    }

    fun updateDirectAppSecret(value: String) = formState.update {
        it.copy(directAppSecret = NioDirectConfig.cleanHex(value), errorMessage = null)
    }

    fun updateDirectIdentityDigest(value: String) = formState.update {
        it.copy(directIdentityDigest = value.trim(), errorMessage = null)
    }

    fun removeDirectControlPin() {
        viewModelScope.launch {
            runCatching { repository.configStore.setDirectControlPin("") }
                .onSuccess {
                    formState.update { it.copy(noticeMessage = "已移除车控 PIN", errorMessage = null) }
                }
                .onFailure { err -> formState.update { it.copy(errorMessage = err.message ?: "移除车控 PIN 失败") } }
        }
    }


    fun updateDirectAppVer(value: String) = formState.update {
        it.copy(directAppVer = value.trim(), errorMessage = null)
    }

    fun updateDirectModelType(value: String) = formState.update {
        it.copy(directModelType = value.filter { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' }.take(40), errorMessage = null)
    }

    fun updateDirectModelTypeYear(value: String) = formState.update {
        it.copy(directModelTypeYear = value.filter { ch -> ch.isLetterOrDigit() || ch == '.' }.take(16), errorMessage = null)
    }

    fun updateDirectTargetBatteryCapLevel(value: String) = formState.update {
        it.copy(
            directTargetBatteryCapLevel = value.filter(Char::isDigit).take(1).toIntOrNull()?.coerceIn(1, 8) ?: 1,
            errorMessage = null
        )
    }

    fun updateDirectDisplayName(value: String) = formState.update {
        it.copy(directDisplayName = value, errorMessage = null)
    }

    fun updateDirectHashType(value: String) = formState.update {
        it.copy(directHashType = value, errorMessage = null)
    }

    fun updateDirectEnabled(value: Boolean) = formState.update {
        it.copy(directEnabled = value, errorMessage = null)
    }

    fun setBackendMode(mode: BackendMode) {
        viewModelScope.launch {
            repository.configStore.setBackendMode(mode)
            formState.update {
                it.copy(
                    backendMode = mode,
                    directEnabled = mode != BackendMode.REMOTE,
                    errorMessage = null,
                    directTestResult = null,
                    serviceStatus = null,
                    healthResult = null,
                    pollResultMessage = null
                )
            }
        }
    }

    fun saveDirectConfig() {
        val current = formState.value
        viewModelScope.launch {
            val existing = repository.configStore.currentDirectConfig()
            val config = NioDirectConfig(
                token = current.directToken,
                vehicleId = current.directVehicleId,
                deviceId = current.directDeviceId,
                appId = existing.appId,
                appSecret = current.directAppSecret,
                identityDigest = current.directIdentityDigest,
                appVer = current.directAppVer,
                hashType = current.directHashType,
                displayName = current.directDisplayName,
                modelType = current.directModelType.trim().ifBlank { existing.modelType },
                modelTypeYear = current.directModelTypeYear.trim().ifBlank { "G1.2" },
                targetBatteryCapLevel = current.directTargetBatteryCapLevel.coerceIn(1, 8),
                enabled = current.backendMode != BackendMode.REMOTE
            )
            repository.configStore.saveDirectConfig(config)
                .onSuccess { saved ->
                    formState.update {
                        it.copy(
                            directToken = saved.token,
                            directVehicleId = saved.vehicleId,
                            directDeviceId = saved.deviceId,
                            directAppSecret = saved.appSecret,
                            directEnabled = saved.enabled,
                            noticeMessage = "访问凭据已保存",
                            errorMessage = null
                        )
                    }
                    if (saved.enabled) testDirectConnection()
                }
                .onFailure { err ->
                    formState.update { it.copy(errorMessage = err.message ?: "直连凭据保存失败") }
                }
        }
    }

    fun testDirectConnection() {
        val current = formState.value
        if (current.directToken.isBlank() || current.directVehicleId.isBlank() || current.directDeviceId.isBlank()) {
            formState.update { it.copy(errorMessage = "请先填写访问令牌、车辆标识与设备标识") }
            return
        }
        viewModelScope.launch {
            formState.update { it.copy(isTestingDirect = true, errorMessage = null, directTestResult = null) }
            val existing = repository.configStore.currentDirectConfig()
            val config = NioDirectConfig(
                token = current.directToken,
                vehicleId = current.directVehicleId,
                deviceId = current.directDeviceId,
                appId = existing.appId,
                appSecret = current.directAppSecret,
                identityDigest = current.directIdentityDigest,
                appVer = current.directAppVer,
                hashType = current.directHashType,
                displayName = current.directDisplayName,
                modelType = current.directModelType.trim().ifBlank { existing.modelType },
                modelTypeYear = current.directModelTypeYear.trim().ifBlank { "G1.2" },
                targetBatteryCapLevel = current.directTargetBatteryCapLevel.coerceIn(1, 8),
                enabled = true
            )
            runCatching { repository.testDirectNio(config) }
                .onSuccess { message -> formState.update { it.copy(isTestingDirect = false, directTestResult = message) } }
                .onFailure { err -> formState.update { it.copy(isTestingDirect = false, errorMessage = err.message ?: "连接验证失败") } }
        }
    }

    fun updateBaseUrl(value: String) = formState.update {
        it.copy(
            baseUrlInput = BackendConfig.sanitizeSecretInput(value),
            serviceStatus = null,
            healthResult = null,
            errorMessage = null
        )
    }

    fun updateApiKey(value: String) {
        val hadInnerLineBreak = BackendConfig.containsInnerLineBreak(value)
        val sanitized = BackendConfig.sanitizeSecretInput(value)
        formState.update {
            it.copy(
                apiKeyInput = sanitized,
                errorMessage = if (hadInnerLineBreak) {
                    "检测到内容包含换行，已自动移除，请展开核对访问令牌"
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
                    "检测到内容包含换行，已自动移除，请展开核对车控访问密钥"
                } else {
                    null
                }
            )
        }
    }

    fun updateAllowInsecureTls(value: Boolean) = formState.update {
        it.copy(allowInsecureTlsInput = value, errorMessage = null)
    }

    fun updateSmsMobile(value: String) = formState.update {
        it.copy(smsMobile = BackendConfig.sanitizeSecretInput(value), errorMessage = null)
    }

    fun updateSmsCode(value: String) = formState.update {
        it.copy(smsCode = BackendConfig.sanitizeSecretInput(value), errorMessage = null)
    }
    fun clearMessages() = formState.update { it.copy(noticeMessage = null, errorMessage = null) }

    fun retryRealtime() {
        repository.retryRealtime()
    }

    fun clearCredentials() {
        viewModelScope.launch {
            repository.configStore.clearBackendConfig()
            formState.update {
                it.copy(
                    apiKeyInput = "",
                    controlKeyInput = "",
                    serviceStatus = null,
                    healthResult = null,
                    pollResultMessage = null,
                    noticeMessage = "已清除本机保存的连接密钥",
                    errorMessage = null
                )
            }
        }
    }

    fun clearDirectCredentials() {
        viewModelScope.launch {
            repository.configStore.clearDirectCredentials()
            repository.clearLocalVehicleSession()
            formState.update {
                it.copy(
                    directToken = "",
                    directVehicleId = "",
                    directDeviceId = "",
                    directAppSecret = "",
                    directIdentityDigest = "",
                    directConfigured = false,
                    directEnabled = false,
                    directTestResult = null,
                    errorMessage = null,
                    noticeMessage = "已退出本机账号并清除登录信息"
                )
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.configStore.setThemeMode(mode) }
    }

    fun setBottomNavStyle(style: BottomNavStyle) {
        viewModelScope.launch { repository.configStore.setBottomNavStyle(style) }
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
                controlKey = current.controlKeyInput,
                allowInsecureTls = current.allowInsecureTlsInput
            )
            saved.onSuccess { cfg ->
                formState.update {
                    it.copy(
                        baseUrlInput = cfg.baseUrl,
                        apiKeyInput = cfg.apiKey,
                        controlKeyInput = cfg.controlKey,
                        allowInsecureTlsInput = cfg.allowInsecureTls,
                        noticeMessage = "服务配置已保存",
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
            val direct = repository.configStore.currentDirectConfig()
            if (direct.enabled && direct.isConfigured) {
                runCatching { repository.testDirectNio(direct) }
                    .onSuccess { message ->
                        formState.update {
                            it.copy(
                                isTestingConnection = false,
                                healthResult = message,
                                noticeMessage = "连接正常"
                            )
                        }
                    }
                    .onFailure { err ->
                        formState.update {
                            it.copy(isTestingConnection = false, errorMessage = err.message ?: "连接验证失败")
                        }
                    }
                return@launch
            }
            runCatching { repository.testConnection() }
                .onSuccess { (health, status) ->
                    formState.update {
                        it.copy(
                            isTestingConnection = false,
                            healthResult = health,
                            serviceStatus = status,
                            noticeMessage = "连接正常"
                        )
                    }
                }
                .onFailure { err ->
                    formState.update {
                        it.copy(
                            isTestingConnection = false,
                            errorMessage = err.message ?: "连接验证失败"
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
                            it.copy(isPolling = false, errorMessage = err.message ?: "同步失败")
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
                            smsFeedback = "登录成功，正在同步车辆状态",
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
