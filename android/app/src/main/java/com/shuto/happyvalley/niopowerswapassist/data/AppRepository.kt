package com.shuto.happyvalley.niopowerswapassist.data

import android.content.Context
import com.shuto.happyvalley.niopowerswapassist.core.database.CachedPayloadDao
import com.shuto.happyvalley.niopowerswapassist.core.database.CachedPayloadEntity
import com.shuto.happyvalley.niopowerswapassist.core.database.SavedPoiDao
import com.shuto.happyvalley.niopowerswapassist.core.database.SavedPoiEntity
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import kotlin.random.Random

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
    private val savedPoiDao: SavedPoiDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

    private val _lastSyncAtMs = MutableStateFlow<Long?>(null)
    val lastSyncAtMs: StateFlow<Long?> = _lastSyncAtMs.asStateFlow()

    private var telemetryObserver: LiveTelemetryObserver? = null

    fun setLiveTelemetryObserver(observer: LiveTelemetryObserver) {
        telemetryObserver = observer
    }

    val savedPoisFlow: Flow<List<SavedPoiEntity>> = savedPoiDao.observeAll()

    suspend fun loadCachedState() = withContext(Dispatchers.IO) {
        val statusRes = decodeCache<UpstreamVehicleStatusResponse>(KEY_VEHICLE_STATUS)
        val widgetRes = decodeCache<UpstreamWidgetInfoResponse>(KEY_WIDGET_INFO)
        val profile = decodeCache<VehicleProfile>(KEY_VEHICLE_PROFILE)
        _dashboard.value = VehicleDashboardMapper.map(statusRes, widgetRes, profile)
        loadDiskCachedImage(profile?.imageSha256)

        decodeCache<List<ActiveServiceOrder>>(KEY_ACTIVE_ORDERS)?.let { _activeOrders.value = it }
        decodeCache<StationLiveResponse>(KEY_ACTIVE_STATION)?.let {
            _activeStation.value = BatteryReadinessMapper.toSnapshotUi(it)
        }
        decodeCache<List<SwapStation>>(KEY_SAVED_STATIONS)?.let { _savedStations.value = it }
        decodeCache<EnergyStats>(KEY_ENERGY_STATS)?.let { _energyStats.value = it }
        decodeCache<List<VehicleSnapshot>>(KEY_VEHICLE_HISTORY)?.let { _vehicleHistory.value = it }
    }

    fun startRealtimeCoordinator(isForegroundFlow: StateFlow<Boolean>) {
        scope.launch {
            loadCachedState()
            combine(configStore.configFlow, isForegroundFlow) { config, fg ->
                config to fg
            }.distinctUntilChanged().collectLatest { (config, isForeground) ->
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

    suspend fun refreshVehicleAndOrders(): VehicleDashboardUi? = coroutineScope {
        val statusDeferred = async { apiClient.getVehicleStatus() }
        val widgetDeferred = async { runCatching { apiClient.getWidgetInfoOrNull() }.getOrNull() }
        val profileDeferred = async { runCatching { apiClient.getVehicleProfile() }.getOrNull() }
        val ordersDeferred = async { runCatching { apiClient.getActiveOrders().items }.getOrNull() }
        val historyDeferred = async { runCatching { apiClient.getVehicleHistory(limit = 160).items }.getOrNull() }

        val statusRes = statusDeferred.await()
        val widgetRes = widgetDeferred.await()
        val profile = profileDeferred.await() ?: decodeCache<VehicleProfile>(KEY_VEHICLE_PROFILE)
        val orders = ordersDeferred.await() ?: _activeOrders.value
        val history = historyDeferred.await()

        val ui = VehicleDashboardMapper.map(statusRes, widgetRes, profile)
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

    private suspend fun refreshActiveOrdersOnly() {
        val orders = apiClient.getActiveOrders().items
        _activeOrders.value = orders
        saveCache(KEY_ACTIVE_ORDERS, orders)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, orders, _activeStation.value)
    }

    suspend fun refreshCurrentStation(): StationSnapshotUi {
        val selectedId = configStore.currentPreferences().selectedStationId
        val response = if (selectedId.isBlank()) {
            apiClient.getNearestStationLive()
        } else {
            apiClient.getStationLive(selectedId)
        }
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        _activeStation.value = ui
        _lastSyncAtMs.value = System.currentTimeMillis()
        saveCache(KEY_ACTIVE_STATION, response)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, ui)
        return ui
    }

    suspend fun selectNearestStation(): StationSnapshotUi {
        configStore.setSelectedStationId("")
        val response = apiClient.getNearestStationLive()
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        _activeStation.value = ui
        saveCache(KEY_ACTIVE_STATION, response)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, ui)
        return ui
    }

    suspend fun selectStationById(stationId: String): StationSnapshotUi {
        configStore.setSelectedStationId(stationId)
        val response = apiClient.getStationLive(stationId)
        val ui = BatteryReadinessMapper.toSnapshotUi(response)
        _activeStation.value = ui
        saveCache(KEY_ACTIVE_STATION, response)
        telemetryObserver?.onTelemetryUpdated(_dashboard.value, _activeOrders.value, ui)
        return ui
    }

    suspend fun loadSavedStations(query: String? = null): List<SwapStation> {
        val list = apiClient.getStations(limit = 100, offset = 0, query = query).items
        if (query.isNullOrBlank()) {
            _savedStations.value = list
            saveCache(KEY_SAVED_STATIONS, list)
        }
        return list
    }

    suspend fun searchStations(name: String): SwapStationSearchResult = apiClient.searchStations(name)

    suspend fun loadNearbyStations(latitude: Double, longitude: Double): NearbyStationResult =
        apiClient.getNearbyStations(latitude, longitude)

    suspend fun estimateStraightLineEnergy(
        stationId: String,
        vehicleLat: Double,
        vehicleLon: Double,
        stationLat: Double? = null,
        stationLon: Double? = null
    ): StraightLineEnergyEstimate = apiClient.getStraightLineEnergy(
        stationId = stationId,
        input = StraightLineEnergyRequest(
            latitude = vehicleLat,
            longitude = vehicleLon,
            stationLatitude = stationLat,
            stationLongitude = stationLon
        )
    )

    suspend fun refreshEnergyStats(fromIso: String, toIso: String): EnergyStats {
        val stats = apiClient.getEnergyStats(fromIso, toIso)
        _energyStats.value = stats
        saveCache(KEY_ENERGY_STATS, stats)
        return stats
    }

    suspend fun refreshCurrentCharging(): VehicleChargingSamplePage {
        val page = apiClient.getCurrentCharging()
        _chargingCurrent.value = page
        return page
    }

    suspend fun getChargingSessions(limit: Int = 50): List<VehicleChargingSession> =
        apiClient.getChargingSessions(limit).items

    suspend fun getChargingSessionSamples(sessionId: String): VehicleChargingSamplePage =
        apiClient.getChargingSessionSamples(sessionId)

    suspend fun getTrips(count: Int = 20, queryTime: Long? = null): VehicleTripPage =
        apiClient.getTrips(count, queryTime)

    suspend fun getTripTrack(journeyId: String): VehicleTripTrack =
        apiClient.getTripTrack(journeyId)

    suspend fun getSwaps(limit: Int = 100, offset: Int = 0): List<SwapEvent> =
        apiClient.getSwaps(limit, offset).items

    suspend fun getSwapDetail(id: String): SwapEvent =
        apiClient.getSwapDetail(id)

    suspend fun getAvailableCoupons(): AvailableCouponsPage =
        apiClient.getAvailableCoupons(limit = 50, offset = 0)

    suspend fun checkInOnce(): CheckInOutcome = apiClient.checkInOnce()

    suspend fun executeVehicleAction(
        action: VehicleControlAction,
        expandMirrors: Boolean = false,
        temperatureCelsius: Double? = null,
        recirculation: Int? = null
    ): ActionOutcome {
        val input = VehicleControlAction.buildActionInput(
            action = action,
            expandMirrors = expandMirrors,
            acTemperatureCelsius = temperatureCelsius,
            acRecirculation = recirculation
        )
        val outcome = apiClient.executeVehicleAction(input)
        runCatching { refreshVehicleAndOrders() }
        return outcome
    }

    suspend fun createSwapOrder(stationId: String): CreateSwapOrderOutcome {
        val outcome = apiClient.createSwapOrder(stationId)
        runCatching { refreshActiveOrdersOnly() }
        return outcome
    }

    suspend fun getSendRouteSwitch(): SendRouteSwitchOutcome = apiClient.getSendRouteSwitch()

    suspend fun planRoute(pois: List<SendRoutePoiInput>, includeChargeStops: Boolean): PlanRouteOutcome =
        apiClient.planRoute(PlanRouteInput(poiList = pois, includeChargeStops = includeChargeStops))

    suspend fun sendRoute(input: SendRouteInput): SendRouteOutcome = apiClient.sendRouteToVehicle(input)

    suspend fun confirmSendRoute(token: String, btnAction: Int): SendRouteOutcome =
        apiClient.confirmSendRoute(token, btnAction)

    suspend fun saveFavoritePoi(entity: SavedPoiEntity) = savedPoiDao.upsert(entity)

    suspend fun deleteFavoritePoi(id: String) = savedPoiDao.deleteById(id)

    private fun imageCacheFile(sha256: String?): File {
        val safeKey = sha256?.filter { it.isLetterOrDigit() }?.take(32)?.ifBlank { null } ?: "default"
        return File(context.filesDir, "vehicle_img_$safeKey.bin")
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
