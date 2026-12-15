package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathBuilder
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathSegment
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSamplePage
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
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
    val dashboard: VehicleDashboardUi? = null,
    val activeOrders: List<ActiveServiceOrder> = emptyList(),
    val vehicleImageBytes: ByteArray? = null,
    val chargingCurrent: VehicleChargingSamplePage? = null,
    val recentPathSegments: List<VehiclePathSegment> = emptyList(),
    val sseStatus: BackendEventStreamStatus = BackendEventStreamStatus.IDLE,
    val lastSyncAtMs: Long? = null,
    val isRefreshing: Boolean = false,
    val isActionInFlight: Boolean = false,
    val actionFeedback: String? = null,
    val errorMessage: String? = null
)

class VehicleViewModel(
    private val repository: AppRepository
) : ViewModel() {

    private val localState = MutableStateFlow(LocalStatus())

    private data class LocalStatus(
        val isRefreshing: Boolean = false,
        val isActionInFlight: Boolean = false,
        val actionFeedback: String? = null,
        val errorMessage: String? = null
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
        localState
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

        VehicleUiState(
            isConfigured = config?.isConfigured == true,
            isControlConfigured = config?.isControlConfigured == true,
            dashboard = dash,
            activeOrders = orders,
            vehicleImageBytes = image,
            chargingCurrent = charging,
            recentPathSegments = segments,
            sseStatus = sse,
            lastSyncAtMs = syncMs,
            isRefreshing = local.isRefreshing,
            isActionInFlight = local.isActionInFlight,
            actionFeedback = local.actionFeedback,
            errorMessage = local.errorMessage
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), VehicleUiState())

    fun refresh() {
        viewModelScope.launch {
            localState.update { it.copy(isRefreshing = true, errorMessage = null) }
            runCatching { repository.refreshVehicleAndOrders() }
                .onSuccess { localState.update { it.copy(isRefreshing = false) } }
                .onFailure { err ->
                    localState.update {
                        it.copy(isRefreshing = false, errorMessage = err.message ?: "刷新车辆状态失败")
                    }
                }
        }
    }

    fun executeAction(
        action: VehicleControlAction,
        expandMirrors: Boolean = false,
        temperatureCelsius: Double? = null,
        recirculation: Int? = null
    ) {
        if (localState.value.isActionInFlight) return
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
                        actionFeedback = "${action.title}：${outcome.status}${if (outcome.verified) "（已验证）" else ""}"
                    )
                }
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

    fun clearFeedback() {
        localState.update { it.copy(actionFeedback = null, errorMessage = null) }
    }

    class Factory(private val repository: AppRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = VehicleViewModel(repository) as T
    }
}
