package com.shuto.happyvalley.niopowerswapassist.feature.route

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.database.SavedPoiEntity
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.map.NominatimPoiSearchProvider
import com.shuto.happyvalley.niopowerswapassist.core.map.PoiSearchResult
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RoutePointRole {
    ORIGIN,
    WAYPOINT,
    DESTINATION
}

data class RouteUiState(
    val isConfigured: Boolean = false,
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

    val uiState: StateFlow<RouteUiState> = combine(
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
        viewModelScope.launch {
            local.update { it.copy(isSearchingPoi = true, errorMessage = null) }
            runCatching { poiSearchProvider.search(q) }
                .onSuccess { results ->
                    local.update { it.copy(isSearchingPoi = false, poiSearchResults = results) }
                }
                .onFailure { err ->
                    local.update { it.copy(isSearchingPoi = false, errorMessage = err.message ?: "搜索地点失败") }
                }
        }
    }

    fun applyPoint(role: RoutePointRole, poi: SendRoutePoiInput) {
        local.update { cur ->
            when (role) {
                RoutePointRole.ORIGIN -> cur.copy(customOrigin = poi, plans = emptyList(), sendOutcome = null)
                RoutePointRole.WAYPOINT -> {
                    val next = if (cur.waypoints.size < 5) cur.waypoints + poi else cur.waypoints
                    cur.copy(waypoints = next, plans = emptyList(), sendOutcome = null)
                }
                RoutePointRole.DESTINATION -> cur.copy(destination = poi, plans = emptyList(), sendOutcome = null)
            }
        }
        if (local.value.destination != null && repository.configStore.let { true }) {
            planNow()
        }
    }

    fun clearOrigin() = local.update { it.copy(customOrigin = null, plans = emptyList()) }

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

    fun setIncludeChargeStops(enabled: Boolean) {
        local.update { it.copy(includeChargeStops = enabled, plans = emptyList()) }
        if (local.value.destination != null) planNow()
    }

    fun selectPlan(index: Int) {
        local.update { it.copy(selectedPlanIndex = index) }
    }

    fun planNow() {
        val current = uiState.value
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
        val current = uiState.value
        val pois = current.buildRequestPois()
        if (pois.isEmpty() || current.isSending) return
        val chosen = current.plans.getOrNull(current.selectedPlanIndex)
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

        viewModelScope.launch {
            local.update { it.copy(isSending = true, errorMessage = null, activePopup = null, confirmationToken = null) }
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
                    } else {
                        local.update { it.copy(isSending = false, errorMessage = err.message ?: "发送车机失败") }
                    }
                }
        }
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
        (err.message ?: "").contains("404", ignoreCase = true)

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
                    sendOutcome = outcome,
                    activePopup = outcome.popupMessage,
                    confirmationToken = outcome.confirmationToken
                )
            }
        } else {
            local.update {
                it.copy(
                    isSending = false,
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
