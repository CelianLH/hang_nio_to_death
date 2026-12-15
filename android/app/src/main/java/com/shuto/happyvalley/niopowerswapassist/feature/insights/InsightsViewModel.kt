package com.shuto.happyvalley.niopowerswapassist.feature.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.network.AvailableCouponsPage
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiException
import com.shuto.happyvalley.niopowerswapassist.core.network.CheckInOutcome
import com.shuto.happyvalley.niopowerswapassist.core.network.EnergyStats
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapEvent
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSamplePage
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSession
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTrip
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleTripTrack
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit

data class InsightsUiState(
    val isConfigured: Boolean = false,
    val energyStats: EnergyStats? = null,
    val activeOrders: List<ActiveServiceOrder> = emptyList(),
    val isLoadingOverview: Boolean = false,
    val checkInOutcome: CheckInOutcome? = null,
    val isCheckingIn: Boolean = false,
    val couponsPage: AvailableCouponsPage? = null,
    val isLoadingCoupons: Boolean = false,
    val currentCharging: VehicleChargingSamplePage? = null,
    val chargingSessions: List<VehicleChargingSession> = emptyList(),
    val selectedSessionSamples: VehicleChargingSamplePage? = null,
    val isLoadingCharging: Boolean = false,
    val swaps: List<SwapEvent> = emptyList(),
    val selectedSwapDetail: SwapEvent? = null,
    val isLoadingSwaps: Boolean = false,
    val trips: List<VehicleTrip> = emptyList(),
    val tripsHasMore: Boolean = false,
    val tripsNextQueryTime: Long? = null,
    val isLoadingTrips: Boolean = false,
    val selectedTripTrack: VehicleTripTrack? = null,
    val tripTrackNotFound: Boolean = false,
    val isLoadingTrack: Boolean = false,
    val errorMessage: String? = null
)

class InsightsViewModel(
    private val repository: AppRepository
) : ViewModel() {

    private val local = MutableStateFlow(InsightsUiState())

    val uiState: StateFlow<InsightsUiState> = combine(
        repository.configStore.configFlow,
        repository.energyStats,
        repository.activeOrders,
        repository.chargingCurrent,
        local
    ) { cfg, stats, orders, currentCharging, loc ->
        loc.copy(
            isConfigured = cfg.isConfigured,
            energyStats = stats ?: loc.energyStats,
            activeOrders = orders,
            currentCharging = currentCharging ?: loc.currentCharging
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), InsightsUiState())

    fun refreshOverview() {
        viewModelScope.launch {
            local.update { it.copy(isLoadingOverview = true, errorMessage = null) }
            val now = Instant.now()
            val from = now.minus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString()
            val to = now.truncatedTo(ChronoUnit.SECONDS).toString()
            runCatching { repository.refreshEnergyStats(from, to) }
                .onSuccess { stats ->
                    local.update { it.copy(isLoadingOverview = false, energyStats = stats) }
                }
                .onFailure { err ->
                    local.update {
                        it.copy(isLoadingOverview = false, errorMessage = err.message ?: "刷新补能统计失败")
                    }
                }
        }
    }

    fun performDailyCheckIn() {
        if (local.value.isCheckingIn) return
        viewModelScope.launch {
            local.update { it.copy(isCheckingIn = true, errorMessage = null) }
            runCatching { repository.checkInOnce() }
                .onSuccess { outcome ->
                    local.update { it.copy(isCheckingIn = false, checkInOutcome = outcome) }
                }
                .onFailure { err ->
                    local.update {
                        it.copy(isCheckingIn = false, errorMessage = err.message ?: "每日签到失败")
                    }
                }
        }
    }

    fun dismissCheckInOutcome() = local.update { it.copy(checkInOutcome = null) }

    fun loadCoupons() {
        viewModelScope.launch {
            local.update { it.copy(isLoadingCoupons = true, errorMessage = null) }
            runCatching { repository.getAvailableCoupons() }
                .onSuccess { page -> local.update { it.copy(isLoadingCoupons = false, couponsPage = page) } }
                .onFailure { err ->
                    local.update { it.copy(isLoadingCoupons = false, errorMessage = err.message ?: "加载优惠券失败") }
                }
        }
    }

    fun loadChargingOverview() {
        viewModelScope.launch {
            local.update { it.copy(isLoadingCharging = true, errorMessage = null) }
            runCatching {
                runCatching { repository.refreshCurrentCharging() }
                repository.getChargingSessions(limit = 50)
            }.onSuccess { sessions ->
                local.update { it.copy(isLoadingCharging = false, chargingSessions = sessions) }
            }.onFailure { err ->
                local.update {
                    it.copy(isLoadingCharging = false, errorMessage = err.message ?: "加载充电记录失败")
                }
            }
        }
    }

    fun loadCurrentChargingOnly() {
        viewModelScope.launch {
            local.update { it.copy(isLoadingCharging = true, errorMessage = null) }
            runCatching { repository.refreshCurrentCharging() }
                .onSuccess { local.update { it.copy(isLoadingCharging = false) } }
                .onFailure { err ->
                    local.update { it.copy(isLoadingCharging = false, errorMessage = err.message ?: "读取当前充电曲线失败") }
                }
        }
    }

    fun loadSessionSamples(sessionId: String) {
        viewModelScope.launch {
            local.update { it.copy(isLoadingCharging = true, selectedSessionSamples = null, errorMessage = null) }
            runCatching { repository.getChargingSessionSamples(sessionId) }
                .onSuccess { page ->
                    local.update { it.copy(isLoadingCharging = false, selectedSessionSamples = page) }
                }
                .onFailure { err ->
                    local.update { it.copy(isLoadingCharging = false, errorMessage = err.message ?: "读取充电明细失败") }
                }
        }
    }

    fun loadSwaps() {
        viewModelScope.launch {
            local.update { it.copy(isLoadingSwaps = true, errorMessage = null) }
            runCatching { repository.getSwaps(limit = 100, offset = 0) }
                .onSuccess { list -> local.update { it.copy(isLoadingSwaps = false, swaps = list) } }
                .onFailure { err ->
                    local.update { it.copy(isLoadingSwaps = false, errorMessage = err.message ?: "加载换电记录失败") }
                }
        }
    }

    fun loadSwapDetail(id: String) {
        viewModelScope.launch {
            local.update { it.copy(isLoadingSwaps = true, errorMessage = null) }
            runCatching { repository.getSwapDetail(id) }
                .onSuccess { detail ->
                    local.update { it.copy(isLoadingSwaps = false, selectedSwapDetail = detail) }
                }
                .onFailure { err ->
                    local.update { it.copy(isLoadingSwaps = false, errorMessage = err.message ?: "读取账单详情失败") }
                }
        }
    }

    fun loadTrips(reset: Boolean = true) {
        if (local.value.isLoadingTrips) return
        val cursor = if (reset) null else local.value.tripsNextQueryTime
        if (!reset && (!local.value.tripsHasMore || cursor == null)) return

        viewModelScope.launch {
            local.update { it.copy(isLoadingTrips = true, errorMessage = null) }
            runCatching { repository.getTrips(count = 20, queryTime = cursor) }
                .onSuccess { page ->
                    local.update { cur ->
                        val merged = if (reset) page.items else (cur.trips + page.items).distinctBy { it.id }
                        cur.copy(
                            isLoadingTrips = false,
                            trips = merged,
                            tripsHasMore = page.hasMore,
                            tripsNextQueryTime = page.nextQueryTime
                        )
                    }
                }
                .onFailure { err ->
                    local.update { it.copy(isLoadingTrips = false, errorMessage = err.message ?: "加载行程列表失败") }
                }
        }
    }

    fun loadTripTrack(journeyId: String) {
        viewModelScope.launch {
            local.update {
                it.copy(
                    isLoadingTrack = true,
                    selectedTripTrack = null,
                    tripTrackNotFound = false,
                    errorMessage = null
                )
            }
            runCatching { repository.getTripTrack(journeyId) }
                .onSuccess { track ->
                    local.update { it.copy(isLoadingTrack = false, selectedTripTrack = track) }
                }
                .onFailure { err ->
                    val notFound = (err as? BackendApiException)?.errorCode == "trip_track_not_found"
                    local.update {
                        it.copy(
                            isLoadingTrack = false,
                            tripTrackNotFound = notFound,
                            errorMessage = if (notFound) null else (err.message ?: "读取行程轨迹失败")
                        )
                    }
                }
        }
    }

    fun findTripById(tripId: String): VehicleTrip? =
        local.value.trips.firstOrNull { it.id == tripId }

    fun findSessionById(sessionId: String): VehicleChargingSession? =
        local.value.chargingSessions.firstOrNull { it.id == sessionId }

    fun findSwapById(swapId: String): SwapEvent? =
        local.value.selectedSwapDetail?.takeIf { it.id == swapId }
            ?: local.value.swaps.firstOrNull { it.id == swapId }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = InsightsViewModel(repository) as T
    }
}
