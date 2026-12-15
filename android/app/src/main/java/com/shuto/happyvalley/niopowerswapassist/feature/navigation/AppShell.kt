package com.shuto.happyvalley.niopowerswapassist.feature.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.EvStation
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioAssistTheme
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.StyleQuickTogglePill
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
import com.shuto.happyvalley.niopowerswapassist.feature.route.RouteSendScreen
import com.shuto.happyvalley.niopowerswapassist.feature.route.RouteViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.settings.SettingsScreen
import com.shuto.happyvalley.niopowerswapassist.feature.settings.SettingsViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.station.StationScreen
import com.shuto.happyvalley.niopowerswapassist.feature.station.StationViewModel
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.VehicleControlSheetContent
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.VehicleScreen
import com.shuto.happyvalley.niopowerswapassist.feature.vehicle.VehicleViewModel
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch

private enum class TopTab(val label: String, val title: String, val icon: ImageVector) {
    VEHICLE("车辆", "我的爱车", Icons.Outlined.DirectionsCar),
    STATION("换电站", "换电站", Icons.Outlined.EvStation),
    INSIGHTS("数据", "补能洞察", Icons.Outlined.Analytics),
    SETTINGS("设置", "设置与账号", Icons.Outlined.Settings)
}

private sealed interface AppSubRoute {
    val headerTitle: String

    data object ChargingList : AppSubRoute {
        override val headerTitle: String = "充电记录"
    }

    data class ChargingCurve(val sessionId: String?) : AppSubRoute {
        override val headerTitle: String = if (sessionId == null) "实时充电曲线" else "充电详情曲线"
    }

    data object TripsList : AppSubRoute {
        override val headerTitle: String = "全部行程"
    }

    data class TripDetail(val tripId: String) : AppSubRoute {
        override val headerTitle: String = "行程轨迹与明细"
    }

    data object SwapsList : AppSubRoute {
        override val headerTitle: String = "换电记录"
    }

    data class SwapDetail(val swapId: String) : AppSubRoute {
        override val headerTitle: String = "换电账单详情"
    }

    data object RouteSend : AppSubRoute {
        override val headerTitle: String = "规划并发送路线"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NioAssistRoot(container: AppContainer) {
    val prefs by container.configStore.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val scope = rememberCoroutineScope()

    val vehicleVm: VehicleViewModel = viewModel(factory = VehicleViewModel.Factory(container.repository))
    val stationVm: StationViewModel = viewModel(factory = StationViewModel.Factory(container.repository))
    val insightsVm: InsightsViewModel = viewModel(factory = InsightsViewModel.Factory(container.repository))
    val routeVm: RouteViewModel = viewModel(factory = RouteViewModel.Factory(container.repository))
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(container.repository))

    var showControlSheet by remember { mutableStateOf(false) }

    NioAssistTheme(
        designStyle = prefs.designStyle,
        themeMode = prefs.themeMode
    ) {
        val tokens = LocalNioTokens.current
        if (showControlSheet) {
            val vehicleUiState by vehicleVm.uiState.collectAsStateWithLifecycle()
            ModalBottomSheet(onDismissRequest = { showControlSheet = false }) {
                VehicleControlSheetContent(
                    state = vehicleUiState,
                    onExecuteAction = { action, mirrors, temp, recirc ->
                        vehicleVm.executeAction(action, mirrors, temp, recirc)
                    }
                )
            }
        }
        var selectedTabIndex by rememberSaveable { mutableIntStateOf(0) }
        val activeTab = TopTab.entries[selectedTabIndex]
        val backStack = remember { mutableStateListOf<AppSubRoute>() }
        val currentSubRoute = backStack.lastOrNull()

        BackHandler(enabled = currentSubRoute != null) {
            if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
        }

        Scaffold(
            containerColor = tokens.canvas,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        if (currentSubRoute != null) {
                            IconButton(onClick = {
                                if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
                            }) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                            }
                        }
                    },
                    title = {
                        Text(
                            text = currentSubRoute?.headerTitle ?: activeTab.title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    },
                    actions = {
                        Row(
                            modifier = Modifier.padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StyleQuickTogglePill(
                                currentStyle = prefs.designStyle,
                                onToggle = { scope.launch { container.configStore.toggleDesignStyle() } }
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = tokens.canvas,
                        titleContentColor = tokens.textPrimary
                    )
                )
            },
            bottomBar = {
                if (currentSubRoute == null) {
                    NavigationBar(containerColor = tokens.navContainer) {
                        TopTab.entries.forEachIndexed { index, tab ->
                            val selected = index == selectedTabIndex
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTabIndex = index },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = tokens.blue,
                                    selectedTextColor = tokens.blue,
                                    indicatorColor = tokens.navIndicator,
                                    unselectedIconColor = tokens.textSecondary,
                                    unselectedTextColor = tokens.textSecondary
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) {
                when (val route = currentSubRoute) {
                    AppSubRoute.ChargingList -> ChargingListScreen(
                        viewModel = insightsVm,
                        onOpenCurrentCurve = { backStack.add(AppSubRoute.ChargingCurve(null)) },
                        onOpenSessionCurve = { sid -> backStack.add(AppSubRoute.ChargingCurve(sid)) }
                    )
                    is AppSubRoute.ChargingCurve -> ChargingCurveScreen(
                        viewModel = insightsVm,
                        sessionId = route.sessionId
                    )
                    AppSubRoute.TripsList -> TripsListScreen(
                        viewModel = insightsVm,
                        onOpenTripDetail = { tid -> backStack.add(AppSubRoute.TripDetail(tid)) }
                    )
                    is AppSubRoute.TripDetail -> TripTrackDetailScreen(
                        viewModel = insightsVm,
                        tripId = route.tripId
                    )
                    AppSubRoute.SwapsList -> SwapsListScreen(
                        viewModel = insightsVm,
                        onOpenSwapDetail = { sid -> backStack.add(AppSubRoute.SwapDetail(sid)) }
                    )
                    is AppSubRoute.SwapDetail -> SwapDetailScreen(
                        viewModel = insightsVm,
                        swapId = route.swapId
                    )
                    AppSubRoute.RouteSend -> RouteSendScreen(
                        viewModel = routeVm,
                        onOpenSettings = {
                            backStack.clear()
                            selectedTabIndex = TopTab.SETTINGS.ordinal
                        }
                    )
                    null -> when (activeTab) {
                        TopTab.VEHICLE -> VehicleScreen(
                            viewModel = vehicleVm,
                            onOpenSettings = { selectedTabIndex = TopTab.SETTINGS.ordinal },
                            onOpenControlSheet = { showControlSheet = true },
                            onOpenChargingCurve = { backStack.add(AppSubRoute.ChargingCurve(null)) },
                            onOpenTrips = { backStack.add(AppSubRoute.TripsList) },
                            onOpenSwaps = { backStack.add(AppSubRoute.SwapsList) },
                            onOpenRouteSend = { backStack.add(AppSubRoute.RouteSend) }
                        )
                        TopTab.STATION -> StationScreen(
                            viewModel = stationVm,
                            onOpenSettings = { selectedTabIndex = TopTab.SETTINGS.ordinal }
                        )
                        TopTab.INSIGHTS -> InsightsScreen(
                            viewModel = insightsVm,
                            onOpenSettings = { selectedTabIndex = TopTab.SETTINGS.ordinal },
                            onOpenChargingList = { backStack.add(AppSubRoute.ChargingList) },
                            onOpenTripsList = { backStack.add(AppSubRoute.TripsList) },
                            onOpenSwapsList = { backStack.add(AppSubRoute.SwapsList) }
                        )
                        TopTab.SETTINGS -> SettingsScreen(viewModel = settingsVm)
                    }
                }
            }
        }
    }
}
