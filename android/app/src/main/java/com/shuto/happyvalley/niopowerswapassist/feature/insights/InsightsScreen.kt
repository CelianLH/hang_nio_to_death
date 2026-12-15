package com.shuto.happyvalley.niopowerswapassist.feature.insights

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.network.EnergyStats
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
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

    var showConfirmCheckIn by remember { mutableStateOf(false) }
    var showCouponsSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.isConfigured) {
        if (state.isConfigured && state.energyStats == null) {
            viewModel.refreshOverview()
        }
    }

    if (showConfirmCheckIn) {
        AlertDialog(
            onDismissRequest = { showConfirmCheckIn = false },
            title = { Text("每日签到") },
            text = { Text("轻点一次向后端发送今日签到请求，单飞发送不自动重试。") },
            confirmButton = {
                Button(onClick = {
                    showConfirmCheckIn = false
                    viewModel.performDailyCheckIn()
                }) { Text("确认签到") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmCheckIn = false }) { Text("取消") }
            }
        )
    }

    state.checkInOutcome?.let { outcome ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCheckInOutcome,
            title = { Text(if (outcome.checkedIn) "签到成功" else "签到结果") },
            text = {
                Text("连续签到 ${outcome.continuousDays} 天\n获得积分：${outcome.creditAmount}\n${outcome.tip}")
            },
            confirmButton = {
                Button(onClick = viewModel::dismissCheckInOutcome) { Text("确定") }
            }
        )
    }

    if (showCouponsSheet) {
        ModalBottomSheet(onDismissRequest = { showCouponsSheet = false }) {
            CouponsSheetContent(state = state)
        }
    }

    PullToRefreshBox(
        isRefreshing = state.isLoadingOverview,
        onRefresh = viewModel::refreshOverview,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.isConfigured) {
                item {
                    NioCard {
                        NioSectionHeader(title = "尚未配置后端", subtitle = "配置后端并同步数据后可查看 30 天用能洞察")
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                            Text("前往配置")
                        }
                    }
                }
                return@LazyColumn
            }

            if (!state.errorMessage.isNullOrBlank()) {
                item {
                    NioCard(backgroundColor = tokens.red.copy(alpha = 0.12f)) {
                        Text(state.errorMessage.orEmpty(), color = tokens.red, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            val stats = state.energyStats
            if (stats == null) {
                item {
                    NioCard {
                        NioSectionHeader(title = "最近 30 天补能概览", subtitle = "下拉或点击刷新读取能量统计")
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = viewModel::refreshOverview, modifier = Modifier.fillMaxWidth()) {
                            Text("立即读取 30 天数据")
                        }
                    }
                }
            } else {
                item {
                    OverviewStatsCard(stats = stats)
                }
                item {
                    EnergyCompositionCard(stats = stats)
                }
            }

            // Rewards & Daily Check-In Card
            item {
                NioCard {
                    NioSectionHeader(title = "权益与每日签到")
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { showConfirmCheckIn = true },
                            enabled = !state.isCheckingIn,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.EventAvailable, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.isCheckingIn) "签到中…" else "今日签到", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                showCouponsSheet = true
                                viewModel.loadCoupons()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.ConfirmationNumber, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("可用优惠券", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            // Deep Analysis Navigation Entries
            item {
                NioCard {
                    NioSectionHeader(title = "明细分析")
                    Spacer(Modifier.height(10.dp))
                    InsightEntryRow(
                        title = "充电记录与实时曲线",
                        subtitle = "功率 (kW) / 电压 (V) / 电流 (A) / SOC 交互图",
                        icon = Icons.Outlined.Timeline,
                        onClick = onOpenChargingList
                    )
                    HorizontalDivider(color = tokens.hairline, modifier = Modifier.padding(vertical = 8.dp))
                    InsightEntryRow(
                        title = "全部行程与 GPS 轨迹",
                        subtitle = "分段里程、平均电耗、领航占比与地图轨迹回放",
                        icon = Icons.Outlined.Route,
                        onClick = onOpenTripsList
                    )
                    HorizontalDivider(color = tokens.hairline, modifier = Modifier.padding(vertical = 8.dp))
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
    NioCard {
        NioSectionHeader(
            title = "最近 30 天 · 换电与费用概览",
            trailing = {
                NioStatusPill(text = "本月 ${stats.currentMonthSwapCount} 次", tint = tokens.blue)
            }
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HighlightMetricBox(
                modifier = Modifier.weight(1f),
                title = "区间换电",
                value = "${stats.swapCount} 次",
                tint = tokens.blue
            )
            HighlightMetricBox(
                modifier = Modifier.weight(1f),
                title = "已知实付",
                value = String.format(Locale.US, "¥%.2f", stats.actualPaidCnyKnown),
                tint = tokens.amber
            )
            HighlightMetricBox(
                modifier = Modifier.weight(1f),
                title = "卡券减免",
                value = String.format(Locale.US, "¥%.2f", stats.couponDiscountCnyKnown),
                tint = tokens.green
            )
        }
        Spacer(Modifier.height(10.dp))
        NioMetricRow("换电电费（已知）", String.format(Locale.US, "¥%.2f", stats.swapElectricityFeeCnyKnown))
        NioMetricRow("换电服务费（已知）", String.format(Locale.US, "¥%.2f", stats.swapServiceFeeCnyKnown))
    }
}

@Composable
private fun EnergyCompositionCard(stats: EnergyStats) {
    val tokens = LocalNioTokens.current
    val chargingKnown = stats.chargingEnergyKwhEstimated ?: stats.chargingEnergyKwhFromPower
    val swapKnown = stats.swapEnergyKwhKnown
    val total = (swapKnown + chargingKnown).coerceAtLeast(0.01)
    val swapFraction = (swapKnown / total).toFloat().coerceIn(0f, 1f)

    NioCard {
        NioSectionHeader(
            title = "能量来源拆分",
            subtitle = if (stats.energyCoverageComplete) "能量覆盖完整" else "覆盖不完整 · 仅反映已知有依据部分",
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
                .background(tokens.green.copy(alpha = 0.75f))
        ) {
            if (swapFraction > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(swapFraction)
                        .fillMaxHeight()
                        .background(tokens.blue)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        NioMetricRow(
            label = "换电补能电量",
            value = String.format(
                Locale.US,
                "%.1f kWh%s",
                swapKnown,
                stats.swapEnergySharePercentOfKnown?.let { String.format(Locale.US, " (%.0f%%)", it) }.orEmpty()
            ),
            valueColor = tokens.blue
        )
        NioMetricRow(
            label = "家充/桩充电量",
            value = String.format(
                Locale.US,
                "%.1f kWh%s",
                chargingKnown,
                stats.chargingEnergySharePercentOfKnown?.let { String.format(Locale.US, " (%.0f%%)", it) }.orEmpty()
            ),
            valueColor = tokens.green
        )
    }
}

@Composable
private fun HighlightMetricBox(
    modifier: Modifier,
    title: String,
    value: String,
    tint: androidx.compose.ui.graphics.Color
) {
    val tokens = LocalNioTokens.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = tokens.surfaceSecondary
    ) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = tint)
            Text(title, style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
        }
    }
}

@Composable
private fun InsightEntryRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val tokens = LocalNioTokens.current
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tokens.blue)
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = tokens.textPrimary)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
            }
        }
    }
}

@Composable
private fun CouponsSheetContent(state: InsightsUiState) {
    val tokens = LocalNioTokens.current
    val page = state.couponsPage
    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "可用优惠券（共 ${page?.totalCouponCount ?: page?.amount ?: 0} 张）",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = tokens.textPrimary
            )
        }
        if (state.isLoadingCoupons) {
            item {
                Text("正在查询可用卡券…", color = tokens.textSecondary)
            }
        } else if (page == null || (page.coupons.isEmpty() && page.couponGroups.isEmpty())) {
            item {
                Text("当前暂无可用优惠券", color = tokens.textSecondary)
            }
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = tokens.textPrimary)
                            if (subtitle.isNotBlank()) {
                                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tokens.textSecondary)
                            }
                        }
                        if (!count.isNullOrBlank()) {
                            NioStatusPill(text = "$count 张", tint = tokens.amber)
                        }
                    }
                }
            }
        }
    }
}
