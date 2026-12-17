package com.shuto.happyvalley.niopowerswapassist.feature.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.network.NioCaptchaAction
import com.shuto.happyvalley.niopowerswapassist.core.network.NioCaptchaProof
import com.shuto.happyvalley.niopowerswapassist.core.network.NioCaptchaRequiredException
import com.shuto.happyvalley.niopowerswapassist.core.network.NioLoginClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioLoginResult
import com.shuto.happyvalley.niopowerswapassist.core.network.NioPushClient
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val isConfigured: Boolean = false,
    val mode: BackendMode = BackendMode.REMOTE,
    val needsBackendLogin: Boolean = false,
    val directDeviceId: String = "",
    val directClientId: String = "",
    val isDirectChallenge: Boolean = false,
    val baseUrl: String = "",
    val mobile: String = "",
    val code: String = "",
    val challengeId: String? = null,
    val challengeExpiresInSeconds: Int = 0,
    val cooldownSeconds: Int = 0,
    val isSendingCode: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val outcome: NioLoginResult? = null,
    val isCaptchaVisible: Boolean = false,
    val captchaAction: NioCaptchaAction? = null,
    val captchaId: String = "",
    val captchaType: String = "netease"
) {
    val canSendCode: Boolean
        get() = when (mode) {
            BackendMode.EMBEDDED -> directDeviceId.length == 32
            BackendMode.REMOTE -> isConfigured
            BackendMode.MANUAL -> false
        } && Regex("^1[3-9]\\d{9}$").matches(mobile) &&
            !isSendingCode &&
            !isSubmitting &&
            cooldownSeconds == 0

    val canSubmit: Boolean
        get() = when (mode) {
            BackendMode.EMBEDDED -> directDeviceId.length == 32
            BackendMode.REMOTE -> isConfigured
            BackendMode.MANUAL -> false
        } && challengeId != null &&
            code.length == 6 &&
            !isSendingCode &&
            !isSubmitting
}

/**
 * iOS `NIOLoginView` parity:
 * - backend must be configured before requesting a code
 * - 11-digit mainland mobile, auto strips a pasted +86 / 86 prefix
 * - 6-digit numeric code, one challenge is consumed per submit
 * - 60-second resend cooldown
 * - challenge is cleared after any submit result, success or failure
 * - outcome banner exposes backendConfigSaved / vehicleClientReloaded
 */
class LoginViewModel(
    private val repository: AppRepository
) : ViewModel() {

    private val local = MutableStateFlow(LoginUiState())
    private var cooldownJob: Job? = null
    private val directLogin = NioLoginClient()
    private val pushClient = NioPushClient()

    val uiState: StateFlow<LoginUiState> = combine(
        repository.configStore.configFlow,
        repository.needsLogin,
        repository.configStore.backendModeFlow,
        local
    ) { config, needsLogin, mode, state ->
        state.copy(
            isConfigured = config.isConfigured,
            mode = mode,
            needsBackendLogin = needsLogin && mode == BackendMode.REMOTE,
            baseUrl = config.baseUrl
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoginUiState())

    init {
        viewModelScope.launch {
            val deviceId = repository.configStore.ensureEmbeddedDeviceId(repository.embeddedDeviceId)
            val clientId = repository.configStore.embeddedLoginClientId()
            local.update { it.copy(directDeviceId = deviceId, directClientId = clientId) }
        }
    }

    fun useEmbeddedMode() {
        setMode(BackendMode.EMBEDDED)
    }

    fun useOfficialDeviceId() {
        val official = repository.embeddedDeviceId ?: return
        viewModelScope.launch {
            val deviceId = repository.configStore.setEmbeddedDeviceId(official)
            local.update {
                it.copy(
                    directDeviceId = deviceId,
                    directClientId = repository.configStore.embeddedLoginClientId(),
                    challengeId = null,
                    challengeExpiresInSeconds = 0,
                    isDirectChallenge = false,
                    errorMessage = "设备标识已更新，请重新获取验证码。"
                )
            }
        }
    }

    fun resetDeviceId() {
        viewModelScope.launch {
            val deviceId = repository.configStore.resetEmbeddedDeviceId()
            local.update {
                it.copy(
                    directDeviceId = deviceId,
                    directClientId = repository.configStore.embeddedLoginClientId(),
                    challengeId = null,
                    challengeExpiresInSeconds = 0,
                    isDirectChallenge = false,
                    errorMessage = "设备标识已重置，请重新获取验证码。"
                )
            }
        }
    }

    fun setMode(mode: BackendMode) {
        viewModelScope.launch {
            repository.configStore.setBackendMode(mode)
            if (mode == BackendMode.EMBEDDED) {
                val deviceId = repository.configStore.ensureEmbeddedDeviceId(repository.embeddedDeviceId)
                local.update { it.copy(directDeviceId = deviceId, errorMessage = null) }
            } else {
                local.update { it.copy(errorMessage = null, challengeId = null, isDirectChallenge = false) }
            }
        }
    }

    fun updateDirectClientId(raw: String) {
        val value = raw.trim()
        local.update { it.copy(directClientId = value, errorMessage = null) }
        viewModelScope.launch { repository.configStore.setEmbeddedLoginClientId(value) }
    }

    fun updateDirectDeviceId(raw: String) {
        local.update { it.copy(directDeviceId = NioDirectConfig.cleanDeviceId(raw), errorMessage = null) }
    }

    fun updateMobile(raw: String) {
        var digits = raw.filter { it.isDigit() }
        if (digits.length == 13 && digits.startsWith("86")) digits = digits.drop(2)
        if (digits.length > 11) digits = digits.take(11)
        local.update { it.copy(mobile = digits, errorMessage = null) }
    }

    fun updateCode(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(6)
        local.update { it.copy(code = digits, errorMessage = null) }
    }

    fun sendCode() {
        val state = uiState.value
        if (state.mode == BackendMode.MANUAL) {
            local.update { it.copy(errorMessage = "当前使用手动凭据，无需短信登录") }
            return
        }
        val directMode = state.mode == BackendMode.EMBEDDED
        if (directMode && state.directDeviceId.length != 32) {
            local.update { it.copy(errorMessage = "设备标识尚未准备好，请稍后重试") }
            return
        }
        if (state.mode == BackendMode.REMOTE && !state.isConfigured) {
            local.update { it.copy(errorMessage = "请先在设置中完成服务配置") }
            return
        }
        if (!Regex("^1[3-9]\\d{9}$").matches(state.mobile)) {
            local.update { it.copy(errorMessage = "请输入有效的 11 位中国大陆手机号") }
            return
        }
        if (state.isSendingCode || state.isSubmitting || state.cooldownSeconds > 0) return
        requestSms(directMode, state, null)
    }

    private fun requestSms(directMode: Boolean, state: LoginUiState, captcha: NioCaptchaProof?) {
        viewModelScope.launch {
            local.update { it.copy(isSendingCode = true, errorMessage = null, outcome = null) }
            val result = if (directMode) {
                runCatching {
                    val clientId = state.directClientId.ifBlank {
                        pushClient.registerClient(state.directDeviceId).also { registered ->
                            repository.configStore.setEmbeddedLoginClientId(registered)
                        }
                    }
                    if (clientId != state.directClientId) {
                        local.update { it.copy(directClientId = clientId) }
                    }
                    directLogin.sendSms(state.directDeviceId, state.mobile, clientId, captcha)
                }.map { challenge -> Triple(challenge.challengeId, challenge.expiresInSeconds, true) }
            } else {
                runCatching { repository.sendSmsChallenge(state.mobile) }
                    .map { challenge -> Triple(challenge.challengeId, challenge.expiresInSeconds, false) }
            }
            result.onSuccess { (challengeId, expires, direct) ->
                local.update {
                    it.copy(
                        isSendingCode = false,
                        challengeId = challengeId,
                        challengeExpiresInSeconds = expires,
                        isDirectChallenge = direct,
                        code = "",
                        isCaptchaVisible = false,
                        captchaAction = null
                    )
                }
                startCooldown(60)
            }.onFailure { err ->
                if (err is NioCaptchaRequiredException && directMode) {
                    showCaptcha(err)
                    return@onFailure
                }
                local.update {
                    it.copy(
                        isSendingCode = false,
                        challengeId = null,
                        isDirectChallenge = false,
                        errorMessage = err.message ?: "获取短信验证码失败"
                    )
                }
            }
        }
    }

    private fun showCaptcha(error: NioCaptchaRequiredException) {
        local.update {
            it.copy(
                isSendingCode = false,
                isSubmitting = false,
                isCaptchaVisible = true,
                captchaAction = error.action,
                captchaId = error.captchaId,
                captchaType = error.captchaType,
                errorMessage = "请完成人机验证后继续"
            )
        }
    }

    fun onCaptchaSolved(ticket: String) {
        val current = local.value
        val action = current.captchaAction ?: return
        if (ticket.isBlank()) {
            dismissCaptcha("人机验证未返回有效票据")
            return
        }
        val proof = NioCaptchaProof(current.captchaId, current.captchaType, ticket)
        local.update { it.copy(isCaptchaVisible = false, captchaAction = null, errorMessage = null) }
        when (action) {
            NioCaptchaAction.SEND_SMS -> {
                val state = uiState.value
                if (state.mode != BackendMode.EMBEDDED) {
                    dismissCaptcha("远程模式不需要本机人机验证")
                    return
                }
                requestSms(true, state, proof)
            }
            NioCaptchaAction.LOGIN -> submitInternal(proof)
        }
    }

    fun dismissCaptcha(message: String = "已取消人机验证") {
        local.update {
            it.copy(
                isCaptchaVisible = false,
                captchaAction = null,
                errorMessage = message
            )
        }
    }

    fun submit() {
        submitInternal(null)
    }

    private fun submitInternal(captcha: NioCaptchaProof?) {
        val state = uiState.value
        val challengeId = state.challengeId
        if (challengeId.isNullOrBlank()) {
            local.update { it.copy(errorMessage = "请先获取短信验证码") }
            return
        }
        if (state.code.length != 6) {
            local.update { it.copy(errorMessage = "请输入 6 位短信验证码") }
            return
        }
        if (state.isSubmitting) return
        viewModelScope.launch {
            local.update { it.copy(isSubmitting = true, errorMessage = null) }
            if (state.isDirectChallenge) {
                runCatching {
                    directLogin.login(challengeId, state.code, state.directDeviceId, state.directClientId, captcha)
                }.onSuccess { success ->
                    val saved = repository.configStore.saveDirectConfig(
                        NioDirectConfig(
                            token = success.token,
                            vehicleId = success.vehicleId,
                            deviceId = state.directDeviceId,
                            appId = success.appId,
                            displayName = success.displayName,
                            modelType = success.modelType,
                            imageUrl = success.imageUrl,
                            enabled = true
                        )
                    )
                    saved.onSuccess {
                        repository.configStore.setBackendMode(BackendMode.EMBEDDED)
                        local.update { current ->
                            current.copy(
                                isSubmitting = false,
                                challengeId = null,
                                challengeExpiresInSeconds = 0,
                                isDirectChallenge = false,
                                code = "",
                                isCaptchaVisible = false,
                                captchaAction = null,
                                outcome = NioLoginResult(
                                    resultCode = "success",
                                    backendConfigSaved = null,
                                    vehicleClientReloaded = true
                                )
                            )
                        }
                        runCatching { repository.refreshVehicleAndOrders() }
                    }.onFailure { err ->
                        local.update {
                            it.copy(
                                isSubmitting = false,
                                challengeId = null,
                                isDirectChallenge = false,
                                code = "",
                                errorMessage = err.message ?: "访问凭据保存失败"
                            )
                        }
                    }
                }.onFailure { err ->
                    if (err is NioCaptchaRequiredException) {
                        showCaptcha(err)
                        return@onFailure
                    }
                    android.util.Log.e("NioLogin", "direct login failed: ${err.message}", err)
                    val message = err.message ?: "NIO 短信登录失败"
                    val risk = message.contains("安全风险") || message.contains("400-999-6699")
                    val newDeviceId = if (risk) {
                        // Official app uses the embedded certificate device id.
                        // Do not replace it with a random identity on risk.
                        repository.embeddedDeviceId?.let { official ->
                            runCatching { repository.configStore.setEmbeddedDeviceId(official) }.getOrNull()
                        }
                    } else null
                    local.update {
                        it.copy(
                            isSubmitting = false,
                            challengeId = null,
                            challengeExpiresInSeconds = 0,
                            isDirectChallenge = false,
                            code = "",
                            directDeviceId = newDeviceId ?: it.directDeviceId,
                            errorMessage = if (risk) {
                                "当前账号暂时无法登录，请稍后重试或联系 NIO 客服。"
                            } else message
                        )
                    }
                }
                return@launch
            }
            runCatching { repository.loginWithCode(challengeId, state.code) }
                .onSuccess { result ->
                    local.update {
                        it.copy(
                            isSubmitting = false,
                            challengeId = null,
                            challengeExpiresInSeconds = 0,
                            code = "",
                            outcome = result
                        )
                    }
                    runCatching { repository.refreshVehicleAndOrders() }
                }
                .onFailure { err ->
                    local.update {
                        it.copy(
                            isSubmitting = false,
                            challengeId = null,
                            challengeExpiresInSeconds = 0,
                            code = "",
                            errorMessage = err.message ?: "短信验证码登录失败"
                        )
                    }
                }
        }
    }

    fun clearError() = local.update { it.copy(errorMessage = null) }
    fun clearOutcome() = local.update { it.copy(outcome = null) }

    fun reset() {
        cooldownJob?.cancel()
        local.value = LoginUiState()
    }

    private fun startCooldown(seconds: Int) {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            for (remaining in seconds downTo 1) {
                local.update { it.copy(cooldownSeconds = remaining) }
                delay(1_000)
            }
            local.update { it.copy(cooldownSeconds = 0) }
        }
    }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = LoginViewModel(repository) as T
    }
}
