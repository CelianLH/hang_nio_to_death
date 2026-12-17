package com.shuto.happyvalley.niopowerswapassist.feature.route

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.database.SavedPoiEntity
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.domain.SavedRoutePreset
import com.shuto.happyvalley.niopowerswapassist.core.map.NominatimPoiSearchProvider
import com.shuto.happyvalley.niopowerswapassist.core.map.PoiSearchResult
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiException
import com.shuto.happyvalley.niopowerswapassist.core.network.PlannedRouteOption
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteInput
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePoiInput
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRoutePopup
import com.shuto.happyvalley.niopowerswapassist.core.network.SendRouteSwitchOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapStation
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RoutePointRole {
    ORIGIN,
    WAYPOINT,
    DESTINATION
}

data class RouteUiState(
    val isConfigured: Boolean = false,
    val isDirectMode: Boolean = false,
    val switchOutcome: SendRouteSwitchOutcome? = null,
    val isLoadingSwitch: Boolean = false,
    val vehicleLocation: LatLon? = null,
    val customOrigin: SendRoutePoiInput? = null,
    val waypoints: List<SendRoutePoiInput> = emptyList(),
    val destination: SendRoutePoiInput? = null,
    val includeChargeStops: Boolean = true,
    val plans: List<PlannedRouteOption> = emptyList(),
    val selectedPlanIndex: Int = 0,
    val isPlanning: Boolean = false,
    val isSending: Boolean = false,
    val sendOutcome: SendRouteOutcome? = null,
    val activePopup: SendRoutePopup? = null,
    val confirmationToken: String? = null,
    val poiQuery: String = "",
    val poiSearchResults: List<PoiSearchResult> = emptyList(),
    val isSearchingPoi: Boolean = false,
    val favoritePois: List<SavedPoiEntity> = emptyList(),
    val savedStations: List<SwapStation> = emptyList(),
    val isEndpointUnsupported: Boolean = false,
    val sendResultUnknown: Boolean = false,
    val presets: List<SavedRoutePreset> = emptyList(),
    val errorMessage: String? = null
) {
    val canPlanOrSend: Boolean get() = destination != null && isConfigured

    fun buildRequestPois(): List<SendRoutePoiInput> {
        val dest = destination ?: return emptyList()
        return buildList {
            customOrigin?.let { add(it.copy(stationType = "orig")) }
            waypoints.forEach { add(it.copy(stationType = "waypoint")) }
            add(dest.copy(stationType = "dest"))
        }
    }
}

class RouteViewModel(
    private val repository: AppRepository,
    private val poiSearchProvider: NominatimPoiSearchProvider = NominatimPoiSearchProvider()
) : ViewModel() {

    private val local = MutableStateFlow(RouteUiState())
    private var poiSearchJob: Job? = null

    private val baseState = combine(
        repository.configStore.configFlow,
        repository.dashboard,
        repository.savedPoisFlow,
        repository.savedStations,
        local
    ) { cfg, dash, favs, stations, loc ->
        loc.copy(
            isConfigured = cfg.isConfigured,
            vehicleLocation = dash?.location,
            favoritePois = favs,
            savedStations = stations
        )
    }

    val uiState: StateFlow<RouteUiState> = combine(
        baseState,
        repository.configStore.preferencesFlow,
        repository.directConfig,
        repository.configStore.backendModeFlow
    ) { state, prefs, direct, mode ->
        state.copy(
            isConfigured = if (mode != com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE) {
                direct?.isConfigured == true
            } else state.isConfigured,
            isDirectMode = mode != com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE,
            presets = prefs.routePresets
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RouteUiState())

    fun initialize() {
        val state = local.value
        if (state.switchOutcome == null && !state.isLoadingSwitch) {
            refreshSwitch()
        }
        viewModelScope.launch {
            runCatching { repository.loadSavedStations() }
        }
    }

    fun refreshSwitch() {
        viewModelScope.launch {
            local.update { it.copy(isLoadingSwitch = true, errorMessage = null) }
            runCatching { repository.getSendRouteSwitch() }
                .onSuccess { sw ->
                    local.update { it.copy(isLoadingSwitch = false, isEndpointUnsupported = false, switchOutcome = sw) }
                }
                .onFailure { err ->
                    if (isUnsupportedRoute404(err)) {
                        local.update {
                            it.copy(isLoadingSwitch = false, isEndpointUnsupported = true, errorMessage = null)
                        }
                    } else {
                        local.update {
                            it.copy(isLoadingSwitch = false, errorMessage = err.message ?: "读取发车机开关失败")
                        }
                    }
                }
        }
    }

    fun updatePoiQuery(q: String) {
        local.update { it.copy(poiQuery = q) }
    }

    fun searchPoi() {
        val q = local.value.poiQuery.trim()
        if (q.isEmpty()) return
        poiSearchJob?.cancel()
        poiSearchJob = viewModelScope.launch {
            local.update { it.copy(isSearchingPoi = true, errorMessage = null) }
            delay(320L)
            runCatching { poiSearchProvider.search(q) }
                .onSuccess { results ->
                    if (local.value.poiQuery.trim() == q) {
                        local.update { it.copy(isSearchingPoi = false, poiSearchResults = results) }
                    }
                }
                .onFailure { err ->
                    if (err is kotlinx.coroutines.CancellationException) return@onFailure
                    local.update { it.copy(isSearchingPoi = false, errorMessage = err.message ?: "搜索地点失败") }
                }
        }
    }

    fun applyPoint(role: RoutePointRole, poi: SendRoutePoiInput) {
        local.update { cur ->
            when (role) {
                RoutePointRole.ORIGIN -> cur.copy(customOrigin = poi, plans = emptyList(), sendOutcome = null)
                RoutePointRole.WAYPOINT -> {
                    val next = if (cur.waypoints.size < 10) cur.waypoints + poi else cur.waypoints
                    cur.copy(waypoints = next, plans = emptyList(), sendOutcome = null)
                }
                RoutePointRole.DESTINATION -> cur.copy(destination = poi, plans = emptyList(), sendOutcome = null)
            }
        }
        if (local.value.destination != null) {
            planNow()
        }
    }

    fun clearOrigin() = local.update { it.copy(customOrigin = null, plans = emptyList()) }

    fun saveCurrentAsPreset(name: String) {
        val current = local.value
        val dest = current.destination ?: return
        val trimmed = name.trim().ifBlank { dest.name }
        viewModelScope.launch {
            repository.configStore.saveRoutePreset(
                SavedRoutePreset(
                    id = "route-${System.currentTimeMillis()}",
                    name = trimmed,
                    origin = current.customOrigin,
                    waypoints = current.waypoints,
                    destination = dest,
                    includeChargeStops = current.includeChargeStops,
                    createdAtMs = System.currentTimeMillis(),
                    lastUsedAtMs = 0L
                )
            )
        }
    }

    fun renamePreset(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { repository.configStore.renameRoutePreset(id, trimmed) }
    }

    fun deletePreset(id: String) {
        viewModelScope.launch { repository.configStore.deleteRoutePreset(id) }
    }

    fun loadPreset(preset: SavedRoutePreset) {
        local.update {
            it.copy(
                customOrigin = preset.origin,
                waypoints = preset.waypoints,
                destination = preset.destination,
                includeChargeStops = preset.includeChargeStops,
                plans = emptyList(),
                sendOutcome = null,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            repository.configStore.saveRoutePreset(preset.copy(lastUsedAtMs = System.currentTimeMillis()))
        }
        planNow()
    }

    fun prefillDestination(name: String, latitude: Double, longitude: Double) {
        local.update {
            it.copy(
                destination = SendRoutePoiInput(name = name, latitude = latitude, longitude = longitude),
                waypoints = emptyList(),
                plans = emptyList(),
                sendOutcome = null,
                errorMessage = null
            )
        }
    }

    fun sendPreset(preset: SavedRoutePreset) {
        local.update {
            it.copy(
                customOrigin = preset.origin,
                waypoints = preset.waypoints,
                destination = preset.destination,
                includeChargeStops = preset.includeChargeStops,
                plans = emptyList(),
                sendOutcome = null,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            repository.configStore.saveRoutePreset(preset.copy(lastUsedAtMs = System.currentTimeMillis()))
        }
        sendToVehicle()
    }

    fun removeWaypoint(index: Int) {
        local.update { cur ->
            if (index !in cur.waypoints.indices) return@update cur
            cur.copy(waypoints = cur.waypoints.toMutableList().apply { removeAt(index) }, plans = emptyList())
        }
    }

    fun moveWaypointUp(index: Int) {
        local.update { cur ->
            if (index <= 0 || index >= cur.waypoints.size) return@update cur
            val list = cur.waypoints.toMutableList()
            val item = list.removeAt(index)
            list.add(index - 1, item)
            cur.copy(waypoints = list, plans = emptyList())
        }
    }

    fun moveWaypointDown(index: Int) {
        local.update { cur ->
            if (index < 0 || index >= cur.waypoints.lastIndex) return@update cur
            val list = cur.waypoints.toMutableList()
            val item = list.removeAt(index)
            list.add(index + 1, item)
            cur.copy(waypoints = list, plans = emptyList())
        }
    }

    fun swapWaypointWithDestination(index: Int) {
        local.update { cur ->
            val wp = cur.waypoints.getOrNull(index) ?: return@update cur
            val dest = cur.destination ?: return@update cur
            val list = cur.waypoints.toMutableList().apply { set(index, dest) }
            cur.copy(waypoints = list, destination = wp, plans = emptyList())
        }
    }

    fun setIncludeChargeStops(enabled: Boolean) {
        local.update { it.copy(includeChargeStops = enabled, plans = emptyList()) }
        if (local.value.destination != null) planNow()
    }

    fun selectPlan(index: Int) {
        local.update { it.copy(selectedPlanIndex = index) }
    }

    fun planNow() {
        val current = local.value
        val pois = current.buildRequestPois()
        if (pois.isEmpty() || current.isPlanning) return

        viewModelScope.launch {
            local.update { it.copy(isPlanning = true, errorMessage = null, sendOutcome = null) }
            runCatching { repository.planRoute(pois, current.includeChargeStops) }
                .onSuccess { outcome ->
                    local.update {
                        it.copy(
                            isPlanning = false,
                            plans = outcome.plans,
                            selectedPlanIndex = 0,
                            errorMessage = outcome.toastMsg?.takeIf { _ -> outcome.plans.isEmpty() }
                        )
                    }
                }
                .onFailure { err ->
                    if (isUnsupportedRoute404(err)) {
                        local.update {
                            it.copy(
                                isPlanning = false,
                                isEndpointUnsupported = true,
                                errorMessage = "当前车辆平台暂未适配发车机规划/发送接口（上游返回 HTTP 404）"
                            )
                        }
                    } else {
                        local.update { it.copy(isPlanning = false, errorMessage = err.message ?: "路线规划失败") }
                    }
                }
        }
    }

    fun sendToVehicle() {
        val current = local.value
        val pois = current.buildRequestPois()
        if (pois.isEmpty() || current.isSending) return
        viewModelScope.launch {
            var chosen = local.value.plans.getOrNull(local.value.selectedPlanIndex)
            if (chosen == null && current.isDirectMode) {
                local.update { it.copy(isPlanning = true, errorMessage = null) }
                val planned = runCatching {
                    repository.planRoute(pois, current.includeChargeStops)
                }.getOrElse { err ->
                    local.update {
                        it.copy(isPlanning = false, errorMessage = err.message ?: "路线规划失败")
                    }
                    return@launch
                }
                chosen = planned.plans.firstOrNull()
                if (chosen == null) {
                    local.update { it.copy(isPlanning = false, errorMessage = "未找到可发送的路线") }
                    return@launch
                }
                local.update {
                    it.copy(
                        isPlanning = false,
                        plans = planned.plans,
                        selectedPlanIndex = 0
                    )
                }
            }
            val input = if (chosen != null) {
                SendRouteInput(
                    poiList = chosen.poiList,
                    driver = chosen.driver,
                    routeId = chosen.routeId,
                    includeChargeStops = current.includeChargeStops
                )
            } else {
                SendRouteInput(
                    poiList = pois,
                    includeChargeStops = current.includeChargeStops,
                    autoPlan = true
                )
            }
            local.update { it.copy(isSending = true, errorMessage = null, activePopup = null, confirmationToken = null, sendResultUnknown = false) }
            runCatching { repository.sendRoute(input) }
                .onSuccess { outcome -> applySendOutcome(outcome) }
                .onFailure { err ->
                    if (isUnsupportedRoute404(err)) {
                        local.update {
                            it.copy(
                                isSending = false,
                                isEndpointUnsupported = true,
                                errorMessage = "当前车辆平台暂未适配发车机规划/发送接口（上游返回 HTTP 404）"
                            )
                        }
                    } else if (err is java.net.SocketTimeoutException ||
                        (err is java.io.IOException && err !is BackendApiException)
                    ) {
                        local.update {
                            it.copy(
                                isSending = false,
                                sendResultUnknown = true,
                                errorMessage = "发送超时或连接中断，无法确认车机是否已收到路线。请先到车机导航界面确认，不要重复发送。"
                            )
                        }
                    } else {
                        local.update { it.copy(isSending = false, errorMessage = err.message ?: "发送车机失败") }
                    }
                }
        }
    }

    fun acknowledgeUnknownSendResult() {
        local.update { it.copy(sendResultUnknown = false, errorMessage = null) }
    }

    fun confirmPopupChoice(btnAction: Int) {
        val token = local.value.confirmationToken ?: return
        if (local.value.isSending) return
        viewModelScope.launch {
            local.update { it.copy(isSending = true, activePopup = null, confirmationToken = null, errorMessage = null) }
            runCatching { repository.confirmSendRoute(token, btnAction) }
                .onSuccess { outcome -> applySendOutcome(outcome) }
                .onFailure { err ->
                    local.update { it.copy(isSending = false, errorMessage = err.message ?: "确认发送失败") }
                }
        }
    }

    fun dismissPopup() = local.update { it.copy(activePopup = null, confirmationToken = null) }

    private fun isUnsupportedRoute404(err: Throwable): Boolean =
        (err as? BackendApiException)?.statusCode == 404

    fun saveFavorite(poi: SendRoutePoiInput) {
        viewModelScope.launch {
            val id = "${poi.name}:${poi.latitude}:${poi.longitude}"
            repository.saveFavoritePoi(
                SavedPoiEntity(
                    id = id,
                    name = poi.name,
                    address = poi.address,
                    latitude = poi.latitude,
                    longitude = poi.longitude,
                    resourceId = poi.resourceId,
                    stationType = poi.stationType,
                    createdAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    fun deleteFavorite(id: String) {
        viewModelScope.launch { repository.deleteFavoritePoi(id) }
    }

    private fun applySendOutcome(outcome: SendRouteOutcome) {
        if (outcome.popupMessage != null) {
            local.update {
                it.copy(
                    isSending = false,
                    sendResultUnknown = false,
                    sendOutcome = outcome,
                    activePopup = outcome.popupMessage,
                    confirmationToken = outcome.confirmationToken
                )
            }
        } else {
            local.update {
                it.copy(
                    isSending = false,
                    sendResultUnknown = false,
                    sendOutcome = outcome,
                    activePopup = null,
                    confirmationToken = null
                )
            }
        }
    }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = RouteViewModel(repository) as T
    }
}
