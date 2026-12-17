package com.shuto.happyvalley.niopowerswapassist.feature.insights

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBottomSheet
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButtonTone
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassConfirmDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDialog
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassDivider
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassPullToRefreshBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSegmented
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.network.EnergyStats
import java.util.Locale
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Composable
fun InsightsScreen(
    viewModel: InsightsViewModel,
    onOpenSettings: () -> Unit,
    onOpenChargingList: () -> Unit,
    onOpenTripsList: () -> Unit,
    onOpenSwapsList: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current

    var showConfirmCheckIn by remember { mutableStateOf(false) }
    var showCouponsSheet by remember { mutableStateOf(false) }
    var rangeIndex by rememberSaveable { mutableIntStateOf(1) }
    val zone = java.time.ZoneId.of("Asia/Shanghai")
    var customFrom by rememberSaveable { mutableStateOf(java.time.LocalDate.now(zone).minusDays(6).toString()) }
    var customTo by rememberSaveable { mutableStateOf(java.time.LocalDate.now(zone).toString()) }
    val context = LocalContext.current

    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured) {
            if (state.energyStats == null) viewModel.refreshOverview(30)
            viewModel.loadAssets()
        }
    }
    LaunchedEffect(rangeIndex) {
        if (state.isConfigured && rangeIndex in 0..2) {
            viewModel.refreshOverview(
                when (rangeIndex) {
                    0 -> 7
                    1 -> 30
                    else -> 0
                }
            )
        }
    }

    if (showConfirmCheckIn) {
        GlassConfirmDialog(
            title = "每日签到",
            message = "确认后将进行今日签到。",
            confirmText = "确认签到",
            onConfirm = {
                showConfirmCheckIn = false
                viewModel.performDailyCheckIn()
            },
            onDismissRequest = { showConfirmCheckIn = false }
        )
    }

    state.checkInOutcome?.let { outcome ->
        GlassDialog(
            onDismissRequest = viewModel::dismissCheckInOutcome,
            title = if (outcome.checkedIn) "签到成功" else "签到结果",
            confirmText = "知道了",
            onConfirm = viewModel::dismissCheckInOutcome,
            dismissText = null
        ) {
            Text("连续签到 ${outcome.continuousDays} 天", color = colors.textPrimary)
            Text("获得积分：${outcome.creditAmount}", color = tokens.amber)
            if (outcome.tip.isNotBlank()) {
                Text(outcome.tip, color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showCouponsSheet) {
        GlassBottomSheet(onDismissRequest = { showCouponsSheet = false }) {
            CouponsSheetContent(state = state, onLoadMore = viewModel::loadMoreCoupons)
        }
    }

    GlassPullToRefreshBox(
        isRefreshing = state.isLoadingOverview,
        onRefresh = { viewModel.refreshOverview(when (rangeIndex) { 0 -> 7; 1 -> 30; else -> 0 }) },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "hero") {
                Column {
                    Text(
                        text = "用车账本",
                        color = colors.textPrimary,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1).sp
                    )
                    Text(
                        text = "换电、充电与出行数据由本机记录与 NIO 账号汇总",
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            if (!state.isConfigured) {
                item(key = "not_configured") {
                    NioCard {
                        NioSectionHeader(title = "尚未完成服务配置", subtitle = "完成配置并同步数据后可查看用能洞察")
                        Spacer(Modifier.height(12.dp))
                        GlassButton(
                            text = "前往配置",
                            onClick = onOpenSettings,
                            modifier = Modifier.fillMaxWidth(),
                            tone = GlassButtonTone.Primary
                        )
                    }
                }
                return@LazyColumn
            }

            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                        Text(state.errorMessage.orEmpty(), color = colors.red, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item(key = "range") {
                NioCard {
                    NioSectionHeader(title = "统计区间", subtitle = "所有日期按 Asia/Shanghai 计算")
                    Spacer(Modifier.height(10.dp))
                    GlassSegmented(
                        options = listOf("近 7 天", "近 30 天", "本月至今", "自定义"),
                        selectedIndex = rangeIndex,
                        onSelected = { rangeIndex = it }
                    )
                    if (rangeIndex == 3) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val fromDate = runCatching { java.time.LocalDate.parse(customFrom) }.getOrNull()
                            val toDate = runCatching { java.time.LocalDate.parse(customTo) }.getOrNull()
                            GlassButton(
                                text = "开始 $customFrom",
                                onClick = {
                                    val d = fromDate ?: java.time.LocalDate.now(zone)
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, day ->
                                            customFrom = java.time.LocalDate.of(y, m + 1, day).toString()
                                        },
                                        d.year,
                                        d.monthValue - 1,
                                        d.dayOfMonth
                                    ).show()
                                },
                                modifier = Modifier.weight(1f),
                                tone = GlassButtonTone.Secondary
                            )
                            GlassButton(
                                text = "结束 $customTo",
                                onClick = {
                                    val d = toDate ?: java.time.LocalDate.now(zone)
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, day ->
                                            customTo = java.time.LocalDate.of(y, m + 1, day).toString()
                                        },
                                        d.year,
                                        d.monthValue - 1,
                                        d.dayOfMonth
                                    ).show()
                                },
                                modifier = Modifier.weight(1f),
                                tone = GlassButtonTone.Secondary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        GlassButton(
                            text = if (state.isLoadingOverview) "查询中…" else "查询该区间",
                            onClick = {
                                val start = runCatching { java.time.LocalDate.parse(customFrom) }.getOrNull()
                                val end = runCatching { java.time.LocalDate.parse(customTo) }.getOrNull()
                                if (start != null && end != null && !end.isBefore(start)) {
                                    viewModel.refreshOverviewRange(start, end)
                                }
                            },
                            enabled = !state.isLoadingOverview,
                            modifier = Modifier.fillMaxWidth(),
                            tone = GlassButtonTone.Primary
                        )
                    }
                }
            }

            val stats = state.energyStats
            if (stats == null) {
                item(key = "empty_stats") {
                    NioCard {
                        NioSectionHeader(title = "暂无能量统计", subtitle = "下拉或点击刷新读取统计")
                        Spacer(Modifier.height(12.dp))
                        GlassButton(
                            text = "立即读取数据",
                            onClick = { viewModel.refreshOverview(30) },
                            modifier = Modifier.fillMaxWidth(),
                            tone = GlassButtonTone.Primary
                        )
                    }
                }
            } else {
                item(key = "overview") { OverviewStatsCard(stats = stats) }
                item(key = "energy") { EnergyCompositionCard(stats = stats) }
            }

            item(key = "rewards") {
                NioCard {
                    NioSectionHeader(title = "权益与每日签到")
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GlassButton(
                            text = when {
                                state.isCheckingIn -> "签到中…"
                                state.alreadyCheckedInToday -> "今日已签到"
                                else -> "今日签到"
                            },
                            onClick = { showConfirmCheckIn = true },
                            enabled = !state.isCheckingIn && !state.alreadyCheckedInToday,
                            modifier = Modifier.weight(1f),
                            leadingIcon = Icons.Outlined.EventAvailable,
                            tone = GlassButtonTone.Primary
                        )
                        GlassButton(
                            text = "可用优惠券",
                            onClick = {
                                showCouponsSheet = true
                                viewModel.loadCoupons()
                            },
                            modifier = Modifier.weight(1f),
                            leadingIcon = Icons.Outlined.ConfirmationNumber
                        )
                    }
                }
            }

            state.assets?.let { assets ->
                item(key = "assets") {
                    NioCard {
                        NioSectionHeader(title = "我的权益", subtitle = "来自 NIO 账号资产接口")
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HighlightMetricBox(Modifier.weight(1f), "积分", assets.credit?.toString() ?: "—", tokens.amber)
                            HighlightMetricBox(Modifier.weight(1f), "卡包", assets.coupon?.toString() ?: "—", tokens.blue)
                            HighlightMetricBox(Modifier.weight(1f), "蔚来值", assets.nioValue?.toString() ?: "—", tokens.green)
                        }
                        assets.chargingSubsidy?.let {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "加电补贴 ¥${String.format(Locale.US, "%.2f", it)}",
                                color = colors.textSecondary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            item(key = "entries") {
                NioCard {
                    NioSectionHeader(title = "明细分析")
                    Spacer(Modifier.height(10.dp))
                    InsightEntryRow(
                        title = "充电记录与实时曲线",
                        subtitle = "功率 / 电压 / 电流 / SOC 交互图",
                        icon = Icons.Outlined.Timeline,
                        onClick = onOpenChargingList
                    )
                    GlassDivider(Modifier.padding(vertical = 8.dp))
                    InsightEntryRow(
                        title = "全部行程与 GPS 轨迹",
                        subtitle = "分段里程、平均电耗、领航占比与地图轨迹",
                        icon = Icons.Outlined.Route,
                        onClick = onOpenTripsList
                    )
                    GlassDivider(Modifier.padding(vertical = 8.dp))
                    InsightEntryRow(
                        title = "换电记录与分项账单",
                        subtitle = "旧新电池信息、电费服务费拆分与活跃队列",
                        icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                        onClick = onOpenSwapsList
                    )
                }
            }
        }
    }
}

@Composable
private fun OverviewStatsCard(stats: EnergyStats) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    NioCard {
        NioSectionHeader(
            title = "换电与费用概览",
            trailing = { NioStatusPill(text = "本月 ${stats.currentMonthSwapCount} 次", tint = tokens.blue) }
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HighlightMetricBox(Modifier.weight(1f), "区间换电", "${stats.swapCount} 次", tokens.blue)
            HighlightMetricBox(Modifier.weight(1f), "已知实付", String.format(Locale.US, "¥%.0f", stats.actualPaidCnyKnown), tokens.amber)
            HighlightMetricBox(Modifier.weight(1f), "卡券减免", String.format(Locale.US, "¥%.0f", stats.couponDiscountCnyKnown), tokens.green)
        }
        Spacer(Modifier.height(10.dp))
        NioMetricRow("换电电费（已知）", String.format(Locale.US, "¥%.2f", stats.swapElectricityFeeCnyKnown))
        NioMetricRow("换电服务费（已知）", String.format(Locale.US, "¥%.2f", stats.swapServiceFeeCnyKnown))
        if (!stats.actualPaidCnyKnown.isFinite() || stats.actualPaidCnyKnown == 0.0) {
            Text(
                "费用分项覆盖 ${stats.paidAmountCoveredCount}/${stats.swapCount} 笔；未覆盖记录不会按 0 元计入。",
                color = colors.textTertiary,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun EnergyCompositionCard(stats: EnergyStats) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val chargingKnown = stats.chargingEnergyKwhEstimated ?: stats.chargingEnergyKwhFromPower
    val swapKnown = stats.swapEnergyKwhKnown
    val total = (swapKnown + chargingKnown).coerceAtLeast(0.01)
    val swapFraction = (swapKnown / total).toFloat().coerceIn(0f, 1f)

    NioCard {
        NioSectionHeader(
            title = "能量来源拆分",
            subtitle = if (stats.energyCoverageComplete) "数据完整" else "部分数据暂未获取",
            trailing = {
                NioStatusPill(
                    text = String.format(Locale.US, "%.1f kWh", stats.totalEnergyKwhKnown),
                    tint = if (stats.energyCoverageComplete) tokens.green else tokens.amber
                )
            }
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.glassFillStrong)
        ) {
            if (swapFraction > 0.01f) {
                Box(
                    Modifier
                        .fillMaxWidth(swapFraction)
                        .fillMaxHeight()
                        .background(tokens.blue)
                )
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(tokens.green.copy(alpha = 0.8f))
            )
        }
        Spacer(Modifier.height(10.dp))
        NioMetricRow("换电补能电量", String.format(Locale.US, "%.1f kWh", swapKnown), tokens.blue)
        NioMetricRow("家充 / 桩充电量", String.format(Locale.US, "%.1f kWh", chargingKnown), tokens.green)
        if (stats.chargingSegmentsFromPower > 0) {
            NioMetricRow(
                "其中功率积分",
                String.format(Locale.US, "%.1f kWh · %d 段", stats.chargingEnergyKwhFromPower, stats.chargingSegmentsFromPower),
                colors.textSecondary
            )
        }
        if (stats.chargingSegmentsFromSoc > 0) {
            NioMetricRow(
                "其中容量 × SOC",
                String.format(Locale.US, "%.1f kWh · %d 段", stats.chargingEnergyKwhFromSoc, stats.chargingSegmentsFromSoc),
                colors.textSecondary
            )
        }
        if (stats.chargingSegmentsUncovered > 0) {
            NioMetricRow(
                "未覆盖充电段",
                "${stats.chargingSegmentsUncovered} 段 · 采样 ${stats.chargingSampleCount} 条",
                tokens.amber
            )
        }
        Text(
            "功率积分与容量 × SOC 估算会分别标注来源；覆盖不全时不会用 0 补齐。",
            color = colors.textTertiary,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun HighlightMetricBox(modifier: Modifier, title: String, value: String, tint: androidx.compose.ui.graphics.Color) {
    val colors = LocalGlassColors.current
    GlassBox(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        fill = colors.glassFill,
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = tint, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(title, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun InsightEntryRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    GlassBox(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        fill = colors.glassFill,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tokens.blue)
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CouponsSheetContent(state: InsightsUiState, onLoadMore: () -> Unit) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    val page = state.couponsPage
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "可用优惠券（${page?.totalCouponCount ?: page?.amount ?: 0} 张）",
                color = colors.textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (state.isLoadingCoupons) {
            item { Text("正在查询可用卡券…", color = colors.textSecondary) }
        } else if (page == null || (page.coupons.isEmpty() && page.couponGroups.isEmpty())) {
            item { Text("当前暂无可用优惠券", color = colors.textSecondary) }
        } else {
            items(page.couponGroups) { grp ->
                NioCard {
                    NioMetricRow(
                        label = grp.title.ifBlank { grp.classification ?: "卡券" },
                        value = "${grp.count ?: 1} 张" + (grp.faceValueCny?.let { " · ¥$it" } ?: ""),
                        valueColor = tokens.amber
                    )
                }
            }
            items(page.coupons) { obj ->
                val title = (obj["coupon_name"] as? JsonPrimitive)?.contentOrNull
                    ?: (obj["couponName"] as? JsonPrimitive)?.contentOrNull
                    ?: (obj["name"] as? JsonPrimitive)?.contentOrNull
                    ?: "换电卡券"
                val subtitle = (obj["sub_title"] as? JsonPrimitive)?.contentOrNull
                    ?: (obj["description"] as? JsonPrimitive)?.contentOrNull
                    ?: ""
                val count = (obj["count"] as? JsonPrimitive)?.contentOrNull
                NioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(title, color = colors.textPrimary, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (subtitle.isNotBlank()) {
                                Text(subtitle, color = colors.textSecondary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (!count.isNullOrBlank()) NioStatusPill(text = "$count 张", tint = tokens.amber)
                    }
                }
            }
            item(key = "load_more") {
                if (page.hasMore) {
                    GlassButton(
                        text = if (state.isLoadingMoreCoupons) "加载中…" else "加载更多卡券",
                        onClick = onLoadMore,
                        enabled = !state.isLoadingMoreCoupons,
                        modifier = Modifier.fillMaxWidth(),
                        tone = GlassButtonTone.Secondary
                    )
                } else {
                    Text(
                        "已加载全部卡券",
                        color = colors.textTertiary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}
