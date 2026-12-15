package com.shuto.happyvalley.niopowerswapassist.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.network.SwapEvent
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapsListScreen(
    viewModel: InsightsViewModel,
    onOpenSwapDetail: (String) -> Unit
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val tokens = LocalNioTokens.current

    LaunchedEffect(Unit) {
        viewModel.loadSwaps()
    }

    PullToRefreshBox(
        isRefreshing = state.isLoadingSwaps,
        onRefresh = viewModel::loadSwaps,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.activeOrders.isNotEmpty()) {
                item {
                    Text("进行中换电订单", style = MaterialTheme.typography.titleSmall, color = tokens.amber)
                }
                items(state.activeOrders, key = { "act-${it.orderNo}" }) { ord ->
                    NioCard(backgroundColor = tokens.amber.copy(alpha = 0.12f)) {
                        NioSectionHeader(
                            title = ord.stationName ?: "进行中订单",
                            subtitle = "${ord.orderNo} · ${ord.orderStatusName ?: ord.orderType}",
                            trailing = {
                                ord.queueNumber?.let { NioStatusPill("$it 号位", tokens.amber, pulsing = true) }
                            }
                        )
                    }
                }
            }

            if (state.swaps.isEmpty() && !state.isLoadingSwaps) {
                item {
                    NioCard {
                        Text(
                            text = "暂无换电账单记录",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = tokens.textPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "近 30 天如未换电，或后端尚未配置历史订单同步（SERVICE_ORDER_URL）时列表为空；后续产生换电后会自动记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                    }
                }
            } else {
                items(state.swaps, key = { it.id }) { ev ->
                    NioCard(onClick = { onOpenSwapDetail(ev.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ev.stationName ?: ev.stationAddress ?: "未知换电站",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = tokens.textPrimary
                                )
                                Text(
                                    text = formatIsoDateTime(ev.occurredAt),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                                if (!ev.outgoingBatteryId.isNullOrBlank() && !ev.incomingBatteryId.isNullOrBlank()) {
                                    Text(
                                        text = "旧 ${ev.outgoingBatteryId} → 新 ${ev.incomingBatteryId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tokens.textSecondary
                                    )
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = formatMoney(ev.priceAmount, ev.priceCurrency, ev.priceDescription),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = tokens.amber
                                )
                                val energyLabel = ev.exactEnergyKwh?.let { String.format(Locale.US, "%.1f kWh", it) }
                                    ?: ev.estimatedEnergyKwh?.let { String.format(Locale.US, "约 %.1f kWh", it) }
                                if (energyLabel != null) {
                                    Text(energyLabel, style = MaterialTheme.typography.bodySmall, color = tokens.blue)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SwapDetailScreen(
    viewModel: InsightsViewModel,
    swapId: String
) {
    val state = viewModel.uiState.collectAsStateWithLifecycle().value
    val tokens = LocalNioTokens.current

    LaunchedEffect(swapId) {
        viewModel.loadSwapDetail(swapId)
    }

    val ev: SwapEvent? = viewModel.findSwapById(swapId)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (ev == null) {
            item {
                NioCard {
                    Text(if (state.isLoadingSwaps) "读取账单明细…" else "未找到换电记录", color = tokens.textSecondary)
                }
            }
            return@LazyColumn
        }

        item {
            NioCard {
                NioSectionHeader(
                    title = ev.stationName ?: "换电详情",
                    subtitle = ev.stationAddress,
                    trailing = {
                        NioStatusPill(
                            text = formatMoney(ev.priceAmount, ev.priceCurrency, ev.priceDescription),
                            tint = tokens.amber
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                NioMetricRow("换电时间", formatIsoDateTime(ev.occurredAt))
                NioMetricRow(
                    label = "换电电量",
                    value = ev.exactEnergyKwh?.let { String.format(Locale.US, "%.2f kWh（订单值）", it) }
                        ?: ev.estimatedEnergyKwh?.let { String.format(Locale.US, "约 %.2f kWh（估算）", it) }
                        ?: "未获取",
                    valueColor = tokens.blue
                )
                ev.orderStatusName?.let { NioMetricRow("订单状态", it) }
            }
        }

        item {
            BatteryExchangeCard(
                title = "旧电池（换下）",
                tint = tokens.amber,
                batteryId = ev.outgoingBatteryId,
                capacityKwh = ev.outgoingCapacityKwh,
                soc = ev.outgoingSocPercent,
                productionDate = ev.outgoingProductionDate
            )
        }

        item {
            BatteryExchangeCard(
                title = "新电池（换入）",
                tint = tokens.green,
                batteryId = ev.incomingBatteryId,
                capacityKwh = ev.incomingCapacityKwh,
                soc = ev.incomingSocPercent,
                productionDate = ev.incomingProductionDate
            )
        }

        item {
            NioCard {
                NioSectionHeader(title = "订单与费用明细")
                Spacer(Modifier.height(8.dp))
                ev.orderNo?.let { NioMetricRow("订单号", it) }
                ev.priceDescription?.let { NioMetricRow("支付说明", it) }
                ev.paymentItems.forEach { item ->
                    NioMetricRow(item.name, formatMoney(item.amount, ev.priceCurrency, null))
                }
                if (ev.priceAmount != null) {
                    HorizontalDivider(color = tokens.hairline, modifier = Modifier.padding(vertical = 6.dp))
                    NioMetricRow("实付合计", formatMoney(ev.priceAmount, ev.priceCurrency, null), tokens.amber)
                }
            }
        }

        item {
            NioCard {
                NioSectionHeader(title = "数据可信度与来源")
                Spacer(Modifier.height(6.dp))
                NioMetricRow("可信度", ev.confidence)
                NioMetricRow("电池匹配来源", ev.batterySource)
                NioMetricRow("电量来源", ev.energySource)
            }
        }
    }
}

@Composable
private fun BatteryExchangeCard(
    title: String,
    tint: androidx.compose.ui.graphics.Color,
    batteryId: String?,
    capacityKwh: Double?,
    soc: Double?,
    productionDate: String?
) {
    NioCard {
        NioSectionHeader(title = title, trailing = { NioStatusPill(batteryId ?: "未获取", tint) })
        Spacer(Modifier.height(6.dp))
        capacityKwh?.let { NioMetricRow("标称容量", String.format(Locale.US, "%.0f kWh", it)) }
        soc?.let { NioMetricRow("换电时 SOC", String.format(Locale.US, "%.0f%%", it)) }
        productionDate?.let { NioMetricRow("生产日期", it) }
    }
}

private fun formatMoney(amount: Double?, currency: String?, fallback: String?): String {
    if (amount == null) return fallback ?: "价格未知"
    val sign = if (amount < 0) "-" else ""
    val mag = abs(amount)
    val symbol = if (currency.isNullOrBlank() || currency == "CNY") "¥" else "$currency "
    return String.format(Locale.US, "%s%s%.2f", sign, symbol, mag)
}
