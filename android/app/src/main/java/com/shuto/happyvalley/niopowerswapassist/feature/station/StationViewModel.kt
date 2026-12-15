package com.shuto.happyvalley.niopowerswapassist.feature.station

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatteryReadinessMapper
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotModel
import com.shuto.happyvalley.niopowerswapassist.core.domain.BatterySlotStatus
import com.shuto.happyvalley.niopowerswapassist.core.domain.CoordTransform
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.domain.StationSnapshotUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.network.CreateSwapOrderOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.NearbyStation
import com.shuto.happyvalley.niopowerswapassist.core.network.StraightLineEnergyEstimate
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapStation
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapStationSearchItem
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import com.shuto.happyvalley.niopowerswapassist.core.security.UserPreferences
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

data class StationUiState(
    val isConfigured: Boolean = false,
    val isControlConfigured: Boolean = false,
    val isUsingSelectedStation: Boolean = false,
    val preferredBatteryType: String = BatteryReadinessMapper.ALL_BATTERY_TYPES,
    val station: StationSnapshotUi? = null,
    val filterOptions: List<String> = BatteryReadinessMapper.defaultFilterOptions,
    val groupedBatteries: Map<String, List<BatterySlotModel>> = emptyMap(),
    val readyCount: Int = 0,
    val chargingCount: Int = 0,
    val occupiedCount: Int = 0,
    val savedStations: List<SwapStation> = emptyList(),
    val savedStationDistancesKm: Map<String, Double> = emptyMap(),
    val searchQuery: String = "",
    val searchResults: List<SwapStationSearchItem> = emptyList(),
    val searchSource: String? = null,
    val hasSearched: Boolean = false,
    val nearbyStations: List<NearbyStation> = emptyList(),
    val hasLoadedNearby: Boolean = false,
    val energyEstimate: StraightLineEnergyEstimate? = null,
    val isEstimatingEnergy: Boolean = false,
    val isLoading: Boolean = false,
    val isSearching: Boolean = false,
    val isLoadingNearby: Boolean = false,
    val isCreatingOrder: Boolean = false,
    val createdOrder: CreateSwapOrderOutcome? = null,
    val errorMessage: String? = null,
    val pickerErrorMessage: String? = null
)

class StationViewModel(
    private val repository: AppRepository
) : ViewModel() {

    private data class LocalState(
        val searchQuery: String = "",
        val searchResults: List<SwapStationSearchItem> = emptyList(),
        val searchSource: String? = null,
        val hasSearched: Boolean = false,
        val nearbyStations: List<NearbyStation> = emptyList(),
        val hasLoadedNearby: Boolean = false,
        val energyEstimate: StraightLineEnergyEstimate? = null,
        val isEstimatingEnergy: Boolean = false,
        val isLoading: Boolean = false,
        val isSearching: Boolean = false,
        val isLoadingNearby: Boolean = false,
        val isCreatingOrder: Boolean = false,
        val createdOrder: CreateSwapOrderOutcome? = null,
        val errorMessage: String? = null,
        val pickerErrorMessage: String? = null
    )

    private val localState = MutableStateFlow(LocalState())
    private var lastStationRefreshMs: Long = 0L
    private var lastNearbyRefreshMs: Long = 0L

    val uiState: StateFlow<StationUiState> = combine(
        repository.configStore.configFlow,
        repository.configStore.preferencesFlow,
        repository.activeStation,
        repository.savedStations,
        repository.dashboard,
        localState
    ) { values ->
        val config = values[0] as BackendConfig
        val prefs = values[1] as UserPreferences
        val station = values[2] as? StationSnapshotUi
        @Suppress("UNCHECKED_CAST")
        val saved = values[3] as List<SwapStation>
        val dash = values[4] as? VehicleDashboardUi
        val local = values[5] as LocalState

        val rawBatteries = station?.batteries.orEmpty()
        val filterOptions = BatteryReadinessMapper.availableFilterOptions(
            batteries = rawBatteries,
            preferred = prefs.preferredBatteryType
        )
        val visible = BatteryReadinessMapper.filterBatteries(rawBatteries, prefs.preferredBatteryType)
        val groupedRaw = visible.groupBy { it.groupName }
        val groupedOrdered = BatteryReadinessMapper.sortGroupNames(groupedRaw.keys)
            .associateWith { groupedRaw[it].orEmpty() }

        val vehiclePos = dash?.location?.takeIf { it.isValid }
        val distances = if (vehiclePos != null) {
            buildMap {
                saved.forEach { st ->
                    val lat = st.latitude
                    val lon = st.longitude
                    if (lat != null && lon != null && LatLon(lat, lon).isValid) {
                        put(
                            st.stationId,
                            CoordTransform.haversineMeters(
                                vehiclePos.latitude,
                                vehiclePos.longitude,
                                lat,
                                lon
                            ) / 1000.0
                        )
                    }
                }
            }
        } else {
            emptyMap()
        }
        val sortedSaved = if (distances.isNotEmpty()) {
            saved.sortedBy { distances[it.stationId] ?: Double.POSITIVE_INFINITY }
        } else {
            saved
        }

        StationUiState(
            isConfigured = config.isConfigured,
            isControlConfigured = config.isControlConfigured,
            isUsingSelectedStation = prefs.selectedStationId.isNotBlank(),
            preferredBatteryType = prefs.preferredBatteryType,
            station = station,
            filterOptions = filterOptions,
            groupedBatteries = groupedOrdered,
            readyCount = visible.count { it.status == BatterySlotStatus.READY },
            chargingCount = visible.count { it.status == BatterySlotStatus.CHARGING },
            occupiedCount = visible.count { it.status == BatterySlotStatus.OCCUPIED },
            savedStations = sortedSaved,
            savedStationDistancesKm = distances,
            searchQuery = local.searchQuery,
            searchResults = local.searchResults,
            searchSource = local.searchSource,
            hasSearched = local.hasSearched,
            nearbyStations = local.nearbyStations,
            hasLoadedNearby = local.hasLoadedNearby,
            energyEstimate = local.energyEstimate,
            isEstimatingEnergy = local.isEstimatingEnergy,
            isLoading = local.isLoading,
            isSearching = local.isSearching,
            isLoadingNearby = local.isLoadingNearby,
            isCreatingOrder = local.isCreatingOrder,
            createdOrder = local.createdOrder,
            errorMessage = local.errorMessage,
            pickerErrorMessage = local.pickerErrorMessage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), StationUiState())

    fun ensureLoaded() {
        val now = System.currentTimeMillis()
        val stale = (now - lastStationRefreshMs) > 60_000L
        if (repository.activeStation.value == null || stale) {
            refreshStation()
        }
        viewModelScope.launch {
            runCatching { repository.loadSavedStations() }
        }
        val local = localState.value
        val nearbyStale = (now - lastNearbyRefreshMs) > 300_000L
        if ((local.nearbyStations.isEmpty() || nearbyStale) && !local.isLoadingNearby && repository.dashboard.value?.location != null) {
            loadNearbyAroundVehicle()
        }
    }

    fun onPickerOpened() {
        viewModelScope.launch {
            runCatching { repository.loadSavedStations() }
        }
        val local = localState.value
        if (local.nearbyStations.isEmpty() && !local.isLoadingNearby && repository.dashboard.value?.location != null) {
            loadNearbyAroundVehicle()
        }
    }

    fun refreshStation() {
        viewModelScope.launch {
            localState.update { it.copy(isLoading = true, errorMessage = null, energyEstimate = null) }
            runCatching { repository.refreshCurrentStation() }
                .onSuccess {
                    lastStationRefreshMs = System.currentTimeMillis()
                    localState.update { it.copy(isLoading = false) }
                }
                .onFailure { err ->
                    localState.update { it.copy(isLoading = false, errorMessage = err.message ?: "加载换电站失败") }
                }
        }
    }

    fun switchToNearest() {
        viewModelScope.launch {
            localState.update { it.copy(isLoading = true, errorMessage = null, pickerErrorMessage = null, energyEstimate = null) }
            runCatching { repository.selectNearestStation() }
                .onSuccess {
                    lastStationRefreshMs = System.currentTimeMillis()
                    localState.update { it.copy(isLoading = false) }
                    launch { runCatching { repository.loadSavedStations() } }
                }
                .onFailure { err ->
                    localState.update { it.copy(isLoading = false, errorMessage = err.message ?: "获取最近换电站失败") }
                }
        }
    }

    fun selectStation(stationId: String) {
        viewModelScope.launch {
            localState.update { it.copy(isLoading = true, errorMessage = null, pickerErrorMessage = null, energyEstimate = null) }
            runCatching { repository.selectStationById(stationId) }
                .onSuccess {
                    lastStationRefreshMs = System.currentTimeMillis()
                    localState.update { it.copy(isLoading = false) }
                    launch { runCatching { repository.loadSavedStations() } }
                }
                .onFailure { err ->
                    localState.update { it.copy(isLoading = false, errorMessage = err.message ?: "切换站点失败") }
                }
        }
    }

    fun selectBatteryFilter(type: String) {
        viewModelScope.launch { repository.configStore.setPreferredBatteryType(type) }
    }

    fun updateSearchQuery(query: String) {
        localState.update { it.copy(searchQuery = query) }
    }

    fun searchStations() {
        val query = localState.value.searchQuery.trim()
        if (query.isEmpty()) return
        viewModelScope.launch {
            localState.update { it.copy(isSearching = true, pickerErrorMessage = null) }
            runCatching { repository.searchStations(query) }
                .onSuccess { res ->
                    val matchedNearby = localState.value.nearbyStations
                        .filter { station -> station.name?.contains(query, ignoreCase = true) == true }
                        .map { station ->
                            SwapStationSearchItem(
                                stationId = station.stationId,
                                name = station.name ?: station.stationId,
                                address = String.format(Locale.US, "车旁周边 · 约 %.1f km", station.straightLineDistanceKm),
                                latitude = station.latitude,
                                longitude = station.longitude
                            )
                        }
                    val merged = (res.stations + matchedNearby).distinctBy { it.stationId }
                    localState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = merged,
                            searchSource = res.source,
                            hasSearched = true
                        )
                    }
                    launch { runCatching { repository.loadSavedStations() } }
                }
                .onFailure { err ->
                    localState.update {
                        it.copy(
                            isSearching = false,
                            hasSearched = true,
                            pickerErrorMessage = err.message ?: "搜索换电站失败"
                        )
                    }
                }
        }
    }

    fun loadNearbyAroundVehicle() {
        val pos = repository.dashboard.value?.location
        if (pos == null) {
            localState.update { it.copy(pickerErrorMessage = "当前车辆暂无坐标，无法检索周边换电站") }
            return
        }
        viewModelScope.launch {
            localState.update { it.copy(isLoadingNearby = true, pickerErrorMessage = null) }
            runCatching { repository.loadNearbyStations(pos.latitude, pos.longitude) }
                .onSuccess { res ->
                    lastNearbyRefreshMs = System.currentTimeMillis()
                    localState.update {
                        it.copy(
                            isLoadingNearby = false,
                            nearbyStations = res.stations,
                            hasLoadedNearby = true
                        )
                    }
                }
                .onFailure { err ->
                    localState.update {
                        it.copy(
                            isLoadingNearby = false,
                            hasLoadedNearby = true,
                            pickerErrorMessage = err.message ?: "获取周边站点失败"
                        )
                    }
                }
        }
    }

    fun estimateEnergyToCurrentStation() {
        val stationId = repository.activeStation.value?.stationId ?: return
        val pos = repository.dashboard.value?.location
        if (pos == null) {
            localState.update { it.copy(errorMessage = "当前车辆暂无坐标，无法估算抵达电耗") }
            return
        }
        viewModelScope.launch {
            localState.update { it.copy(isEstimatingEnergy = true, errorMessage = null) }
            runCatching {
                repository.estimateStraightLineEnergy(stationId, pos.latitude, pos.longitude)
            }.onSuccess { est ->
                localState.update { it.copy(isEstimatingEnergy = false, energyEstimate = est) }
            }.onFailure { err ->
                localState.update { it.copy(isEstimatingEnergy = false, errorMessage = err.message ?: "能耗估算失败") }
            }
        }
    }

    fun createSwapOrder(stationId: String) {
        if (localState.value.isCreatingOrder) return
        viewModelScope.launch {
            localState.update { it.copy(isCreatingOrder = true, errorMessage = null, createdOrder = null) }
            runCatching { repository.createSwapOrder(stationId) }
                .onSuccess { outcome ->
                    localState.update { it.copy(isCreatingOrder = false, createdOrder = outcome) }
                }
                .onFailure { err ->
                    localState.update { it.copy(isCreatingOrder = false, errorMessage = err.message ?: "创建换电订单失败") }
                }
        }
    }

    fun dismissOrderOutcome() {
        localState.update { it.copy(createdOrder = null) }
    }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = StationViewModel(repository) as T
    }
}
