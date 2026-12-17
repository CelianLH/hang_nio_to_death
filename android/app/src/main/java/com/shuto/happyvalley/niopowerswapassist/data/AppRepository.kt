package com.shuto.happyvalley.niopowerswapassist.data

import android.content.Context
import com.shuto.happyvalley.niopowerswapassist.core.database.CachedPayloadDao
import com.shuto.happyvalley.niopowerswapassist.core.database.CachedPayloadEntity
import com.shuto.happyvalley.niopowerswapassist.core.database.ManualStationDao
import com.shuto.happyvalley.niopowerswapassist.core.database.VehicleSnapshotDao
import com.shuto.happyvalley.niopowerswapassist.core.database.ManualStationEntity
import com.shuto.happyvalley.niopowerswapassist.core.database.SavedPoiDao
import com.shuto.happyvalley.niopowerswapassist.core.database.SavedPoiEntity
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import com.shuto.happyvalley.niopowerswapassist.core.network.CurlCommandParser
import com.shuto.happyvalley.niopowerswapassist.core.network.ManualStationClient
import com.shuto.happyvalley.niopowerswapassist.core.network.ManualStationException
import com.shuto.happyvalley.niopowerswapassist.core.network.NioSwapRequestSigner
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardMapper
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.network.ActionOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.network.AvailableCouponsPage
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiClient
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiException
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventReconnectPolicy
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamClient
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamException
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendJson
import com.shuto.happyvalley.niopowerswapassist.core.network.CheckInOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.CreateSwapOrderOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.EnergyStats
import com.shuto.happyvalley.niopowerswapassist.core.network.NearbyStationResult
import com.shuto.happyvalley.niopowerswapassist.core.network.NioCarImageClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectJourneyClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectProfileClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioAssets
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectAssetsClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectRewardsClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectException
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectRouteClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectStationClient
import com.shuto.happyvalley.niopowerswapassist.core.network.NioDirectStationException
import com.shuto.happyvalley.niopowerswapassist.core.network.NioLoginResult
import com.shuto.happyvalley.niopowerswapassist.core.network.NioSmsChallenge
import com.shuto.happyvalley.niopowerswapassist.core.network.PlanRouteInput
import com.shuto.happyvalley.niopowerswapassist.core.network.PlanRouteOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.PollOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteInput
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteSwitchOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.ServiceStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.StationLiveResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.StraightLineEnergyEstimate
import com.shuto.happyvalley.niopowerswapassist.core.network.StraightLineEnergyRequest
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapEvent
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapStation
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapStationSearchResult
import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamVehicleStatusResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.UpstreamWidgetInfoResponse
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSamplePage
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSession
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleProfile
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleSnapshot
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripPage
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripTrack
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfigStore
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode
import com.shuto.happyvalley.niopowerswapassist.core.security.NioClientCertificate
import com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import kotlin.random.Random

data class LocalEvent(
    val revision: Long,
    val type: String,
    val occurredAtMs: Long
)

fun interface LiveTelemetryObserver {
    suspend fun onTelemetryUpdated(
        dashboard: VehicleDashboardUi?,
        activeOrders: List<ActiveServiceOrder>,
        station: StationSnapshotUi?
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppRepository(
    private val context: Context,
    val configStore: BackendConfigStore,
    val apiClient: BackendApiClient,
    private val streamClient: BackendEventStreamClient,
    private val cacheDao: CachedPayloadDao,
    private val savedPoiDao: SavedPoiDao,
    private val manualStationDao: ManualStationDao,
    private val vehicleSnapshotDao: VehicleSnapshotDao
) {
    private val localHistory = LocalHistoryStore(vehicleSnapshotDao)
    private val manualStationClient = ManualStationClient()
    private val manualStationCipher = com.shuto.happyvalley.niopowerswapassist.core.security.AndroidKeystoreCipher()
    private val directClient = NioDirectClient(context)
    private val embeddedIdentity = NioClientCertificate.read(context)
    val embeddedDeviceId: String? get() = embeddedIdentity.deviceId
    val embeddedAppId: String? get() = embeddedIdentity.appId
    private val directStationClient = NioDirectStationClient()
    private val directRewardsClient = NioDirectRewardsClient()
    private val directAssetsClient = NioDirectAssetsClient()
    private val directRouteClient = NioDirectRouteClient()
    private val directJourneyClient = NioDirectJourneyClient()
    private val directProfileClient = NioDirectProfileClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()
    private val writeGate = Mutex()
    @Volatile private var hasNetworkSnapshot = false

    private val _dashboard = MutableStateFlow<VehicleDashboardUi?>(null)
    val dashboard: StateFlow<VehicleDashboardUi?> = _dashboard.asStateFlow()

    private val _activeOrders = MutableStateFlow<List<ActiveServiceOrder>>(emptyList())
    val activeOrders: StateFlow<List<ActiveServiceOrder>> = _activeOrders.asStateFlow()

    private val _vehicleImageBytes = MutableStateFlow<ByteArray?>(null)
    val vehicleImageBytes: StateFlow<ByteArray?> = _vehicleImageBytes.asStateFlow()

    private val _activeStation = MutableStateFlow<StationSnapshotUi?>(null)
    val activeStation: StateFlow<StationSnapshotUi?> = _activeStation.asStateFlow()

    private val _savedStations = MutableStateFlow<List<SwapStation>>(emptyList())
    val savedStations: StateFlow<List<SwapStation>> = _savedStations.asStateFlow()

    private val _manualStations = MutableStateFlow<List<ManualStationEntity>>(emptyList())
    val manualStations: StateFlow<List<ManualStationEntity>> = _manualStations.asStateFlow()

    private val _selectedManualStation = MutableStateFlow<ManualStationEntity?>(null)
    val selectedManualStation: StateFlow<ManualStationEntity?> = _selectedManualStation.asStateFlow()

    private val _directConfig = MutableStateFlow<NioDirectConfig?>(null)
    val directConfig: StateFlow<NioDirectConfig?> = _directConfig.asStateFlow()

    init {
        scope.launch {
            configStore.directConfigFlow.collect { _directConfig.value = it }
        }
        scope.launch {
            manualStationDao.observeAll().collect { list ->
                _manualStations.value = list
                _selectedManualStation.value = list.firstOrNull { it.selected }
            }
        }
    }

    private val _energyStats = MutableStateFlow<EnergyStats?>(null)
    val energyStats: StateFlow<EnergyStats?> = _energyStats.asStateFlow()

    private val _chargingCurrent = MutableStateFlow<VehicleChargingSamplePage?>(null)
    val chargingCurrent: StateFlow<VehicleChargingSamplePage?> = _chargingCurrent.asStateFlow()

    private val _vehicleHistory = MutableStateFlow<List<VehicleSnapshot>>(emptyList())
    val vehicleHistory: StateFlow<List<VehicleSnapshot>> = _vehicleHistory.asStateFlow()

    private val _serviceStatus = MutableStateFlow<ServiceStatus?>(null)
    val serviceStatus: StateFlow<ServiceStatus?> = _serviceStatus.asStateFlow()

    private val _sseStatus = MutableStateFlow(BackendEventStreamStatus.IDLE)
    val sseStatus: StateFlow<BackendEventStreamStatus> = _sseStatus.asStateFlow()

    private val _sseLastEventId = MutableStateFlow<String?>(null)
    val sseLastEventId: StateFlow<String?> = _sseLastEventId.asStateFlow()

    private val _sseLastEventName = MutableStateFlow<String?>(null)
    val sseLastEventName: StateFlow<String?> = _sseLastEventName.asStateFlow()

    private val _sseLastError = MutableStateFlow<String?>(null)
    val sseLastError: StateFlow<String?> = _sseLastError.asStateFlow()

    private val _realtimeRetry = MutableStateFlow(0)

    private val _lastSyncAtMs = MutableStateFlow<Long?>(null)
    val lastSyncAtMs: StateFlow<Long?> = _lastSyncAtMs.asStateFlow()

    private val _localEventRevision = MutableStateFlow(0L)
    val localEventRevision: StateFlow<Long> = _localEventRevision.asStateFlow()

    private val _localEvents = kotlinx.coroutines.flow.MutableSharedFlow<LocalEvent>(
        extraBufferCapacity = 32,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val localEvents: Flow<LocalEvent> = _localEvents

    private val _needsLogin = MutableStateFlow(false)
    val needsLogin: StateFlow<Boolean> = _needsLogin.asStateFlow()

    private var telemetryObserver: LiveTelemetryObserver? = null

    fun setLiveTelemetryObserver(observer: LiveTelemetryObserver) {
        telemetryObserver = observer
    }

    private fun publishLocalEvent(type: String) {
        val revision = _localEventRevision.updateAndGet { it + 1 }
        _localEvents.tryEmit(LocalEvent(revision, type, System.currentTimeMillis()))
    }

    val savedPoisFlow: Flow<List<SavedPoiEntity>> = savedPoiDao.observeAll()

    suspend fun loadCachedState() = withContext(Dispatchers.IO) {
        // Never let a slow disk read overwrite a newer network snapshot (B10).
        if (hasNetworkSnapshot) return@withContext
        val mode = configStore.currentBackendMode()
        val direct = configStore.currentDirectConfig()
        if (mode != BackendMode.REMOTE && direct.isConfigured) {
            if (_dashboard.value == null) {
                decodeCache<VehicleDashboardUi>(KEY_DIRECT_DASHBOARD)
                    ?.takeIf { it.vehicleId == direct.vehicleId }
                    ?.let { _dashboard.value = it }
            }
            if (_vehicleImageBytes.value == null) {
                loadCachedOfficial2dImage(direct, _dashboard.value)?.let { _vehicleImageBytes.value = it }
            }
            if (_activeOrders.value.isEmpty()) {
                decodeCache<List<ActiveServiceOrder>>(KEY_ACTIVE_ORDERS)?.let { _activeOrders.value = it }
            }
            return@withContext
        }
        val statusRes = decodeCache<UpstreamVehicleStatusResponse>(KEY_VEHICLE_STATUS)
        val widgetRes = decodeCache<UpstreamWidgetInfoResponse>(KEY_WIDGET_INFO)
        val profile = decodeCache<VehicleProfile>(KEY_VEHICLE_PROFILE)
        val cachedDashboard = VehicleDashboardMapper.map(statusRes, widgetRes, profile)
        if (_dashboard.value == null) _dashboard.value = cachedDashboard
        loadDiskCachedImage(profile?.imageSha256)

        if (_activeOrders.value.isEmpty()) {
            decodeCache<List<ActiveServiceOrder>>(KEY_ACTIVE_ORDERS)?.let { _activeOrders.value = it }
        }
        if (_activeStation.value == null) {
            decodeCache<StationLiveResponse>(KEY_ACTIVE_STATION)?.let {
                _activeStation.value = BatteryReadinessMapper.toSnapshotUi(it)
            }
        }
        decodeCache<List<SwapStation>>(KEY_SAVED_STATIONS)?.let { _savedStations.value = it }
        decodeCache<EnergyStats>(KEY_ENERGY_STATS)?.let { _energyStats.value = it }
        if (_vehicleHistory.value.isEmpty()) {
            decodeCache<List<VehicleSnapshot>>(KEY_VEHICLE_HISTORY)?.let { _vehicleHistory.value = it }
        }
    }

    fun clearLocalVehicleSession() {
        hasNetworkSnapshot = false
        _dashboard.value = null
        _activeOrders.value = emptyList()
        _vehicleImageBytes.value = null
        _activeStation.value = null
        _vehicleHistory.value = emptyList()
        _energyStats.value = null
        _chargingCurrent.value = null
        _lastSyncAtMs.value = null
    }

    fun startRealtimeCoordinator(isForegroundFlow: StateFlow<Boolean>) {
        scope.launch {
            while (true) {
                val direct = configStore.currentDirectConfig()
                if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE && isForegroundFlow.value) {
                    runCatching { refreshVehicleAndOrders() }
                }
                // Official NIO StatusLooperImpl uses a 30 second status loop.
                kotlinx.coroutines.delay(OFFICIAL_STATUS_POLL_MS)
            }
        }
        scope.launch {
            loadCachedState()
            var lastConfig: BackendConfig? = null
            combine(
                configStore.configFlow,
                isForegroundFlow,
                _realtimeRetry,
                configStore.backendModeFlow
            ) { config, fg, retry, mode ->
                listOf(config, fg, retry, mode)
            }.distinctUntilChanged().collectLatest { values ->
                @Suppress("UNCHECKED_CAST")
                val config = values[0] as BackendConfig
                val isForeground = values[1] as Boolean
                val mode = values[3] as BackendMode
                if (mode != BackendMode.REMOTE) {
                    _sseStatus.value = BackendEventStreamStatus.IDLE
                    _sseLastError.value = null
                    return@collectLatest
                }
                if (config != lastConfig) {
                    val isSwitch = lastConfig != null
                    lastConfig = config
                    _sseLastEventId.value = null
                    hasNetworkSnapshot = false
                    if (isSwitch) {
                        // Do not leak a previous account's telemetry into the new backend.
                        _dashboard.value = null
                        _activeOrders.value = emptyList()
                        _activeStation.value = null
                        _vehicleHistory.value = emptyList()
                        _energyStats.value = null
                        _chargingCurrent.value = null
                        _savedStations.value = emptyList()
                        _lastSyncAtMs.value = null
                    }
                }
                if (!config.isConfigured) {
                    _sseStatus.value = BackendEventStreamStatus.IDLE
                    _sseLastError.value = null
                    return@collectLatest
                }
                if (!isForeground) {
                    _sseStatus.value = BackendEventStreamStatus.PAUSED_BACKGROUND
                    return@collectLatest
                }
                // Warm refresh immediately on foreground / config activation
                runCatching { refreshVehicleAndOrders() }
                runSseLoop(config)
            }
        }
    }

    private suspend fun runSseLoop(config: BackendConfig) {
        var attempt = 0
        var lastRetryMs: Int? = null
        while (true) {
            if (attempt == 0) {
                _sseStatus.value = BackendEventStreamStatus.CONNECTING
                _sseLastError.value = null
            } else {
                _sseStatus.value = BackendEventStreamStatus.RECONNECTING
            }
            try {
                streamClient.streamEvents(config, _sseLastEventId.value).collect { event ->
                    attempt = 0
                    _sseStatus.value = BackendEventStreamStatus.CONNECTED
                    _sseLastError.value = null
                    lastRetryMs = event.retryMilliseconds ?: lastRetryMs
                    if (!event.id.isNullOrBlank()) _sseLastEventId.value = event.id
                    _sseLastEventName.value = event.name
                    when (event.name) {
                        "ready", "resync" -> {
                            runCatching { refreshVehicleAndOrders() }
                            runCatching { refreshCurrentStation() }
                        }
                        "vehicle_changed" -> {
                            runCatching { refreshVehicleAndOrders() }
                            if (_dashboard.value?.isCharging == true) {
                                runCatching { refreshCurrentCharging() }
                            }
                        }
                        "active_orders_changed" -> {
                            runCatching { refreshActiveOrdersOnly() }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendEventStreamException.Unauthorized) {
                _sseStatus.value = BackendEventStreamStatus.AUTHENTICATION_FAILED
                _sseLastError.value = e.message
                return
            } catch (e: Throwable) {
                _sseStatus.value = BackendEventStreamStatus.RECONNECTING
                _sseLastError.value = e.message ?: "实时流断开"
                val delayMs = BackendEventReconnectPolicy.delayMillis(
                    attempt = attempt,
                    serverRetryMilliseconds = lastRetryMs,
                    jitter = Random.nextDouble(0.8, 1.2)
                )
                attempt++
                delay(delayMs)
            }
        }
    }

    suspend fun testConnection(): Pair<String, ServiceStatus> = coroutineScope {
        val health = apiClient.getHealth()
        val status = apiClient.getServiceStatus()
        _serviceStatus.value = status
        health.status to status
    }

    suspend fun testDirectNio(config: NioDirectConfig): String = directClient.test(config)

    suspend fun refreshDirectNow(): VehicleDashboardUi? {
        val direct = configStore.currentDirectConfig()
        if (!direct.enabled || !direct.isConfigured) throw IllegalStateException("请先启用并保存直连凭据")
        return refreshVehicleAndOrders()
    }

    suspend fun triggerPoll(): PollOutcome {
        val outcome = apiClient.triggerPoll()
        runCatching { refreshVehicleAndOrders() }
        return outcome
    }

    suspend fun sendSmsChallenge(mobile: String): NioSmsChallenge =
        apiClient.sendSmsChallenge(mobile)

    suspend fun loginWithCode(challengeId: String, verificationCode: String): NioLoginResult {
        val result = apiClient.loginWithCode(challengeId, verificationCode)
        runCatching { refreshVehicleAndOrders() }
        return result
    }

    suspend fun fetchSunSynthesis(config: NioDirectConfig): com.shuto.happyvalley.niopowerswapassist.core.network.NioSunSynthesis? =
        runCatching { directClient.fetchSunSynthesis(config) }.getOrNull()

    suspend fun saveGarageCustomization(optionsJson: String, locked: Boolean) {
        val current = configStore.currentDirectConfig()
        val updated = current.copy(
            garageCustomOptionsJson = if (locked) optionsJson else "",
            garageCustomLocked = locked
        )
        runCatching { configStore.saveDirectConfig(updated) }
    }

    suspend fun refreshVehicleAndOrders(): VehicleDashboardUi? {
        if (!refreshMutex.tryLock()) return _dashboard.value
        return try {
            val result = refreshVehicleAndOrdersUnlocked()
            _needsLogin.value = false
            result
        } catch (err: BackendApiException) {
            _needsLogin.value = err.errorCode == "vehicle_not_configured"
            throw err
        } finally {
            refreshMutex.unlock()
        }
    }

    private suspend fun refreshVehicleAndOrdersUnlocked(): VehicleDashboardUi? = coroutineScope {
        val mode = configStore.currentBackendMode()
        val direct = configStore.currentDirectConfig()
        if (mode != BackendMode.REMOTE) {
            return@coroutineScope withContext(Dispatchers.IO) {
            if (!direct.isConfigured) {
                throw BackendApiException(0, "direct_login_required", "请先使用 NIO 短信登录或填写手动凭据")
            }
            var effective = direct
            // Always refresh the official car profile: the widget/old cached URL can
            // point at a different 2D render after model/colour changes.
            runCatching { directProfileClient.fetch(direct) }.getOrNull()?.let { profile ->
                effective = direct.copy(
                    displayName = profile.displayName,
                    modelType = profile.modelType,
                    imageUrl = profile.imageUrl,
                    modelTypeYear = profile.modelTypeYear ?: direct.modelTypeYear,
                    modelSeries = profile.modelSeries ?: direct.modelSeries,
                    carOptionsJson = profile.optionListJson ?: direct.carOptionsJson,
                )
                runCatching { configStore.saveDirectConfig(effective) }
            }
            var ui = directClient.fetchStatus(effective)
            val activeOrder = runCatching { directClient.fetchActiveOrder(effective) }.getOrNull()
            if (activeOrder != null) {
                _activeOrders.value = listOf(activeOrder)
            } else if (_activeOrders.value.any { it.orderType == "swap" }) {
                _activeOrders.value = emptyList()
            }
            val official2d = loadOfficial2dImage(effective, ui)
            if (official2d != null) {
                _vehicleImageBytes.value = official2d
                ui = ui.copy(imageAvailable = true)
            }
            _dashboard.value = ui
            saveCache(KEY_DIRECT_DASHBOARD, ui)
            saveCache(KEY_ACTIVE_ORDERS, _activeOrders.value)
            _lastSyncAtMs.value = System.currentTimeMillis()
            _needsLogin.value = false
            hasNetworkSnapshot = true
            localHistory.record(ui, _activeStation.value?.stationName)
            publishLocalEvent("vehicle")
            telemetryObserver?.onTelemetryUpdated(ui, _activeOrders.value, _activeStation.value)
            return@withContext ui
            }
        }
        val statusDeferred = async { apiClient.getVehicleStatus() }
        val widgetDeferred = async { runCatching { apiClient.getWidgetInfoOrNull() }.getOrNull() }
        val profileDeferred = async { runCatching { apiClient.getVehicleProfile() }.getOrNull() }
        val ordersDeferred = async { runCatching { apiClient.getActiveOrders().items }.getOrNull() }
        val historyDeferred = async { runCatching { apiClient.getVehicleHistory(limit = 2000).items }.getOrNull() }

        val statusRes = statusDeferred.await()
        val widgetRes = widgetDeferred.await()
        val profile = profileDeferred.await() ?: decodeCache<VehicleProfile>(KEY_VEHICLE_PROFILE)
        val orders = ordersDeferred.await() ?: _activeOrders.value
        val history = historyDeferred.await()

        val ui = VehicleDashboardMapper.map(statusRes, widgetRes, profile)
        if (ui != null) hasNetworkSnapshot = true
        localHistory.record(ui, _activeStation.value?.stationName)
        publishLocalEvent("vehicle")
        _dashboard.value = ui
        _activeOrders.value = orders
        _lastSyncAtMs.value = System.currentTimeMillis()
        if (history != null) {
            _vehicleHistory.value = history
            saveCache(KEY_VEHICLE_HISTORY, history)
        }

        saveCache(KEY_VEHICLE_STATUS, statusRes)
        if (widgetRes != null) saveCache(KEY_WIDGET_INFO, widgetRes)
        if (profile != null) saveCache(KEY_VEHICLE_PROFILE, profile)
        saveCache(KEY_ACTIVE_ORDERS, orders)

        if (profile?.imageAvailable == true) {
            ensureVehicleImageCached(profile.imageSha256)
        }
        if (ui?.isCharging == true) {
            runCatching { refreshCurrentCharging() }
        }
        telemetryObserver?.onTelemetryUpdated(ui, orders, _activeStation.value)
        ui
    }

    fun retryRealtime() {
        _sseLastEventId.value = null
        _sseLastError.value = null
        _sseStatus.value = BackendEventStreamStatus.IDLE
        _realtimeRetry.value += 1
    }

    private suspend fun refreshActiveOrdersOnly() {
        val orders = apiClient.getActiveOrders().items
        _activeOrders.value = orders
        saveCache(KEY_ACTIVE_ORDERS, orders)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, orders, _activeStation.value)
    }

    suspend fun saveManualStation(name: String, curl: String): ManualStationEntity {
        val parsed = CurlCommandParser.parse(curl)
        val stationId = NioSwapRequestSigner.stationIdFrom(parsed.url)
        val existing = stationId?.let { id -> manualStationDao.getAll().firstOrNull { it.stationId == id } }
        val now = System.currentTimeMillis()
        val entity = ManualStationEntity(
            id = existing?.id ?: (stationId ?: "manual-${now}"),
            name = name.trim().ifBlank { stationId ?: "未命名站点" },
            url = parsed.url.toString(),
            headersJson = runCatching {
                manualStationCipher.encrypt(BackendJson.encodeToString(parsed.headers))
            }.getOrElse { BackendJson.encodeToString(parsed.headers) },
            stationId = stationId,
            selected = true,
            sortIndex = existing?.sortIndex ?: ((manualStationDao.getAll().maxOfOrNull { it.sortIndex } ?: -1) + 1),
            createdAtMs = existing?.createdAtMs ?: now,
            updatedAtMs = now
        )
        manualStationDao.clearSelection()
        manualStationDao.upsert(entity)
        manualStationDao.select(entity.id, now)
        fetchManualStation(entity.id)
        return entity
    }

    suspend fun fetchManualStation(id: String): StationSnapshotUi {
        val entity = manualStationDao.getById(id)
            ?: throw ManualStationException("已保存的换电站不存在")
        val url = entity.url.toHttpUrlOrNull()
            ?: throw ManualStationException("已保存的换电站 URL 无效")
        val headers = runCatching {
            val plain = manualStationCipher.decrypt(entity.headersJson) ?: entity.headersJson
            BackendJson.decodeFromString<Map<String, String>>(plain)
        }.getOrDefault(emptyMap())
        val snapshot = manualStationClient.fetch(url, headers, entity.name)
        _activeStation.value = snapshot
        _lastSyncAtMs.value = System.currentTimeMillis()
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, snapshot)
        return snapshot
    }

    suspend fun selectManualStation(id: String): StationSnapshotUi {
        val now = System.currentTimeMillis()
        manualStationDao.clearSelection()
        manualStationDao.select(id, now)
        configStore.setSelectedStationId("")
        return fetchManualStation(id)
    }

    suspend fun deleteManualStation(id: String) {
        val wasSelected = manualStationDao.getById(id)?.selected == true
        manualStationDao.delete(id)
        if (wasSelected) {
            val next = manualStationDao.getAll().firstOrNull()
            if (next != null) selectManualStation(next.id) else _selectedManualStation.value = null
        }
    }

    suspend fun renameManualStation(id: String, name: String) {
        val entity = manualStationDao.getById(id) ?: return
        manualStationDao.upsert(entity.copy(name = name.trim().ifBlank { entity.name }, updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun clearManualStationSelection() {
        manualStationDao.clearSelection()
        _selectedManualStation.value = null
    }

    private fun stationDisplayName(stationId: String): String {
        if (stationId.isBlank()) return stationId
        _savedStations.value.firstOrNull { it.stationId == stationId }
            ?.stationName?.takeIf { it.isNotBlank() }?.let { return it }
        _activeStation.value?.takeIf { it.stationId == stationId }
            ?.stationName?.takeIf { it.isNotBlank() && it != stationId }?.let { return it }
        return stationId
    }

    suspend fun currentVehicleLocation(): com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon? {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return _dashboard.value?.location
                ?: runCatching { directClient.fetchLocation(direct) }.getOrNull()
                ?: _activeStation.value?.let { station ->
                    val lat = station.latitude
                    val lon = station.longitude
                    if (lat != null && lon != null) com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon(lat, lon) else null
                }
        }
        return _dashboard.value?.location
    }

    suspend fun refreshCurrentStation(): StationSnapshotUi {
        _selectedManualStation.value?.let { manual ->
            return runCatching { fetchManualStation(manual.id) }
                .getOrElse { throw it }
        }
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val location = _dashboard.value?.location
                ?: directClient.fetchLocation(direct)
                ?: throw NioDirectStationException("需要先读取车辆位置才能查找换电站")
            val selectedId = configStore.currentPreferences().selectedStationId
            if (selectedId.isNotBlank()) {
                val snapshot = directStationClient.live(direct, selectedId, stationDisplayName(selectedId))
                _activeStation.value = snapshot
                _lastSyncAtMs.value = System.currentTimeMillis()
                telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, snapshot)
                return snapshot
            }
            val nearby = directStationClient.nearby(direct, location.latitude, location.longitude)
            val nearest = nearby.stations.firstOrNull()
                ?: throw NioDirectStationException("车辆附近没有可用的换电站")
            configStore.setSelectedStationId(nearest.stationId)
            val snapshot = directStationClient.live(direct, nearest.stationId, nearest.name ?: nearest.stationId)
            _activeStation.value = snapshot
            _lastSyncAtMs.value = System.currentTimeMillis()
            telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, snapshot)
            return snapshot
        }
        val selectedId = configStore.currentPreferences().selectedStationId
        val response = if (selectedId.isBlank()) {
            apiClient.getNearestStationLive()
        } else {
            apiClient.getStationLive(selectedId)
        }
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        _activeStation.value = ui
        _lastSyncAtMs.value = System.currentTimeMillis()
        publishLocalEvent("station")
        saveCache(KEY_ACTIVE_STATION, response)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, ui)
        return ui
    }

    suspend fun selectNearestStation(): StationSnapshotUi {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val location = _dashboard.value?.location
                ?: directClient.fetchLocation(direct)
                ?: throw NioDirectStationException("需要先读取车辆位置才能查找最近换电站")
            val nearby = directStationClient.nearby(direct, location.latitude, location.longitude)
            val nearest = nearby.stations.firstOrNull()
                ?: throw NioDirectStationException("车辆附近没有可用的换电站")
            configStore.setSelectedStationId(nearest.stationId)
            val snapshot = directStationClient.live(direct, nearest.stationId, nearest.name ?: nearest.stationId)
            _activeStation.value = snapshot
            _lastSyncAtMs.value = System.currentTimeMillis()
            telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, snapshot)
            return snapshot
        }
        manualStationDao.clearSelection()
        _selectedManualStation.value = null
        configStore.setSelectedStationId("")
        val response = apiClient.getNearestStationLive()
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        _activeStation.value = ui
        saveCache(KEY_ACTIVE_STATION, response)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, ui)
        return ui
    }

    suspend fun selectStationById(stationId: String): StationSnapshotUi {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            manualStationDao.clearSelection()
            _selectedManualStation.value = null
            configStore.setSelectedStationId(stationId)
            val snapshot = directStationClient.live(direct, stationId, stationDisplayName(stationId))
            _activeStation.value = snapshot
            _lastSyncAtMs.value = System.currentTimeMillis()
            telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, snapshot)
            return snapshot
        }
        manualStationDao.clearSelection()
        _selectedManualStation.value = null
        configStore.setSelectedStationId(stationId)
        val response = apiClient.getStationLive(stationId)
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        _activeStation.value = ui
        saveCache(KEY_ACTIVE_STATION, response)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, ui)
        return ui
    }

    suspend fun loadSavedStations(query: String? = null): List<SwapStation> {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val cached = _savedStations.value
            return if (query.isNullOrBlank()) cached else cached.filter {
                it.stationName.contains(query, ignoreCase = true) || it.stationId.contains(query, ignoreCase = true)
            }
        }
        val list = apiClient.getStations(limit = 100, offset = 0, query = query).items
        if (query.isNullOrBlank()) {
            _savedStations.value = list
            saveCache(KEY_SAVED_STATIONS, list)
        }
        return list
    }

    suspend fun searchStations(name: String): SwapStationSearchResult {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return directStationClient.search(direct, name)
        }
        return apiClient.searchStations(name)
    }

    suspend fun loadNearbyStations(latitude: Double, longitude: Double): NearbyStationResult {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val result = directStationClient.nearby(direct, latitude, longitude)
            _savedStations.value = result.stations.map { nearby ->
                SwapStation(
                    stationId = nearby.stationId,
                    stationName = nearby.name ?: nearby.stationId,
                    latitude = nearby.latitude,
                    longitude = nearby.longitude
                )
            }
            saveCache(KEY_SAVED_STATIONS, _savedStations.value)
            return result
        }
        return apiClient.getNearbyStations(latitude, longitude)
    }

    suspend fun estimateStraightLineEnergy(
        stationId: String,
        vehicleLat: Double,
        vehicleLon: Double,
        stationLat: Double? = null,
        stationLon: Double? = null
    ): StraightLineEnergyEstimate {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val active = _activeStation.value
            val lat = stationLat ?: active?.latitude
            val lon = stationLon ?: active?.longitude
            if (lat != null && lon != null) {
                val km = haversineKm(vehicleLat, vehicleLon, lat, lon)
                return StraightLineEnergyEstimate(
                    stationId = stationId,
                    straightLineDistanceKm = km,
                    roadDistanceKm = km,
                    roadTravelTimeMinutes = km / 35.0 * 60.0,
                    estimatedEnergyKwh = km * 0.18,
                    distanceKind = "local_straight_line_estimate"
                )
            }
            throw NioDirectStationException("站点缺少坐标，无法估算直线电耗；请先刷新站点详情")
        }
        return apiClient.getStraightLineEnergy(
            stationId = stationId,
            input = StraightLineEnergyRequest(
                latitude = vehicleLat,
                longitude = vehicleLon,
                stationLatitude = stationLat,
                stationLongitude = stationLon
            )
        )
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 6371.0088 * 2 * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    suspend fun refreshEnergyStats(fromIso: String, toIso: String): EnergyStats {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val stats = localHistory.energyStats(fromIso, toIso)
            _energyStats.value = stats
            return stats
        }
        val stats = apiClient.getEnergyStats(fromIso, toIso)
        _energyStats.value = stats
        saveCache(KEY_ENERGY_STATS, stats)
        return stats
    }

    suspend fun refreshCurrentCharging(): VehicleChargingSamplePage {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val page = localHistory.currentCharging()
            _chargingCurrent.value = page
            return page
        }
        val page = apiClient.getCurrentCharging()
        _chargingCurrent.value = page
        return page
    }

    suspend fun getChargingSessions(limit: Int = 50): List<VehicleChargingSession> {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) return localHistory.chargingSessions(limit)
        return apiClient.getChargingSessions(limit).items
    }

    suspend fun getChargingSessionSamples(sessionId: String): VehicleChargingSamplePage {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) return localHistory.sessionSamples(sessionId)
        return apiClient.getChargingSessionSamples(sessionId)
    }

    suspend fun getTrips(count: Int = 20, queryTime: Long? = null): VehicleTripPage {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return runCatching { directJourneyClient.trips(direct, count, queryTime) }
                .getOrElse { localHistory.trips(count) }
        }
        return apiClient.getTrips(count, queryTime)
    }

    suspend fun getTripTrack(journeyId: String): VehicleTripTrack {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return runCatching { directJourneyClient.track(direct, journeyId) }
                .getOrElse { localHistory.tripTrack(journeyId) }
        }
        return apiClient.getTripTrack(journeyId)
    }

    suspend fun getSwaps(limit: Int = 100, offset: Int = 0): List<SwapEvent> {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) return localHistory.swaps(limit, offset)
        return apiClient.getSwaps(limit, offset).items
    }

    suspend fun getSwapDetail(id: String): SwapEvent {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return localHistory.swaps(200, 0).firstOrNull { it.id == id }
                ?: throw NioDirectStationException("本地没有这条换电记录")
        }
        return apiClient.getSwapDetail(id)
    }

    suspend fun getAvailableCoupons(limit: Int = 50, offset: Int = 0): AvailableCouponsPage {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return directRewardsClient.coupons(direct, limit, offset)
        }
        return apiClient.getAvailableCoupons(limit = limit, offset = offset)
    }

    suspend fun getAssets(): NioAssets {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) return directAssetsClient.fetch(direct)
        throw IllegalStateException("资产接口需要启用 NIO 直连")
    }

    suspend fun checkInOnce(): CheckInOutcome = writeGate.withLock {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return@withLock directRewardsClient.checkIn(direct)
        }
        return@withLock apiClient.checkInOnce()
    }

    suspend fun verifyControlPin(pin: String): Boolean {
        val direct = configStore.currentDirectConfig()
        if (!direct.isConfigured) throw NioDirectException("请先完成 NIO 登录或填写直连凭据")
        if (configStore.currentBackendMode() == BackendMode.REMOTE) {
            throw NioDirectException("远程模式的车控 PIN 由后端处理")
        }
        return directClient.verifyControlPin(direct, pin)
    }

    suspend fun executeVehicleAction(
        action: VehicleControlAction,
        expandMirrors: Boolean = false,
        temperatureCelsius: Double? = null,
        recirculation: Int? = null
    ): ActionOutcome = writeGate.withLock {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val outcome = try {
                directClient.executeAction(
                    config = direct,
                    action = action,
                    expandMirrors = expandMirrors,
                    temperatureCelsius = temperatureCelsius,
                    recirculation = recirculation
                )
            } catch (error: Throwable) {
                android.util.Log.e("NioControl", "direct ${action.apiAction} failed: ${error.message}", error)
                throw error
            }
            runCatching { refreshVehicleAndOrders() }
            return@withLock outcome
        }
        val input = VehicleControlAction.buildActionInput(
            action = action,
            expandMirrors = expandMirrors,
            acTemperatureCelsius = temperatureCelsius,
            acRecirculation = recirculation
        )
        val outcome = apiClient.executeVehicleAction(input)
        runCatching { refreshVehicleAndOrders() }
        outcome
    }

    suspend fun createSwapOrder(stationId: String): CreateSwapOrderOutcome = writeGate.withLock {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val station = _activeStation.value
            val lat = station?.latitude ?: throw NioDirectStationException("缺少站点纬度，请刷新换电站后再下单")
            val lon = station.longitude ?: throw NioDirectStationException("缺少站点经度，请刷新换电站后再下单")
            val outcome = directStationClient.createSwapOrder(direct, stationId, lat, lon)
            // Do not fabricate a confirmed local order. The NIO order is shown
            // by the explicit outcome returned to the caller; active-order
            // reconciliation is intentionally left to a future official API.
            publishLocalEvent("order")
            return@withLock outcome
        }
        val outcome = apiClient.createSwapOrder(stationId)
        runCatching { refreshActiveOrdersOnly() }
        outcome
    }

    suspend fun getSendRouteSwitch(): SendRouteSwitchOutcome {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) return directRouteClient.fetchSwitch(direct)
        return apiClient.getSendRouteSwitch()
    }

    suspend fun planRoute(pois: List<SendRoutePoiInput>, includeChargeStops: Boolean): PlanRouteOutcome {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val location = _dashboard.value?.location
            return directRouteClient.plan(
                config = direct,
                pois = pois,
                includeChargeStops = includeChargeStops,
                vehicleLat = location?.latitude,
                vehicleLon = location?.longitude
            )
        }
        return apiClient.planRoute(PlanRouteInput(poiList = pois, includeChargeStops = includeChargeStops))
    }

    suspend fun sendRoute(input: SendRouteInput): SendRouteOutcome = writeGate.withLock {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            val location = _dashboard.value?.location
            return@withLock directRouteClient.send(direct, input, location?.latitude, location?.longitude)
        }
        return@withLock apiClient.sendRouteToVehicle(input)
    }

    suspend fun confirmSendRoute(token: String, btnAction: Int): SendRouteOutcome = writeGate.withLock {
        val direct = configStore.currentDirectConfig()
        if (direct.isConfigured && configStore.currentBackendMode() != BackendMode.REMOTE) {
            return@withLock directRouteClient.confirm(direct, token, btnAction)
        }
        return@withLock apiClient.confirmSendRoute(token, btnAction)
    }

    suspend fun saveFavoritePoi(entity: SavedPoiEntity) = savedPoiDao.upsert(entity)

    suspend fun deleteFavoritePoi(id: String) = savedPoiDao.deleteById(id)

    private fun imageCacheFile(sha256: String?): File {
        val safeKey = sha256?.filter { it.isLetterOrDigit() }?.take(32)?.ifBlank { null } ?: "default"
        return File(context.filesDir, "vehicle_img_$safeKey.bin")
    }

    private fun official2dCacheFile(config: com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig): java.io.File {
        val key = "${config.vehicleId}_${config.modelType ?: "car"}_${config.imageUrl?.hashCode() ?: 0}"
        return java.io.File(context.cacheDir, "official_2d_$key.zip")
    }

    private fun loadCachedOfficial2dImage(
        config: com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig,
        dashboard: VehicleDashboardUi?
    ): ByteArray? {
        val file = official2dCacheFile(config)
        if (!file.exists() || file.length() <= 0) return null
        val zip = runCatching { file.readBytes() }.getOrNull() ?: return null
        return NioCarImageClient().renderState(context, zip, dashboard)
    }

    private suspend fun loadOfficial2dImage(
        config: com.shuto.happyvalley.niopowerswapassist.core.security.NioDirectConfig,
        dashboard: VehicleDashboardUi?
    ): ByteArray? {
        val file = official2dCacheFile(config)
        val fresh = file.exists() && file.length() > 0 &&
            System.currentTimeMillis() - file.lastModified() < 6 * 60 * 60 * 1000L
        var zip = if (fresh) runCatching { file.readBytes() }.getOrNull() else null
        if (zip == null) {
            val downloaded = NioCarImageClient().fetchPackage(config)
            if (downloaded != null) {
                zip = downloaded
                runCatching {
                    context.cacheDir.listFiles { f -> f.name.startsWith("official_2d_") }
                        ?.forEach { it.delete() }
                    file.writeBytes(downloaded)
                }
            } else {
                // Keep showing the previous state image if the refresh failed.
                zip = if (file.exists()) runCatching { file.readBytes() }.getOrNull() else null
            }
        }
        val bytes = zip ?: return null
        return NioCarImageClient().renderState(context, bytes, dashboard)
    }

    private fun loadDiskCachedImage(sha256: String?) {
        val file = imageCacheFile(sha256)
        if (file.exists() && file.length() > 0) {
            runCatching { file.readBytes() }.getOrNull()?.let { _vehicleImageBytes.value = it }
        }
    }

    private suspend fun ensureVehicleImageCached(sha256: String?) {
        val target = imageCacheFile(sha256)
        if (target.exists() && target.length() > 0) {
            if (_vehicleImageBytes.value == null) {
                runCatching { target.readBytes() }.getOrNull()?.let { _vehicleImageBytes.value = it }
            }
            return
        }
        val bytes = runCatching { apiClient.getVehicleImageBytes() }.getOrNull() ?: return
        if (bytes.isEmpty()) return
        context.filesDir.listFiles { f -> f.name.startsWith("vehicle_img_") && f.name.endsWith(".bin") }
            ?.forEach { if (it.name != target.name) it.delete() }
        runCatching { target.writeBytes(bytes) }
        _vehicleImageBytes.value = bytes
    }

    private suspend inline fun <reified T> saveCache(key: String, value: T) {
        val json = runCatching { BackendJson.encodeToString(value) }.getOrNull() ?: return
        cacheDao.upsert(CachedPayloadEntity(key, json, System.currentTimeMillis()))
    }

    private suspend inline fun <reified T> decodeCache(key: String): T? {
        val raw = cacheDao.getByKey(key)?.jsonBody ?: return null
        return runCatching { BackendJson.decodeFromString<T>(raw) }.getOrNull()
    }

    companion object {
        private const val OFFICIAL_STATUS_POLL_MS = 30_000L
        private const val KEY_DIRECT_DASHBOARD = "direct_vehicle_dashboard"
        private const val KEY_VEHICLE_STATUS = "vehicle_status"
        private const val KEY_WIDGET_INFO = "widget_info"
        private const val KEY_VEHICLE_PROFILE = "vehicle_profile"
        private const val KEY_ACTIVE_ORDERS = "active_orders"
        private const val KEY_ACTIVE_STATION = "active_station"
        private const val KEY_SAVED_STATIONS = "saved_stations"
        private const val KEY_ENERGY_STATS = "energy_stats"
        private const val KEY_VEHICLE_HISTORY = "vehicle_history"
    }
}
