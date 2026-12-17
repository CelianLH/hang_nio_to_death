package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlPolicy
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathBuilder
import com.shuto.happyvalley.niopowerswapassist.core.domain.RangeDisplayMode
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathSegment
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiException
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSamplePage
import com.shuto.happyvalley.niopowerswapassist.core.security.UserPreferences
import com.shuto.happyvalley.niopowerswapassist.core.model3d.NioCarModelRepository
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityBridge
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityVehicleParts
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityPlayerHolder
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VehicleUiState(
    val isConfigured: Boolean = false,
    val isControlConfigured: Boolean = false,
    val backendMode: BackendMode = BackendMode.REMOTE,
    val dashboard: VehicleDashboardUi? = null,
    val activeOrders: List<ActiveServiceOrder> = emptyList(),
    val vehicleImageBytes: ByteArray? = null,
    val vehicle3dBytes: ByteArray? = null,
    val vehicle3dLoading: Boolean = false,
    val vehicle3dError: String? = null,
    val unity3dPrepared: Boolean = false,
    val chargingCurrent: VehicleChargingSamplePage? = null,
    val recentPathSegments: List<VehiclePathSegment> = emptyList(),
    val sseStatus: BackendEventStreamStatus = BackendEventStreamStatus.IDLE,
    val lastSyncAtMs: Long? = null,
    val isRefreshing: Boolean = false,
    val isActionInFlight: Boolean = false,
    val rangeDisplayMode: RangeDisplayMode = RangeDisplayMode.STANDARD,
    val controlPinConfigured: Boolean = false,
    val needsLogin: Boolean = false,
    val swapReminderEnabled: Boolean = false,
    val actionFeedback: String? = null,
    val errorMessage: String? = null
)

data class ControlPinPrompt(
    val action: VehicleControlAction,
    val expandMirrors: Boolean = false,
    val temperatureCelsius: Double? = null,
    val recirculation: Int? = null,
    val validating: Boolean = false,
    val errorMessage: String? = null
)

class VehicleViewModel(
    private val repository: AppRepository
) : ViewModel() {

    private val localState = MutableStateFlow(LocalStatus())
    private val _pinPrompt = MutableStateFlow<ControlPinPrompt?>(null)
    val pinPrompt: StateFlow<ControlPinPrompt?> = _pinPrompt.asStateFlow()

    private data class LocalStatus(
        val isRefreshing: Boolean = false,
        val isActionInFlight: Boolean = false,
        val needsLogin: Boolean = false,
        val actionFeedback: String? = null,
        val errorMessage: String? = null,
        val unity3dPrepared: Boolean = false
    )

    private var unityPreparing = false
    private var unityContext: android.content.Context? = null

    init {
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                unityContext?.let { maybeSyncSky(it) }
            }
        }
    }

    private val car3dState = MutableStateFlow(Car3dStatus())

    private data class Car3dStatus(
        val bytes: ByteArray? = null,
        val loading: Boolean = false,
        val error: String? = null,
    )

    private val configState = repository.configStore.configFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    val uiState: StateFlow<VehicleUiState> = combine(
        configState,
        repository.dashboard,
        repository.activeOrders,
        repository.vehicleImageBytes,
        repository.chargingCurrent,
        repository.vehicleHistory.map { VehiclePathBuilder.buildSegments(it) }.flowOn(Dispatchers.Default),
        repository.sseStatus,
        repository.lastSyncAtMs,
        localState,
        repository.configStore.preferencesFlow,
        repository.directConfig,
        repository.configStore.backendModeFlow,
        car3dState
    ) { values ->
        val config = values[0] as? com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
        val dash = values[1] as? VehicleDashboardUi
        @Suppress("UNCHECKED_CAST")
        val orders = values[2] as List<ActiveServiceOrder>
        val image = values[3] as? ByteArray
        val charging = values[4] as? VehicleChargingSamplePage
        @Suppress("UNCHECKED_CAST")
        val segments = values[5] as List<VehiclePathSegment>
        val sse = values[6] as BackendEventStreamStatus
        val syncMs = values[7] as? Long
        val local = values[8] as LocalStatus
        val prefs = values[9] as UserPreferences
        val direct = values[10] as? NioDirectConfig
        val mode = values[11] as BackendMode
        val car3d = values[12] as Car3dStatus
        val directReady = direct?.isConfigured == true
        val directRequired = mode != BackendMode.REMOTE

        VehicleUiState(
            isConfigured = if (directRequired) directReady else config?.isConfigured == true,
            isControlConfigured = if (directRequired) directReady else config?.isControlConfigured == true,
            backendMode = mode,
            dashboard = dash,
            activeOrders = orders,
            vehicleImageBytes = image,
            vehicle3dBytes = car3d.bytes,
            vehicle3dLoading = car3d.loading,
            vehicle3dError = car3d.error,
            unity3dPrepared = local.unity3dPrepared,
            chargingCurrent = charging,
            recentPathSegments = segments,
            sseStatus = sse,
            lastSyncAtMs = syncMs,
            isRefreshing = local.isRefreshing,
            isActionInFlight = local.isActionInFlight,
            rangeDisplayMode = prefs.rangeDisplayMode,
            controlPinConfigured = direct?.controlPin?.isNotBlank() == true,
            needsLogin = local.needsLogin,
            swapReminderEnabled = prefs.swapReminderEnabled,
            actionFeedback = local.actionFeedback,
            errorMessage = local.errorMessage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VehicleUiState())

    // Default (unlocked) 3D state follows the official live vehicle status.
    // Parts and scenes are diffed so periodic refreshes do not cause repeated
    // scene reloads. Custom-locked models are never overwritten.
    private var lastUnityParts: Map<String, Int>? = null
    private var lastUnityScene: String? = null
    private var lastSkyFetchAtMs: Long = 0L

    fun setGarageOpen(open: Boolean) {
        // Leaving the garage (or opening it) invalidates cached state because
        // the full-screen editor may have changed parts/scene in the meantime.
        lastUnityParts = null
        lastUnityScene = null
        if (!open && !UnityBridge.isCustomLocked()) {
            val context = unityContext ?: return
            val actual = repository.directConfig.value ?: return
            val current = UnityBridge.currentConfig()
            if (current?.carOptionsJson != actual.carOptionsJson ||
                current?.garageCustomOptionsJson != actual.garageCustomOptionsJson ||
                current?.garageCustomLocked != actual.garageCustomLocked
            ) {
                // A preview that was not saved/locked must not leak back into
                // the default 3D card. Re-enter the real vehicle options.
                UnityBridge.setActiveConfig(actual)
                UnityBridge.sendOfficialEnterVehicle(context)
            }
        }
    }

    private fun maybeSyncSky(context: android.content.Context) {
        val now = System.currentTimeMillis()
        if (now - lastSkyFetchAtMs < 60_000L) return
        lastSkyFetchAtMs = now
        viewModelScope.launch {
            val config = repository.directConfig.value ?: return@launch
            val sun = repository.fetchSunSynthesis(config) ?: return@launch
            UnityBridge.sendUpdateTime(context, sun.sunriseMillis, sun.sunsetMillis, sun.serverTimeMillis)
            UnityBridge.sendUpdateEnvironment(context, sun.rain, sun.cloudy, sun.yin)
        }
    }

    fun syncUnityDefault(context: android.content.Context, dash: VehicleDashboardUi) {
        // Only style/options are lockable. Doors, windows, scenes, lighting
        // and sky time must keep following the real vehicle state.
        if (!UnityBridge.isUnityRuntimeAvailable || !UnityBridge.isUnitySceneReady()) return
        val parts = UnityVehicleParts.fromDashboard(dash)
        if (parts != lastUnityParts) {
            UnityBridge.sendParts(context, parts, force = true)
            lastUnityParts = parts
        }
        maybeSyncSky(context)
        val scene = when {
            dash.isRepairing -> "repairing"
            dash.isSwapping -> "swaping"
            dash.isCharging -> "charging"
            (dash.fotaStatusCode ?: 0) > 0 -> "updating"
            dash.isSvtActive -> "stolen"
            dash.isDriving -> "driving"
            else -> "normal"
        }
        if (scene != lastUnityScene) {
            lastUnityScene = scene
            when (scene) {
                "normal" -> UnityBridge.sendBackNormalScene(context)
                "charging" -> UnityBridge.sendChargingScene(context, state = dash.chargeStateCode ?: 0)
                else -> UnityBridge.sendSpecialScene(context, scene)
            }
        }
    }

    fun prepareUnity3dEmbedded(context: android.content.Context) {
        unityContext = context.applicationContext
        if (uiState.value.backendMode == BackendMode.REMOTE) return
        if (unityPreparing) return
        val config = repository.directConfig.value?.takeIf { it.isConfigured } ?: return
        if (uiState.value.unity3dPrepared) return
        unityPreparing = true
        viewModelScope.launch {
            val ok = UnityBridge.prepareForEmbedded(context, config)
            localState.update { it.copy(unity3dPrepared = ok) }
            if (ok) {
                // Start the official scene as soon as the Unity handshake is
                // ready. Wait for the official profile/options on first use so
                // the first 3D scene is not loaded with a default model.
                var waitedMs = 0
                while (!UnityBridge.isUnityReady() && waitedMs < 3000) {
                    delay(50L)
                    waitedMs += 50
                }
                var effectiveConfig = config
                var specWaitMs = 0
                while (!hasCarSpec(effectiveConfig) && specWaitMs < 10_000) {
                    delay(100L)
                    specWaitMs += 100
                    effectiveConfig = repository.directConfig.value ?: effectiveConfig
                }
                UnityBridge.setActiveConfig(effectiveConfig)
                lastUnityParts = null
                lastUnityScene = null
                if (UnityPlayerHolder.claimEnter()) {
                    val initialParts = repository.dashboard.value?.let(UnityVehicleParts::fromDashboard) ?: emptyMap()
                    UnityBridge.sendOfficialEnterVehicle(context, extraParts = initialParts)
                }
            }
            unityPreparing = false
        }
    }

    private fun hasCarSpec(config: NioDirectConfig): Boolean =
        config.modelSeries.isNotBlank() && config.carOptionsJson.isNotBlank()

    fun launchUnity3d(context: android.content.Context, dash: VehicleDashboardUi) {
        unityContext = context.applicationContext
        val config = repository.directConfig.value
        if (config?.isConfigured != true) return
        viewModelScope.launch {
            val ok = UnityBridge.prepareAndLaunch(context, config)
            if (ok) {
                kotlinx.coroutines.delay(3000)
                UnityBridge.sendParts(context, UnityVehicleParts.fromDashboard(dash), force = true)
            }
        }
    }

    fun loadVehicle3d() {
        if (car3dState.value.loading) return
        val config = repository.directConfig.value
        if (config?.isConfigured != true) {
            car3dState.value = car3dState.value.copy(error = "请先登录或配置 NIO 凭据")
            return
        }
        viewModelScope.launch {
            car3dState.value = car3dState.value.copy(loading = true, error = null)
            runCatching { NioCarModelRepository().buildGlb(config) }
                .onSuccess { bytes -> car3dState.value = Car3dStatus(bytes = bytes) }
                .onFailure { err -> car3dState.value = Car3dStatus(error = err.message ?: "3D 车模加载失败") }
        }
    }

    fun saveGarageCustomization(optionsJson: String, locked: Boolean) {
        val current = repository.directConfig.value ?: return
        val updated = current.copy(
            garageCustomOptionsJson = if (locked) optionsJson else "",
            garageCustomLocked = locked
        )
        // Update the active bridge config synchronously; the repository flow
        // emits later and must not temporarily revert a locked custom model.
        UnityBridge.setActiveConfig(updated)
        viewModelScope.launch {
            repository.saveGarageCustomization(optionsJson, locked)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            localState.update { it.copy(isRefreshing = true, errorMessage = null, needsLogin = false) }
            runCatching { repository.refreshVehicleAndOrders() }
                .onSuccess { localState.update { it.copy(isRefreshing = false, needsLogin = false) } }
                .onFailure { err ->
                    val needsLogin = (err as? BackendApiException)?.errorCode == "vehicle_not_configured"
                    localState.update {
                        it.copy(
                            isRefreshing = false,
                            needsLogin = needsLogin,
                            errorMessage = err.message ?: "刷新车辆状态失败"
                        )
                    }
                }
        }
    }

    fun executeAction(
        action: VehicleControlAction,
        expandMirrors: Boolean = false,
        temperatureCelsius: Double? = null,
        recirculation: Int? = null,
        skipPinPrompt: Boolean = false
    ) {
        if (localState.value.isActionInFlight) return
        VehicleControlPolicy.blockedReason(uiState.value.dashboard, action)?.let { reason ->
            localState.update { it.copy(errorMessage = reason, actionFeedback = null) }
            return
        }
        if (!skipPinPrompt && action.requiresPin && uiState.value.backendMode != BackendMode.REMOTE &&
            !uiState.value.controlPinConfigured
        ) {
            _pinPrompt.value = ControlPinPrompt(
                action = action,
                expandMirrors = expandMirrors,
                temperatureCelsius = temperatureCelsius,
                recirculation = recirculation
            )
            return
        }
        viewModelScope.launch {
            localState.update { it.copy(isActionInFlight = true, errorMessage = null, actionFeedback = null) }
            runCatching {
                repository.executeVehicleAction(
                    action = action,
                    expandMirrors = expandMirrors,
                    temperatureCelsius = temperatureCelsius,
                    recirculation = recirculation
                )
            }.onSuccess { outcome ->
                localState.update {
                    it.copy(
                        isActionInFlight = false,
                        actionFeedback = buildString {
                            append(action.title)
                            append("：")
                            append(if (outcome.verified) "已确认" else "已受理，车辆尚未回传确认")
                            if (!outcome.mirrors.isNullOrBlank()) {
                                append(" · 后视镜：")
                                append(outcome.mirrors)
                            }
                            if (outcome.status.isNotBlank() && outcome.status != "ok") {
                                append("（")
                                append(outcome.status)
                                append("）")
                            }
                        }
                    )
                }
                // Immediate state refresh is essential: a successful command
                // must flip guard/AC/lock/window buttons without waiting for
                // the next periodic poll.
                runCatching { repository.refreshVehicleAndOrders() }
                kotlinx.coroutines.delay(900)
                runCatching { repository.refreshVehicleAndOrders() }
            }.onFailure { err ->
                localState.update {
                    it.copy(
                        isActionInFlight = false,
                        errorMessage = err.message ?: "车控指令执行失败"
                    )
                }
            }
        }
    }

    fun submitControlPin(rawPin: String) {
        val prompt = _pinPrompt.value ?: return
        if (prompt.validating) return
        val pin = rawPin.trim().filter { it.isDigit() }
        if (pin.length !in 4..8) {
            _pinPrompt.value = prompt.copy(errorMessage = "车控 PIN 应为 4–8 位数字")
            return
        }
        _pinPrompt.value = prompt.copy(validating = true, errorMessage = null)
        viewModelScope.launch {
            val validation = runCatching { repository.verifyControlPin(pin) }
            validation.onSuccess { valid ->
                if (!valid) {
                    _pinPrompt.value = prompt.copy(
                        validating = false,
                        errorMessage = "车控 PIN 不正确，请重新输入"
                    )
                    return@onSuccess
                }
                runCatching { repository.configStore.setDirectControlPin(pin) }
                    .onSuccess {
                        _pinPrompt.value = null
                        executeAction(
                            action = prompt.action,
                            expandMirrors = prompt.expandMirrors,
                            temperatureCelsius = prompt.temperatureCelsius,
                            recirculation = prompt.recirculation,
                            skipPinPrompt = true
                        )
                    }
                    .onFailure { err ->
                        _pinPrompt.value = prompt.copy(
                            validating = false,
                            errorMessage = err.message ?: "车控 PIN 保存失败"
                        )
                    }
            }.onFailure { err ->
                _pinPrompt.value = prompt.copy(
                    validating = false,
                    errorMessage = err.message ?: "车控 PIN 校验失败"
                )
            }
        }
    }

    fun dismissControlPinPrompt() {
        if (_pinPrompt.value?.validating != true) _pinPrompt.value = null
    }

    fun consumeLoginPrompt() {
        localState.update { it.copy(needsLogin = false) }
    }

    fun setSwapReminderEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.configStore.setSwapReminderEnabled(enabled) }
    }

    fun setRangeDisplayMode(mode: RangeDisplayMode) {
        viewModelScope.launch { repository.configStore.setRangeDisplayMode(mode) }
    }


    fun clearFeedback() {
        localState.update { it.copy(actionFeedback = null, errorMessage = null) }
    }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = VehicleViewModel(repository) as T
    }
}
