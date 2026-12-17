package com.shuto.happyvalley.niopowerswapassist.feature.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.ElectricBolt
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToastHost
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioAssistTheme
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBottomSheet
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassIconButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTab
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTabBar
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTopAction
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTopBar
import com.shuto.happyvalley.niopowerswapassist.core.security.UserPreferences
import com.shuto.happyvalley.niopowerswapassist.di.AppContainer
import com.shuto.happyvalley.niopowerswapassist.feature.insights.ChargingCurveScreen
import com.shuto.happyvalley.niopowerswapassist.feature.insights.ChargingListScreen
import com.shuto.happyvalley.niopowerswapassist.feature.insights.InsightsScreen
import com.shuto.happyvalley.niopowerswapassist.feature.insights.InsightsViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.insights.SwapDetailScreen
import com.shuto.happyvalley.niopowerswapassist.feature.insights.SwapsListScreen
import com.shuto.happyvalley.niopowerswapassist.feature.insights.TripTrackDetailScreen
import com.shuto.happyvalley.niopowerswapassist.feature.insights.TripsListScreen
import com.shuto.happyvalley.niopowerswapassist.feature.login.LoginScreen
import com.shuto.happyvalley.niopowerswapassist.feature.login.LoginViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.route.RouteSendScreen
import com.shuto.happyvalley.niopowerswapassist.feature.route.RouteViewModel
import android.annotation.SuppressLint
import com.shuto.happyvalley.niopowerswapassist.feature.settings.SettingsScreen
import com.shuto.happyvalley.niopowerswapassist.feature.settings.SettingsViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.station.NearbyStationsScreen
import com.shuto.happyvalley.niopowerswapassist.feature.station.StationScreen
import com.shuto.happyvalley.niopowerswapassist.feature.station.StationViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.ControlPinDialog
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.VehicleControlSheetContent
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.GarageFullscreen
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.VehicleScreen
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.VehicleViewModel
import kotlinx.coroutines.launch

private data class TopTab(
    val label: String,
    val title: String,
    val icon: ImageVector
) {
    companion object {
        val entries = listOf(
            TopTab("车辆", "车辆", Icons.Outlined.DirectionsCar),
            TopTab("换电站", "换电站", Icons.Outlined.EvStation),
            TopTab("数据", "用车账本", Icons.Outlined.Analytics)
        )
    }
}

private sealed interface AppSubRoute {
    val headerTitle: String
    val key: String

    data object ChargingList : AppSubRoute {
        override val headerTitle: String = "充电记录"
        override val key: String = "charging-list"
    }

    data class ChargingCurve(val sessionId: String?) : AppSubRoute {
        override val headerTitle: String = if (sessionId == null) "实时充电曲线" else "充电详情曲线"
        override val key: String = "charging-curve:${sessionId.orEmpty()}"
    }

    data object TripsList : AppSubRoute {
        override val headerTitle: String = "全部行程"
        override val key: String = "trips"
    }

    data class TripDetail(val tripId: String) : AppSubRoute {
        override val headerTitle: String = "行程轨迹与明细"
        override val key: String = "trip:$tripId"
    }

    data object SwapsList : AppSubRoute {
        override val headerTitle: String = "换电记录"
        override val key: String = "swaps"
    }

    data class SwapDetail(val swapId: String) : AppSubRoute {
        override val headerTitle: String = "换电账单详情"
        override val key: String = "swap:$swapId"
    }

    data object RouteSend : AppSubRoute {
        override val headerTitle: String = "规划并发送路线"
        override val key: String = "route"
    }




    data object NearbyStations : AppSubRoute {
        override val headerTitle: String = "附近换电站"
        override val key: String = "nearby-stations"
    }

    data object Login : AppSubRoute {
        override val headerTitle: String = "蔚来账号登录"
        override val key: String = "login"
    }

    data object Settings : AppSubRoute {
        override val headerTitle: String = "设置"
        override val key: String = "settings"
    }


    companion object {
        fun fromKey(key: String?): AppSubRoute? = when {
            key == null -> null
            key == ChargingList.key -> ChargingList
            key.startsWith("charging-curve:") -> ChargingCurve(
                key.substringAfter(':').takeIf { it.isNotBlank() }
            )
            key == TripsList.key -> TripsList
            key.startsWith("trip:") -> TripDetail(key.substringAfter(':'))
            key == SwapsList.key -> SwapsList
            key.startsWith("swap:") -> SwapDetail(key.substringAfter(':'))
            key == RouteSend.key -> RouteSend
            key == Settings.key -> Settings
            key == Login.key -> Login
            key == NearbyStations.key -> NearbyStations
            else -> null
        }
    }
}

@SuppressLint("UnsafeOptInUsageError")
@Composable
fun NioAssistRoot(container: AppContainer) {
    val context = LocalContext.current
    val prefs by container.configStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val scope = rememberCoroutineScope()

    val vehicleVm: VehicleViewModel = viewModel(factory = VehicleViewModel.Factory(container.repository))
    val stationVm: StationViewModel = viewModel(factory = StationViewModel.Factory(container.repository))
    val insightsVm: InsightsViewModel = viewModel(factory = InsightsViewModel.Factory(container.repository))
    val routeVm: RouteViewModel = viewModel(factory = RouteViewModel.Factory(container.repository))
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(container.repository))
    val loginVm: LoginViewModel = viewModel(factory = LoginViewModel.Factory(container.repository))

    val vehicleUiState by vehicleVm.uiState.collectAsStateWithLifecycle()
    val pinPrompt by vehicleVm.pinPrompt.collectAsStateWithLifecycle()
    val directConfig by container.repository.directConfig.collectAsStateWithLifecycle()
    val repoNeedsLogin by container.repository.needsLogin.collectAsStateWithLifecycle()
    val loginUiState by loginVm.uiState.collectAsStateWithLifecycle()
    var showControlSheet by rememberSaveable { mutableStateOf(false) }
    var garageOpen by rememberSaveable { mutableStateOf(false) }
    var showStationMenu by rememberSaveable { mutableStateOf(false) }
    var stationPickerSignal by rememberSaveable { mutableIntStateOf(0) }
    var loginPrompted by rememberSaveable { mutableStateOf(false) }
    var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
    var backStackKeys by rememberSaveable { mutableStateOf(emptyList<String>()) }

    val currentSubRoute = AppSubRoute.fromKey(backStackKeys.lastOrNull())
    val activeTab = TopTab.entries[selectedTabIndex.coerceIn(0, TopTab.entries.lastIndex)]

    fun push(route: AppSubRoute) {
        backStackKeys = backStackKeys + route.key
    }

    fun pop() {
        if (backStackKeys.isNotEmpty()) backStackKeys = backStackKeys.dropLast(1)
    }

    BackHandler(enabled = currentSubRoute != null) { pop() }

    LaunchedEffect(vehicleUiState.needsLogin, repoNeedsLogin, currentSubRoute) {
        if ((vehicleUiState.needsLogin || repoNeedsLogin) && !loginPrompted && currentSubRoute == null) {
            loginPrompted = true
            loginVm.reset()
            push(AppSubRoute.Login)
        }
        if (!vehicleUiState.needsLogin && !repoNeedsLogin) loginPrompted = false
    }

    NioAssistTheme(themeMode = prefs.themeMode) {
        val refreshCurrent: () -> Unit = {
            when (activeTab) {
                TopTab.entries[0] -> vehicleVm.refresh()
                TopTab.entries[1] -> stationVm.refreshStation()
                else -> insightsVm.refreshOverview(30)
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = 56.dp)
                    .imePadding()
            ) {
                when (val route = currentSubRoute) {
                    AppSubRoute.ChargingList -> ChargingListScreen(
                        viewModel = insightsVm,
                        onOpenCurrentCurve = { push(AppSubRoute.ChargingCurve(null)) },
                        onOpenSessionCurve = { sid -> push(AppSubRoute.ChargingCurve(sid)) }
                    )
                    is AppSubRoute.ChargingCurve -> ChargingCurveScreen(
                        viewModel = insightsVm,
                        sessionId = route.sessionId
                    )
                    AppSubRoute.TripsList -> TripsListScreen(
                        viewModel = insightsVm,
                        onOpenTripDetail = { tid -> push(AppSubRoute.TripDetail(tid)) }
                    )
                    is AppSubRoute.TripDetail -> TripTrackDetailScreen(
                        viewModel = insightsVm,
                        tripId = route.tripId
                    )
                    AppSubRoute.SwapsList -> SwapsListScreen(
                        viewModel = insightsVm,
                        onOpenSwapDetail = { sid -> push(AppSubRoute.SwapDetail(sid)) }
                    )
                    is AppSubRoute.SwapDetail -> SwapDetailScreen(
                        viewModel = insightsVm,
                        swapId = route.swapId
                    )
                    AppSubRoute.NearbyStations -> NearbyStationsScreen(
                        viewModel = stationVm,
                        onSelectStation = { id ->
                            stationVm.selectStation(id)
                            pop()
                        },
                        onSendToVehicle = { name, lat, lon ->
                            routeVm.prefillDestination(name, lat, lon)
                            pop()
                            push(AppSubRoute.RouteSend)
                        }
                    )
                    AppSubRoute.Login -> LoginScreen(
                        viewModel = loginVm,
                        onClose = { pop() },
                        onOpenSettings = {
                            backStackKeys = emptyList()
                            push(AppSubRoute.Settings)
                        },
                        onUseEmbedded = { loginVm.useEmbeddedMode() },
                        onSelectMode = { mode -> loginVm.setMode(mode) }
                    )
                    AppSubRoute.Settings -> SettingsScreen(
                        viewModel = settingsVm,
                        onOpenLogin = {
                            loginVm.reset()
                            push(AppSubRoute.Login)
                        }
                    )
                    AppSubRoute.RouteSend -> RouteSendScreen(
                        viewModel = routeVm,
                        onOpenSettings = { push(AppSubRoute.Settings) }
                    )
                    null -> when (activeTab) {
                        TopTab.entries[0] -> VehicleScreen(
                            viewModel = vehicleVm,
                            onOpenSettings = { push(AppSubRoute.Settings) },
                            onOpenLogin = { push(AppSubRoute.Login) },
                            onOpenControlSheet = { showControlSheet = true },
                            onOpenChargingCurve = { push(AppSubRoute.ChargingCurve(null)) },
                            onOpenTrips = { push(AppSubRoute.TripsList) },
                            onOpenSwaps = { push(AppSubRoute.SwapsList) },
                            onOpenRouteSend = { push(AppSubRoute.RouteSend) },
                            garageOpen = garageOpen,
                            onOpenGarage = { vehicleVm.setGarageOpen(true); garageOpen = true }
                        )
                        TopTab.entries[1] -> StationScreen(
                            viewModel = stationVm,
                            onOpenSettings = { push(AppSubRoute.Settings) },
                            onOpenNearbyStations = { push(AppSubRoute.NearbyStations) },
                            openPickerSignal = stationPickerSignal
                        )
                        else -> InsightsScreen(
                            viewModel = insightsVm,
                            onOpenSettings = { push(AppSubRoute.Settings) },
                            onOpenChargingList = { push(AppSubRoute.ChargingList) },
                            onOpenTripsList = { push(AppSubRoute.TripsList) },
                            onOpenSwapsList = { push(AppSubRoute.SwapsList) }
                        )
                    }
                }
            }

            GlassTopBar(
                title = currentSubRoute?.headerTitle ?: activeTab.title,
                modifier = Modifier
                    .statusBarsPadding()
                    .zIndex(2f),
                onBack = if (currentSubRoute != null) ({ pop() }) else null,
                backLabel = when (currentSubRoute) {
                    AppSubRoute.Settings -> "关闭"
                    AppSubRoute.Login -> if (loginUiState.outcome != null) "完成" else "稍后"
                    else -> null
                },
                actions = if (currentSubRoute == null) {
                    {
                        if (activeTab == TopTab.entries[1]) {
                            GlassTopAction(
                                icon = Icons.Outlined.MoreHoriz,
                                contentDescription = "站点操作",
                                onClick = { showStationMenu = true }
                            )
                        } else {
                            GlassTopAction(
                                icon = Icons.Outlined.Settings,
                                contentDescription = "设置",
                                onClick = { push(AppSubRoute.Settings) }
                            )
                            GlassTopAction(
                                icon = Icons.Outlined.Refresh,
                                contentDescription = "刷新",
                                onClick = refreshCurrent
                            )
                        }
                    }
                } else null
            )

            if (currentSubRoute == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    GlassTabBar(
                        tabs = TopTab.entries.map { GlassTab(it.label, it.icon) },
                        selectedIndex = selectedTabIndex,
                        onSelected = { selectedTabIndex = it },
                        style = prefs.bottomNavStyle
                    )
                }
            }
            InAppToastHost(modifier = Modifier.matchParentSize())
        }

        if (showStationMenu) {
            GlassBottomSheet(onDismissRequest = { showStationMenu = false }) {
                StationActionsSheet(
                    onNearest = {
                        showStationMenu = false
                        stationVm.switchToNearest()
                    },
                    onNearby = {
                        showStationMenu = false
                        push(AppSubRoute.NearbyStations)
                    },
                    onSearch = {
                        showStationMenu = false
                        stationPickerSignal += 1
                    },
                    onSettings = {
                        showStationMenu = false
                        push(AppSubRoute.Settings)
                    }
                )
            }
        }

        if (showControlSheet) {
            GlassBottomSheet(onDismissRequest = { showControlSheet = false }) {
                VehicleControlSheetContent(
                    state = vehicleUiState,
                    onExecuteAction = { action, mirrors, temp, recirc ->
                        vehicleVm.executeAction(action, mirrors, temp, recirc)
                    },
                    onClose = { showControlSheet = false },
                    onClearFeedback = vehicleVm::clearFeedback,
                    onOpenRemoteVideo = directConfig
                        ?.takeIf { vehicleUiState.backendMode != com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE }
                        ?.let { cfg ->
                            {
                                com.shuto.happyvalley.niopowerswapassist.feature.vehicle.remote.RemoteVideoActivity.start(context, cfg)
                            }
                        }
                )
            }
        }
        if (garageOpen) {
            GarageFullscreen(
                dash = vehicleUiState.dashboard,
                config = directConfig,
                onSaveCustom = { optionsJson, locked -> vehicleVm.saveGarageCustomization(optionsJson, locked) },
                onClose = { vehicleVm.setGarageOpen(false); garageOpen = false }
            )
        }

        pinPrompt?.let { prompt ->
            ControlPinDialog(
                validating = prompt.validating,
                errorMessage = prompt.errorMessage,
                onDismiss = vehicleVm::dismissControlPinPrompt,
                onConfirm = vehicleVm::submitControlPin
            )
        }
    }
}


@Composable
private fun StationActionsSheet(
    onNearest: () -> Unit,
    onNearby: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "换电站操作",
            color = com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors.current.textPrimary,
            style = androidx.compose.material3.MaterialTheme.typography.titleMedium
        )
        GlassButton(text = "离车最近", onClick = onNearest, modifier = Modifier.fillMaxWidth(), leadingIcon = Icons.Outlined.NearMe)
        GlassButton(text = "附近换电站", onClick = onNearby, modifier = Modifier.fillMaxWidth(), leadingIcon = Icons.Outlined.LocationOn)
        GlassButton(text = "搜索换电站", onClick = onSearch, modifier = Modifier.fillMaxWidth(), leadingIcon = Icons.Outlined.Search)
        GlassButton(text = "服务与账号", onClick = onSettings, modifier = Modifier.fillMaxWidth(), tone = GlassButtonTone.Secondary, leadingIcon = Icons.Outlined.Settings)
    }
}
