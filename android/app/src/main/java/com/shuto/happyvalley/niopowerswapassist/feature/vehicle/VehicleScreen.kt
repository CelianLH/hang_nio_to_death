package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToast
import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.Density
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.AirlineSeatReclineNormal
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.ElectricBolt
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.R
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ClassicPalette
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.HoldToExecuteBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.IconHoldProgressRing
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LivePulseDot
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassConfirmDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDivider
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassIconButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassPullToRefreshBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSwitch
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.ExternalNavigation
import com.shuto.happyvalley.niopowerswapassist.core.domain.LatLon
import com.shuto.happyvalley.niopowerswapassist.core.domain.RangeDisplayMode
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityBridge
import com.shuto.happyvalley.niopowerswapassist.core.unity.UnityCardView
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehiclePathSegment
import com.shuto.happyvalley.niopowerswapassist.core.map.MapPin
import com.shuto.happyvalley.niopowerswapassist.core.map.MapTrackPolyline
import com.shuto.happyvalley.niopowerswapassist.core.map.PlatformMapProvider
import com.shuto.happyvalley.niopowerswapassist.core.network.ActiveServiceOrder
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
private class RetainingMapCacheWindow : LazyLayoutCacheWindow {
    var retain by mutableStateOf(false)

    override fun Density.calculateAheadWindow(viewport: Int): Int =
        if (retain) 4000.dp.roundToPx() else 0

    override fun Density.calculateBehindWindow(viewport: Int): Int =
        if (retain) 4000.dp.roundToPx() else 0
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun VehicleScreen(
    viewModel: VehicleViewModel,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit,
    onOpenControlSheet: (() -> Unit)? = null,
    onOpenChargingCurve: (() -> Unit)? = null,
    onOpenTrips: (() -> Unit)? = null,
    onOpenSwaps: (() -> Unit)? = null,
    onOpenRouteSend: (() -> Unit)? = null,
    garageOpen: Boolean = false,
    onOpenGarage: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val context = LocalContext.current

    var pendingConfirmAction by remember { mutableStateOf<VehicleControlAction?>(null) }
    var showSpecialDetail by remember { mutableStateOf(false) }
    var orderDetail by remember { mutableStateOf<ActiveServiceOrder?>(null) }
    val useEstimatedRange = state.rangeDisplayMode == RangeDisplayMode.ESTIMATED
    var use3d by rememberSaveable { mutableStateOf(UnityBridge.isUnityRuntimeAvailable) }
    val canUse3d = state.backendMode != com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE &&
        state.isConfigured && UnityBridge.isUnityRuntimeAvailable

    // The native converter still misses SkinnedMesh body parts; keep the
    // official 2D render visible until the full mesh set is attached.
    val experimental3dEnabled = false
    // Entering the vehicle tab always refreshes immediately when credentials
    // are present. Cached data remains visible while this request runs.
    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) viewModel.refresh()
    }
    LaunchedEffect(state.isConfigured, state.dashboard?.vehicleId) {
        if (canUse3d) {
            viewModel.prepareUnity3dEmbedded(context)
        }
    }

    LaunchedEffect(state.isConfigured, state.dashboard?.vehicleId, experimental3dEnabled) {
        if (experimental3dEnabled && state.isConfigured && state.dashboard != null &&
            state.vehicle3dBytes == null && !state.vehicle3dLoading && state.vehicle3dError == null
        ) {
            viewModel.loadVehicle3d()
        }
    }

    if (!state.isConfigured) {
        VehicleOnboarding(
            mode = state.backendMode,
            onOpenSettings = onOpenSettings,
            onOpenLogin = onOpenLogin
        )
        return
    }

    pendingConfirmAction?.let { action ->
        GlassConfirmDialog(
            title = action.title,
            message = if (action.isHighRisk) {
                "高风险操作：即将向实车发送「${action.title}」指令。指令仅发送一次，请确认车辆处于安全环境。"
            } else {
                "即将向实车发送「${action.title}」指令。提交后请以车辆实际状态为准。"
            },
            confirmText = "确认发送",
            onConfirm = {
                pendingConfirmAction = null
                viewModel.executeAction(action)
            },
            onDismissRequest = { pendingConfirmAction = null },
            destructive = action.isHighRisk
        )
    }

    orderDetail?.let { order ->
        GlassDialog(
            onDismissRequest = { orderDetail = null },
            title = order.stationName ?: "换电服务订单",
            subtitle = order.orderStatusName ?: order.orderType,
            confirmText = "知道了",
            onConfirm = { orderDetail = null },
            dismissText = null
        ) {
            NioMetricRow("订单号", order.orderNo)
            order.queueNumber?.let { NioMetricRow("换电号", "$it 号") }
            order.vehiclesAhead?.let { NioMetricRow("前方排队", "$it 辆", tokens.amber) }
            order.estimatedWaitMinutes?.let { NioMetricRow("预计等待", "$it 分钟") }
            order.queueStatusText?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
            order.targetBatteryCapLevel?.let { NioMetricRow("目标电池档位", "$it kWh") }
            Spacer(Modifier.height(8.dp))
            Text(
                "等待时间按当前前车数 × 约 5 分钟估算，请以现场排队为准。",
                color = colors.textTertiary,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }

    if (showSpecialDetail) {
        val dash = state.dashboard
        if (dash != null) {
            SpecialStatusDialog(dash = dash, onDismiss = { showSpecialDetail = false })
        }
    }

    GlassPullToRefreshBox(
        isRefreshing = state.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize()
    ) {
        val nowMs by produceState(initialValue = System.currentTimeMillis()) {
            while (true) {
                delay(60_000)
                value = System.currentTimeMillis()
            }
        }
        val stale = state.lastSyncAtMs?.let { nowMs - it > 5 * 60_000L } == true
        val mapCacheWindow = remember { RetainingMapCacheWindow() }
        val listState = rememberLazyListState(cacheWindow = mapCacheWindow)
        LaunchedEffect(listState) {
            snapshotFlow {
                listState.layoutInfo.visibleItemsInfo.any { it.key == "map" }
            }.distinctUntilChanged().collect { visible ->
                if (visible) mapCacheWindow.retain = true
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().clipToBounds(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (stale) {
                item(key = "stale") {
                    NoticeCard(
                        text = "正在显示上次同步的数据" + (state.lastSyncAtMs?.let {
                            " · " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
                        } ?: "") + "，后台正在刷新。",
                        tint = colors.amber,
                        icon = Icons.Outlined.CloudOff,
                        onDismiss = {}
                    )
                }
            }
            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NoticeCard(
                        text = state.errorMessage.orEmpty(),
                        tint = colors.red,
                        icon = Icons.Outlined.ErrorOutline,
                        onDismiss = viewModel::clearFeedback
                    )
                }
            }
            if (!state.actionFeedback.isNullOrBlank()) {
                item(key = "feedback") {
                    NoticeCard(
                        text = state.actionFeedback.orEmpty(),
                        tint = colors.green,
                        icon = Icons.Outlined.CheckCircle,
                        onDismiss = viewModel::clearFeedback
                    )
                }
            }

            val dash = state.dashboard
            if (dash == null) {
                item(key = "empty_dash") {
                    NioCard {
                        NioSectionHeader(
                            title = "等待首次车辆数据",
                            subtitle = "请先完成账号登录，并同步一次车辆数据"
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlassButton(
                                text = "刷新状态",
                                onClick = viewModel::refresh,
                                modifier = Modifier.weight(1f),
                                tone = GlassButtonTone.Primary
                            )
                            GlassButton(
                                text = "账号与数据源",
                                onClick = onOpenSettings,
                                modifier = Modifier.weight(1f),
                                leadingIcon = Icons.Outlined.Settings
                            )
                        }
                    }
                }
                return@LazyColumn
            }

            item(key = "hero") {
                VehicleHeroCard(
                    dash = dash,
                    imageBytes = state.vehicleImageBytes,
                    glbBytes = if (experimental3dEnabled) state.vehicle3dBytes else null,
                    show3DEntry = experimental3dEnabled,
                    is3DLoading = state.vehicle3dLoading,
                    onLoad3D = { viewModel.loadVehicle3d() },
                    canToggleLock = state.isControlConfigured && !state.isActionInFlight &&
                        (dash.lockStatusCode == 0 || dash.lockStatusCode == 1),
                    onLockPillClick = {
                        if (dash.lockStatusCode == 1) {
                            pendingConfirmAction = VehicleControlAction.UNLOCK_DOORS
                        } else {
                            pendingConfirmAction = VehicleControlAction.LOCK
                        }
                    },
                    onOpenUnity3d = { viewModel.launchUnity3d(context, dash) },
                    onSpecialStatusClick = { showSpecialDetail = true },
                    unity3dPrepared = state.unity3dPrepared,
                    use3d = use3d && canUse3d,
                    onToggle3d = { if (canUse3d) use3d = !use3d },
                    onSyncLive3d = { current -> viewModel.syncUnityDefault(context, current) },
                    garageOpen = garageOpen,
                    onOpenGarage = onOpenGarage
                )
            }

            item(key = "metrics") {
                VehicleMetricsCard(
                    dash = dash,
                    useEstimatedRange = useEstimatedRange,
                    onToggleRange = {
                        viewModel.setRangeDisplayMode(
                            if (useEstimatedRange) RangeDisplayMode.STANDARD else RangeDisplayMode.ESTIMATED
                        )
                    },
                    enabled = state.isControlConfigured && !state.isActionInFlight,
                    onConfirm = { pendingConfirmAction = it },
                    onDirect = { viewModel.executeAction(it) },
                    onMore = { onOpenControlSheet?.invoke() },
                    onLocation = {
                        dash.location?.let { coord ->
                            ExternalNavigation.openExternalMap(
                                context = context,
                                latitude = coord.latitude,
                                longitude = coord.longitude,
                                label = dash.title
                            )
                        }
                    }
                )
            }

            if (state.activeOrders.isNotEmpty()) {
                items(state.activeOrders.size, key = { index -> "order-${state.activeOrders[index].orderNo}" }) { index ->
                    ActiveOrderCard(
                        order = state.activeOrders[index],
                        reminderEnabled = state.swapReminderEnabled,
                        onToggleReminder = viewModel::setSwapReminderEnabled,
                        onClick = { orderDetail = state.activeOrders[index] }
                    )
                }
            }

            if (dash.isCharging || (dash.chargingPowerKw ?: 0.0) > 0.1) {
                item(key = "charging") {
                    ChargingCard(
                        dash = dash,
                        onClick = { onOpenChargingCurve?.invoke() }
                    )
                }
            }

            item(key = "climate") {
                ClimateCard(
                    dash = dash,
                    enabled = state.isControlConfigured && !state.isActionInFlight,
                    onTap = {
                        if (onOpenControlSheet != null) onOpenControlSheet()
                        else pendingConfirmAction = VehicleControlAction.AC_ON
                    },
                    onHoldComplete = {
                        viewModel.executeAction(VehicleControlAction.AC_ON, temperatureCelsius = 22.0)
                    },
                    isActionInFlight = state.isActionInFlight
                )
            }

            item(key = "map") {
                VehicleMapCard(
                    dash = dash,
                    segments = state.recentPathSegments,
                    onOpenRouteSend = { onOpenRouteSend?.invoke() }
                )
            }

            item(key = "shortcuts") {
                ShortcutCard(
                    onOpenTrips = onOpenTrips,
                    onOpenCharging = onOpenChargingCurve,
                    onOpenSwaps = onOpenSwaps,
                    onOpenRouteSend = onOpenRouteSend,
                    sseStatus = state.sseStatus.takeIf { state.backendMode == com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE }
                )
            }

            item(key = "footer") {
                Text(
                    text = "远程车控与路线发送均需要你确认，提交后请以车辆实际状态为准。",
                    color = colors.textTertiary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun VehicleOnboarding(
    mode: com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode,
    onOpenSettings: () -> Unit,
    onOpenLogin: () -> Unit
) {
    val colors = LocalGlassColors.current
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 36.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Storage,
                contentDescription = null,
                tint = colors.textSecondary.copy(alpha = 0.55f),
                modifier = Modifier.size(58.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = when (mode) {
                    com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.EMBEDDED -> "登录 NIO 账号"
                    com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.MANUAL -> "填写 NIO 云端凭据"
                    com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE -> "连接自托管服务"
                },
                color = colors.textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when (mode) {
                    com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.EMBEDDED ->
                        "在本机登录 NIO 账号，登录信息加密保存在本机。"
                    com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.MANUAL ->
                        "使用已保存的 NIO 访问凭据读取车辆状态。"
                    com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE ->
                        "由你部署的服务同步车辆数据，本机只读取车辆状态。"
                },
                color = colors.textSecondary,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(18.dp))
            if (mode == com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.EMBEDDED) {
                GlassButton(
                    text = "使用 NIO 短信登录",
                    onClick = onOpenLogin,
                    modifier = Modifier.widthIn(min = 190.dp),
                    tone = GlassButtonTone.Primary,
                    height = 44.dp
                )
                Spacer(Modifier.height(8.dp))
                GlassButton(
                    text = "手动凭据",
                    onClick = onOpenSettings,
                    modifier = Modifier.widthIn(min = 190.dp),
                    tone = GlassButtonTone.Secondary,
                    height = 40.dp
                )
            } else {
                GlassButton(
                    text = if (mode == com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.MANUAL) "填写凭据" else "配置自托管服务",
                    onClick = onOpenSettings,
                    modifier = Modifier.widthIn(min = 180.dp),
                    tone = GlassButtonTone.Primary,
                    height = 44.dp
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleHeroCard(
    dash: VehicleDashboardUi,
    imageBytes: ByteArray?,
    glbBytes: ByteArray?,
    show3DEntry: Boolean,
    is3DLoading: Boolean,
    onLoad3D: () -> Unit,
    onOpenUnity3d: () -> Unit,
    canToggleLock: Boolean,
    onLockPillClick: () -> Unit,
    onSpecialStatusClick: () -> Unit,
    unity3dPrepared: Boolean = false,
    use3d: Boolean = true,
    onToggle3d: () -> Unit = {},
    onSyncLive3d: (VehicleDashboardUi) -> Unit = {},
    garageOpen: Boolean = false,
    onOpenGarage: () -> Unit = {}
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val statusTint = when {
        dash.isSvtActive -> tokens.red
        dash.isRepairing -> tokens.amber
        (dash.fotaStatusCode ?: 0) > 0 -> tokens.violet
        dash.isSwapping -> tokens.amber
        dash.isCharging -> tokens.green
        dash.isDriving -> tokens.blue
        dash.isConnected -> tokens.green
        else -> tokens.textSecondary
    }
    val bitmap = produceState<ImageBitmap?>(initialValue = null, key1 = imageBytes) {
        value = withContext(Dispatchers.Default) {
            imageBytes?.takeIf { it.isNotEmpty() }?.let {
                runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull()
            }
        }
    }.value

    val sceneReady by produceState(
        initialValue = UnityBridge.isUnitySceneReady(),
        key1 = unity3dPrepared,
        key2 = use3d
    ) {
        if (use3d && unity3dPrepared) {
            while (!UnityBridge.isUnitySceneReady()) {
                value = false
                delay(60L)
            }
            value = true
        } else {
            value = UnityBridge.isUnitySceneReady()
        }
    }

    // Default 3D mode follows the official live dashboard state. The full
    // garage has its own editor state, so never push live state over it.
    LaunchedEffect(sceneReady, use3d, garageOpen, dash) {
        if (sceneReady && use3d && !garageOpen) {
            delay(250L)
            onSyncLive3d(dash)
        }
    }

    NioCard(
        cornerRadius = 28.dp,
        backgroundColor = if (unity3dPrepared) Color.Transparent else statusTint.copy(alpha = 0.07f),
        contentPadding = PaddingValues(0.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(330.dp)
        ) {
            if (use3d && !garageOpen && UnityBridge.isUnityRuntimeAvailable) {
                if (unity3dPrepared && UnityBridge.isUnityRuntimeAvailable && sceneReady) {
                    AndroidView(
                        factory = { context -> UnityCardView(context) },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Never show the 2D image as a placeholder in 3D mode.
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "3D 加载中…",
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            } else if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = dash.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxSize(0.70f)
                        .padding(4.dp)
                )
            } else {
                Image(
                    painter = androidx.compose.ui.res.painterResource(R.drawable.et5t_side_transparent),
                    contentDescription = dash.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxSize(0.70f)
                        .padding(2.dp)
                )
            }

            // A light top scrim keeps the title/status readable over the sky.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(150.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colors.cardSurface.copy(alpha = 0.86f),
                                colors.cardSurface.copy(alpha = 0.55f),
                                Color.Transparent
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = dash.title,
                        color = tokens.textPrimary,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (dash.lockStatusCode != null) {
                        val locked = dash.lockStatusCode == 1
                        NioStatusPill(
                            text = dash.lockStatusLabel,
                            tint = if (locked) tokens.green else tokens.amber,
                            icon = if (locked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                            onClick = if (canToggleLock) onLockPillClick else null
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LivePulseDot(
                        color = statusTint,
                        size = 7.dp,
                        isPulsing = dash.hasActiveSpecialStatus || dash.isDriving || dash.isCharging
                    )
                    Text(
                        text = dash.primaryStatusLabel,
                        color = statusTint,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clickable(
                            enabled = dash.hasActiveSpecialStatus,
                            onClick = onSpecialStatusClick
                        )
                    )
                    dash.colorLabel?.takeIf { it.isNotBlank() }?.let {
                        Text("· $it", color = tokens.textTertiary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            TirePressureIndicator(
                dash = dash,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (use3d) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(colors.cardSurface.copy(alpha = 0.90f))
                            .clickable(onClick = onOpenGarage)
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "全屏",
                            color = tokens.textPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(colors.cardSurface.copy(alpha = 0.90f))
                        .clickable(onClick = onToggle3d)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = if (use3d) "3D" else "2D",
                        color = tokens.textPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleMetricsCard(
    dash: VehicleDashboardUi,
    useEstimatedRange: Boolean,
    onToggleRange: () -> Unit,
    enabled: Boolean,
    onConfirm: (VehicleControlAction) -> Unit,
    onDirect: (VehicleControlAction) -> Unit,
    onMore: () -> Unit,
    onLocation: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val batteryTint = ClassicPalette.batteryTint(dash.socPercent, tokens)
    val standard = dash.remainingRangeKm
    val actual = dash.remainingActualRangeKm
    val hasBoth = standard != null && actual != null
    val displayRange = if (useEstimatedRange) actual ?: standard else standard ?: actual
    val displayLabel = if (useEstimatedRange && actual != null) "预计可行驶" else "标准续航"
    val lockAction = if (dash.lockStatusCode == 1) VehicleControlAction.UNLOCK_DOORS else VehicleControlAction.LOCK

    NioCard(
        cornerRadius = 28.dp,
        contentPadding = PaddingValues(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = hasBoth, onClick = onToggleRange)
                    .padding(2.dp)
            ) {
                AnimatedContent(
                    targetState = displayRange?.roundToInt(),
                    transitionSpec = {
                        (slideInVertically(tween(300)) { it } + fadeIn(tween(240))) togetherWith
                            (slideOutVertically(tween(300)) { -it } + fadeOut(tween(180)))
                    },
                    label = "rangeBigNumber",
                    modifier = Modifier.clipToBounds()
                ) { number ->
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = number?.toString() ?: "—",
                            color = tokens.textPrimary,
                            fontSize = 46.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1.6).sp
                        )
                        Text(
                            text = " km",
                            color = tokens.textSecondary,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(bottom = 9.dp)
                        )
                    }
                }
                AnimatedContent(
                    targetState = displayLabel,
                    transitionSpec = {
                        (slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(200))) togetherWith
                            (slideOutVertically(tween(240)) { -it / 2 } + fadeOut(tween(160)))
                    },
                    label = "rangeLabel"
                ) { label ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, color = tokens.textSecondary, style = MaterialTheme.typography.labelMedium)
                        if (hasBoth) {
                            Icon(
                                Icons.Outlined.SwapVert,
                                contentDescription = "切换续航显示",
                                tint = tokens.blue,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
                Text(
                    text = if (useEstimatedRange) {
                        "标准续航 ${standard?.roundToInt() ?: "—"} km"
                    } else {
                        "预计可行驶 ${actual?.roundToInt() ?: "—"} km"
                    },
                    color = tokens.textTertiary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BatteryGlyph(soc = dash.socPercent, tint = batteryTint)
                    Text(
                        text = dash.socPercent?.let { "${it.roundToInt()}%" } ?: "—",
                        color = batteryTint,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                }
                Text("剩余电量", color = tokens.textSecondary, style = MaterialTheme.typography.labelMedium)
            }
        }

        Spacer(Modifier.height(12.dp))
        BatterySegmentBar(soc = dash.socPercent, limit = dash.chargeLimitPercent, tint = batteryTint)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = dash.chargeLimitPercent?.let { "充电上限 ${it.roundToInt()}%" } ?: "充电上限未设置",
                color = tokens.textTertiary,
                style = MaterialTheme.typography.labelSmall
            )
            Text(
                text = dash.mileageKm?.let { "总里程 ${String.format(Locale.US, "%.0f", it)} km" } ?: "总里程 —",
                color = tokens.textTertiary,
                style = MaterialTheme.typography.labelSmall
            )
        }

        Spacer(Modifier.height(16.dp))
        GlassDivider()
        Spacer(Modifier.height(16.dp))

        val driving = dash.isDriving
        val anyWindowOpen = dash.windowFrontLeftOpen || dash.windowFrontRightOpen ||
            dash.windowRearLeftOpen || dash.windowRearRightOpen
        val windowAction = if (anyWindowOpen) VehicleControlAction.WINDOW_CLOSE else VehicleControlAction.WINDOW_VENT
        val trunkAction = if (dash.tailgateOpen) VehicleControlAction.TRUNK_CLOSE else VehicleControlAction.TRUNK_OPEN
        val acAction = if (dash.isAcOn) VehicleControlAction.AC_OFF else VehicleControlAction.AC_ON
        val flashAction = if (dash.isFindMeOn) VehicleControlAction.FIND_STOP else VehicleControlAction.FIND
        val guardAction = if (dash.isGuardOn) VehicleControlAction.GUARD_OFF else VehicleControlAction.GUARD_ON
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = 4,
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuickCircle(
                icon = if (dash.lockStatusCode == 1) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                label = if (dash.lockStatusCode == 1) "解锁" else "落锁",
                tint = tokens.red,
                enabled = enabled,
                blocked = driving && dash.lockStatusCode == 1,
                allowHold = false,
                onTap = { onConfirm(lockAction) },
                onHold = {}
            )
            QuickCircle(
                icon = Icons.Outlined.AirlineSeatReclineNormal,
                label = windowAction.title,
                tint = tokens.blue,
                enabled = enabled,
                blocked = driving,
                allowHold = true,
                onTap = { onConfirm(windowAction) },
                onHold = { onDirect(windowAction) }
            )
            QuickCircle(
                icon = Icons.Outlined.DirectionsCar,
                label = trunkAction.title,
                tint = tokens.amber,
                enabled = enabled,
                blocked = driving,
                allowHold = true,
                onTap = { onConfirm(trunkAction) },
                onHold = { onDirect(trunkAction) }
            )
            QuickCircle(
                icon = Icons.Outlined.Campaign,
                label = if (dash.isFindMeOn) "停止闪灯" else "闪灯鸣笛",
                tint = tokens.amber,
                enabled = enabled,
                blocked = driving,
                allowHold = true,
                onTap = { onConfirm(flashAction) },
                onHold = { onDirect(flashAction) }
            )
            QuickCircle(
                icon = Icons.Outlined.Shield,
                label = if (dash.isGuardOn) "关守卫" else "开守卫",
                tint = tokens.violet,
                enabled = enabled,
                blocked = driving,
                allowHold = true,
                onTap = { onConfirm(guardAction) },
                onHold = { onDirect(guardAction) }
            )
            QuickCircle(
                icon = if (dash.isAcOn) Icons.Outlined.PowerSettingsNew else Icons.Outlined.AcUnit,
                label = if (dash.isAcOn) "关空调" else "开空调",
                tint = tokens.green,
                enabled = enabled,
                allowHold = true,
                onTap = { onConfirm(acAction) },
                onHold = { onDirect(acAction) }
            )
            QuickCircle(
                icon = Icons.Outlined.Navigation,
                label = "位置",
                tint = tokens.blue,
                enabled = dash.location != null,
                allowHold = false,
                onTap = onLocation,
                onHold = {}
            )
            QuickCircle(
                icon = Icons.Outlined.MoreHoriz,
                label = "更多",
                tint = colors.textSecondary,
                enabled = true,
                allowHold = false,
                onTap = onMore,
                onHold = {}
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (!enabled) {
                "完成车控配置后可发送指令"
            } else if (driving) {
                "行驶中：解锁、车窗透气、后备箱、闪灯鸣笛、守卫暂不支持"
            } else {
                "轻点选择 · 长按图标直接执行 · 空调状态按车辆实时回传显示"
            },
            color = tokens.textTertiary,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun QuickCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    allowHold: Boolean,
    blocked: Boolean = false,
    onTap: () -> Unit,
    onHold: () -> Unit
) {
    val colors = LocalGlassColors.current
    val tokens = LocalNioTokens.current
    val visualEnabled = enabled && !blocked
    HoldToExecuteBox(
        modifier = Modifier.width(58.dp),
        holdEnabled = allowHold && enabled && !blocked,
        enabled = enabled,
        onTap = { if (blocked) InAppToast.show("车辆行驶时不可用") else onTap() },
        onLongPressComplete = { if (!blocked) onHold() }
    ) { progress, isHolding ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                IconHoldProgressRing(
                    progress = progress,
                    isVisible = isHolding,
                    color = tint,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (visualEnabled) tint.copy(alpha = 0.11f) else tint.copy(alpha = 0.055f),
                            RoundedCornerShape(18.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = if (visualEnabled) tint else tint.copy(alpha = 0.38f),
                        modifier = Modifier.size(25.dp)
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = label,
                color = if (visualEnabled) tokens.textPrimary else tokens.textSecondary,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun BatteryGlyph(soc: Double?, tint: Color) {
    val fraction = ((soc ?: 0.0) / 100.0).coerceIn(0.0, 1.0).toFloat()
    Box(
        Modifier
            .size(width = 34.dp, height = 17.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .padding(2.dp)
                .fillMaxWidth(fraction)
                .height(13.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(tint)
        )
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(3.dp)
                .height(7.dp)
                .background(tint.copy(alpha = 0.6f), RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
        )
    }
}

@Composable
private fun BatterySegmentBar(soc: Double?, limit: Double?, tint: Color) {
    val colors = LocalGlassColors.current
    val filledCount = ((soc ?: 0.0) / 5.0).roundToInt().coerceIn(0, 20)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        repeat(20) { index ->
            val filled = index < filledCount
            val isLimit = limit != null && (index + 1) == (limit / 5.0).roundToInt().coerceIn(1, 20)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (filled) tint else colors.glassFillStrong)
                    .then(
                        if (isLimit) {
                            Modifier.background(Color.White.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
                        } else Modifier
                    )
            )
        }
    }
}

@Composable
private fun ChargingCard(dash: VehicleDashboardUi, onClick: () -> Unit) {
    val tokens = LocalNioTokens.current
    NioCard(onClick = onClick) {
        NioSectionHeader(
            title = "实时充电进度",
            subtitle = dash.chargeLimitPercent?.let { "充电上限 ${it.roundToInt()}%" } ?: "采集自车辆实时遥测",
            trailing = {
                NioStatusPill(
                    text = "充电中",
                    tint = tokens.green,
                    icon = Icons.Outlined.BatteryChargingFull,
                    pulsing = true
                )
            }
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            MetricMiniColumn("功率", dash.chargingPowerKw?.let { String.format(Locale.US, "%.1f kW", it) } ?: "—", tokens.green)
            MetricMiniColumn("电压", dash.chargingVoltage?.let { String.format(Locale.US, "%.1f V", it) } ?: "—")
            MetricMiniColumn("电流", dash.chargingCurrent?.let { String.format(Locale.US, "%.1f A", it) } ?: "—")
        }
        dash.socPercent?.let { soc ->
            Spacer(Modifier.height(12.dp))
            com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassProgress(
                progress = (soc / 100.0).toFloat(),
                tint = tokens.green
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("查看充电曲线", color = tokens.blue, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Outlined.Timeline, contentDescription = null, tint = tokens.blue, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun ClimateCard(
    dash: VehicleDashboardUi,
    enabled: Boolean,
    onTap: () -> Unit,
    onHoldComplete: () -> Unit,
    isActionInFlight: Boolean
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    HoldToExecuteBox(
        modifier = Modifier.fillMaxWidth(),
        holdEnabled = enabled,
        enabled = enabled,
        onTap = onTap,
        onLongPressComplete = onHoldComplete
    ) { progress, isHolding ->
        NioCard(backgroundColor = colors.climate) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.Thermostat, contentDescription = null, tint = tokens.amber, modifier = Modifier.size(19.dp))
                        Text("座舱温度", color = tokens.amber, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = dash.insideTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—",
                        color = tokens.textPrimary,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1.2).sp
                    )
                    Text(
                        text = "车外 ${dash.outsideTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—"}",
                        color = tokens.textSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                        IconHoldProgressRing(
                            progress = progress,
                            isVisible = isHolding,
                            color = tokens.amber,
                            modifier = Modifier.fillMaxSize(),
                            strokeWidth = 4.dp
                        )
                        Icon(Icons.Outlined.AcUnit, contentDescription = null, tint = tokens.textSecondary, modifier = Modifier.size(28.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when {
                            isActionInFlight -> "指令执行中…"
                            isHolding -> "松手取消 · 直开 22°C"
                            else -> "轻点调温 · 长按直开 22°C"
                        },
                        color = tokens.textTertiary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickControlCard(
    dash: VehicleDashboardUi,
    enabled: Boolean,
    onConfirm: (VehicleControlAction) -> Unit,
    onDirect: (VehicleControlAction) -> Unit,
    onMore: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val lockAction = if (dash.lockStatusCode == 1) VehicleControlAction.UNLOCK_DOORS else VehicleControlAction.LOCK
    val guardAction = if (dash.isGuardOn) VehicleControlAction.GUARD_OFF else VehicleControlAction.GUARD_ON
    val flashAction = if (dash.isFindMeOn) VehicleControlAction.FIND_STOP else VehicleControlAction.FIND
    val driving = dash.isDriving
    NioCard {
        NioSectionHeader(
            title = "车辆控制",
            subtitle = if (enabled) "轻点确认 · 长按图标直接执行" else "完成车控配置后可发送指令",
            trailing = {
                GlassTextButton(text = "更多车控", onClick = onMore)
            }
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickControlTile(
                modifier = Modifier.weight(1f),
                action = lockAction,
                icon = if (dash.lockStatusCode == 1) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                label = if (dash.lockStatusCode == 1) "解锁" else "落锁",
                enabled = enabled,
                blocked = driving && dash.lockStatusCode == 1,
                allowHold = !lockAction.isHighRisk,
                onTap = { onConfirm(lockAction) },
                onHold = { onDirect(lockAction) }
            )
            QuickControlTile(
                modifier = Modifier.weight(1f),
                action = guardAction,
                icon = Icons.Outlined.Shield,
                label = if (dash.isGuardOn) "关闭守卫" else "守卫",
                enabled = enabled,
                blocked = driving,
                allowHold = true,
                onTap = { onConfirm(guardAction) },
                onHold = { onDirect(guardAction) }
            )
            QuickControlTile(
                modifier = Modifier.weight(1f),
                action = flashAction,
                icon = Icons.Outlined.Search,
                label = if (dash.isFindMeOn) "停止闪灯" else "闪灯鸣笛",
                enabled = enabled,
                blocked = driving,
                allowHold = true,
                onTap = { onConfirm(flashAction) },
                onHold = { onDirect(flashAction) }
            )
            QuickControlTile(
                modifier = Modifier.weight(1f),
                action = null,
                icon = Icons.Outlined.Settings,
                label = "更多",
                enabled = true,
                allowHold = false,
                onTap = onMore,
                onHold = {}
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (!enabled) "当前为只读模式。" else if (driving) "行驶中：解锁、闪灯鸣笛、守卫等操作暂不支持。" else "解锁类操作仅支持二次确认；守卫与闪灯鸣笛支持长按直接执行。",
            color = tokens.textTertiary,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun QuickControlTile(
    modifier: Modifier,
    action: VehicleControlAction?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    allowHold: Boolean,
    blocked: Boolean = false,
    onTap: () -> Unit,
    onHold: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val visualEnabled = enabled && !blocked
    HoldToExecuteBox(
        modifier = modifier,
        holdEnabled = allowHold && enabled && !blocked,
        enabled = enabled,
        onTap = { if (blocked) InAppToast.show("车辆行驶时不可用") else onTap() },
        onLongPressComplete = { if (!blocked) onHold() }
    ) { progress, isHolding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(if (visualEnabled) colors.glassFillStrong else colors.glassFill.copy(alpha = 0.05f))
                .padding(vertical = 12.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                IconHoldProgressRing(
                    progress = progress,
                    isVisible = isHolding,
                    color = if (action?.isHighRisk == true) tokens.red else tokens.blue,
                    modifier = Modifier.fillMaxSize()
                )
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (visualEnabled) tokens.textPrimary else tokens.textTertiary,
                    modifier = Modifier.size(21.dp)
                )
            }
            Text(
                text = label,
                color = if (visualEnabled) tokens.textPrimary else tokens.textTertiary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VehicleMapCard(
    dash: VehicleDashboardUi,
    segments: List<VehiclePathSegment>,
    onOpenRouteSend: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val context = LocalContext.current
    val days = remember(segments) {
        segments.mapNotNull { it.points.firstOrNull()?.sampledAt?.let(::dayKey) }.distinct()
    }
    var selectedDay by rememberSaveable(days) { mutableStateOf(days.lastOrNull()) }
    var hiddenSegmentIds by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var showAllSegments by rememberSaveable { mutableStateOf(false) }
    val visibleSegments = remember(segments, selectedDay, hiddenSegmentIds) {
        segments.filter { seg ->
            val day = seg.points.firstOrNull()?.sampledAt?.let(::dayKey)
            day == selectedDay && seg.id !in hiddenSegmentIds
        }
    }
    val palette = remember { listOf(0xFF3D70B8L, 0xFFB86924L, 0xFF7563B0L, 0xFF26855CL) }
    val polylines = remember(visibleSegments) {
        visibleSegments.mapIndexed { index, seg ->
            MapTrackPolyline(
                id = seg.id,
                label = "第 ${index + 1} 段",
                points = seg.points.map { LatLon(it.latitude, it.longitude) },
                colorArgb = palette[index % palette.size]
            )
        }
    }
    val shownSegments = if (showAllSegments) visibleSegments else visibleSegments.take(4)
    NioCard {
        NioSectionHeader(
            title = "位置轨迹",
            subtitle = if (segments.isEmpty()) "车辆定位采样" else "${days.size} 天记录 · ${visibleSegments.size} 段",
            trailing = {
                GlassTextButton(
                    text = "发目的地",
                    onClick = onOpenRouteSend,
                    enabled = dash.location != null
                )
            }
        )
        if (days.size > 1) {
            Spacer(Modifier.height(10.dp))
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(days.size) { index ->
                    val day = days[index]
                    com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassChip(
                        text = day,
                        selected = day == selectedDay,
                        onClick = { selectedDay = day }
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val coord = dash.location
        if (coord != null) {
            PlatformMapProvider.VehicleMapView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(22.dp)),
                center = coord,
                polylines = polylines,
                pins = buildList {
                    add(MapPin("vehicle", dash.title, coord, 0xFF7563B0L))
                    if (visibleSegments.isNotEmpty()) {
                        val first = visibleSegments.first().points.firstOrNull()
                        if (first != null) add(MapPin("start", "起点", LatLon(first.latitude, first.longitude), 0xFF26855CL))
                        val last = visibleSegments.last().points.lastOrNull()
                        if (last != null) add(MapPin("end", "终点", LatLon(last.latitude, last.longitude), 0xFFB86924L))
                    }
                },
                onRecenterClick = null
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.glassFill),
                contentAlignment = Alignment.Center
            ) {
                Text("暂无有效位置", color = tokens.textSecondary, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "${formatDistance(visibleSegments.sumOf { it.distanceKm })}",
                    color = tokens.textPrimary,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text("采样路径距离", color = tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${visibleSegments.size} 段", color = tokens.textSecondary, style = MaterialTheme.typography.labelMedium)
                Text("·", color = tokens.textTertiary)
                Text("${visibleSegments.sumOf { it.points.size }} 点", color = tokens.textSecondary, style = MaterialTheme.typography.labelMedium)
            }
        }

        if (segments.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            GlassDivider()
            Spacer(Modifier.height(10.dp))
            NioSectionHeader(
                title = "采样时间轴",
                subtitle = if (shownSegments.size < visibleSegments.size) "已折叠 ${visibleSegments.size - shownSegments.size} 段" else null
            )
            Spacer(Modifier.height(6.dp))
            shownSegments.forEachIndexed { index, seg ->
                val pointStart = seg.points.firstOrNull()
                val pointEnd = seg.points.lastOrNull()
                val color = palette[index % palette.size].toColor()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.width(3.dp).height(38.dp).clip(RoundedCornerShape(2.dp)).background(color))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "第 ${index + 1} 段 · ${formatTime(pointStart?.sampledAt)}–${formatTime(pointEnd?.sampledAt)}",
                            color = tokens.textPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "${formatDistance(seg.distanceKm)} · ${seg.points.size} 点",
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    GlassIconButton(
                        icon = if (seg.id in hiddenSegmentIds) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (seg.id in hiddenSegmentIds) "显示路段" else "隐藏路段",
                        onClick = {
                            hiddenSegmentIds = if (seg.id in hiddenSegmentIds) {
                                hiddenSegmentIds - seg.id
                            } else {
                                hiddenSegmentIds + seg.id
                            }
                        },
                        size = 32.dp
                    )
                }
            }
            if (visibleSegments.size > 4) {
                GlassTextButton(
                    text = if (showAllSegments) "收起其余路段" else "查看全部 ${visibleSegments.size} 段",
                    onClick = { showAllSegments = !showAllSegments }
                )
            }
        }
    }
}

@Composable
private fun ActiveOrderCard(
    order: ActiveServiceOrder,
    reminderEnabled: Boolean,
    onToggleReminder: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    val tokens = LocalNioTokens.current
    NioCard(backgroundColor = tokens.amber.copy(alpha = 0.12f), onClick = onClick) {
        NioSectionHeader(
            title = order.stationName ?: "换电服务订单",
            subtitle = order.orderStatusName ?: order.orderType,
            trailing = {
                NioStatusPill(
                    text = order.queueNumber?.let { "$it 号位" } ?: "进行中",
                    tint = tokens.amber,
                    icon = Icons.Outlined.ElectricBolt,
                    pulsing = true
                )
            }
        )
        Spacer(Modifier.height(8.dp))
        order.vehiclesAhead?.let { NioMetricRow("前方排队车辆", "$it 辆", tokens.amber) }
        order.estimatedWaitMinutes?.let { NioMetricRow("预计等待", "$it 分钟") }
        order.queueStatusText?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = tokens.textSecondary, style = MaterialTheme.typography.bodySmall)
        }
        order.orderNo.takeIf { it.isNotBlank() }?.let {
            Text("订单号 $it", color = tokens.textTertiary, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "临近换电时提醒我",
                color = tokens.textSecondary,
                style = MaterialTheme.typography.labelMedium
            )
            GlassSwitch(checked = reminderEnabled, onCheckedChange = onToggleReminder)
        }
    }
}

@Composable
private fun ShortcutCard(
    onOpenTrips: (() -> Unit)?,
    onOpenCharging: (() -> Unit)?,
    onOpenSwaps: (() -> Unit)?,
    onOpenRouteSend: (() -> Unit)?,
    sseStatus: BackendEventStreamStatus?
) {
    val tokens = LocalNioTokens.current
    NioCard {
        NioSectionHeader(
            title = "记录与出行服务",
            trailing = {
                sseStatus?.let { streamStatus ->
                    val tint = when (streamStatus) {
                        BackendEventStreamStatus.CONNECTED -> tokens.green
                        BackendEventStreamStatus.AUTHENTICATION_FAILED -> tokens.red
                        BackendEventStreamStatus.CONNECTING, BackendEventStreamStatus.RECONNECTING -> tokens.amber
                        else -> tokens.textSecondary
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        LivePulseDot(color = tint, size = 6.dp, isPulsing = streamStatus == BackendEventStreamStatus.CONNECTED)
                        Text(streamStatus.title, color = tint, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShortcutTile(Modifier.weight(1f), "行程与轨迹", Icons.Outlined.Route, onOpenTrips != null, { onOpenTrips?.invoke() })
            ShortcutTile(Modifier.weight(1f), "充电曲线", Icons.Outlined.Timeline, onOpenCharging != null, { onOpenCharging?.invoke() })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ShortcutTile(Modifier.weight(1f), "换电账单", Icons.AutoMirrored.Outlined.ReceiptLong, onOpenSwaps != null, { onOpenSwaps?.invoke() })
            ShortcutTile(Modifier.weight(1f), "规划发车机", Icons.Outlined.Map, onOpenRouteSend != null, { onOpenRouteSend?.invoke() })
        }
    }
}

@Composable
private fun ShortcutTile(
    modifier: Modifier,
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    Row(
        modifier = modifier
            .heightIn(min = 54.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (enabled) colors.glassFillStrong else colors.glassFill.copy(alpha = 0.05f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (enabled) tokens.blue else tokens.textTertiary
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = if (enabled) tokens.textPrimary else tokens.textTertiary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MetricMiniColumn(label: String, value: String, valueColor: Color = LocalNioTokens.current.textPrimary) {
    val tokens = LocalNioTokens.current
    Column(horizontalAlignment = Alignment.End) {
        Text(value, color = valueColor, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, color = tokens.textSecondary, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun NoticeCard(
    text: String,
    tint: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onDismiss: () -> Unit
) {
    val colors = LocalGlassColors.current
    NioCard(backgroundColor = tint.copy(alpha = 0.14f)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            Text(text, color = tint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "关闭",
                tint = tint.copy(alpha = 0.75f),
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = onDismiss)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpecialStatusDialog(dash: VehicleDashboardUi, onDismiss: () -> Unit) {
    val colors = LocalGlassColors.current
    val context = LocalContext.current
    val title = when {
        dash.isSvtActive -> "防盗追踪已触发"
        dash.isRepairing -> "车辆维修中"
        (dash.fotaStatusCode ?: 0) > 0 -> "系统升级进行中"
        dash.isSwapping -> "车辆正在换电"
        else -> "车辆特殊状态"
    }
    val description = when {
        dash.isSvtActive -> "车辆防盗追踪（SVT）已触发。请立即确认车辆位置与周围环境，必要时联系蔚来官方客服。"
        dash.isRepairing -> "车辆当前处于维修 / 保养模式，部分远程车控可能被限制。"
        (dash.fotaStatusCode ?: 0) > 0 -> "车辆正在安装系统更新，期间车控与状态可能短暂不可用。"
        dash.isSwapping -> "车辆正在换电站内进行电池更换，请以换电站现场指引为准。"
        else -> "车辆报告了需要关注的状态。"
    }
    GlassDialog(
        onDismissRequest = onDismiss,
        title = title,
        subtitle = dash.primaryStatusLabel,
        confirmText = "知道了",
        onConfirm = onDismiss,
        dismissText = null
    ) {
        Text(description, color = colors.textSecondary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        if (dash.specialStatusTags.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                dash.specialStatusTags.forEach { tag ->
                    NioStatusPill(text = tag, tint = colors.amber)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if ((dash.fotaStatusCode ?: 0) > 0 && dash.fotaPreparingCountdownSeconds != null) {
            val sampled = dash.fotaPreparingSampledAtMs
            val elapsedSec = sampled?.let { ((System.currentTimeMillis() - it) / 1000L).coerceAtLeast(0) } ?: 0L
            val remaining = (dash.fotaPreparingCountdownSeconds - elapsedSec).coerceAtLeast(0)
            Text(
                text = if (remaining > 0) {
                    "FOTA 准备剩余约 ${remaining / 60} 分 ${remaining % 60} 秒"
                } else {
                    "FOTA 准备倒计时已结束，等待车辆开始升级"
                },
                color = colors.amber,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(4.dp))
        }
        NioMetricRow("车辆", dash.title)
        NioMetricRow("连接状态", if (dash.isConnected) "在线" else "离线")
        dash.serverTimeEpochSec?.let {
            NioMetricRow(
                "数据时间",
                java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date(it * 1000))
            )
        }
        dash.location?.let {
            NioMetricRow("车辆位置", String.format(Locale.US, "%.5f, %.5f", it.latitude, it.longitude))
        }
        if (dash.isSvtActive && dash.location != null) {
            Spacer(Modifier.height(10.dp))
            GlassButton(
                text = "查看车辆位置",
                onClick = {
                    dash.location?.let { coord ->
                        ExternalNavigation.openExternalMap(
                            context = context,
                            latitude = coord.latitude,
                            longitude = coord.longitude,
                            label = dash.title
                        )
                    }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
                tone = GlassButtonTone.Danger
            )
        }
    }
}

private fun formatDistance(km: Double): String = when {
    km >= 10.0 -> String.format(Locale.US, "%.1f km", km)
    km >= 0.1 -> String.format(Locale.US, "%.2f km", km)
    else -> "${(km * 1000).roundToInt()} m"
}

private fun dayKey(iso: String): String? = try {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy/MM/dd"))
} catch (_: Throwable) {
    iso.take(10).replace("-", "/").takeIf { it.length == 10 }
}

private fun formatTime(iso: String?): String {
    if (iso.isNullOrBlank()) return "--:--"
    return try {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
    } catch (_: Throwable) {
        "--:--"
    }
}

private fun Long.toColor(): Color = Color(this)
