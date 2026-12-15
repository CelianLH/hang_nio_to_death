package com.shuto.happyvalley.niopowerswapassist.feature.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioCard
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioMetricRow
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioSectionHeader
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStatusPill
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSample
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

enum class ChargingMetric(val label: String, val unit: String) {
    SOC("SOC", "%"),
    POWER("功率", "kW"),
    VOLTAGE("电压", "V"),
    CURRENT("电流", "A");

    fun extract(sample: VehicleChargingSample): Double? = when (this) {
        SOC -> sample.soc
        POWER -> sample.chargingPower?.takeIf { it.isFinite() }?.let { it / 1_000.0 }
        VOLTAGE -> sample.chargingVoltage
        CURRENT -> sample.chargingCurrent
    }

    fun format(sample: VehicleChargingSample): String {
        val v = extract(sample)?.takeIf { it.isFinite() } ?: return "--"
        return when (this) {
            SOC -> "${v.roundToInt()}%"
            POWER -> String.format(Locale.US, "%.1f kW", v)
            VOLTAGE -> String.format(Locale.US, "%.1f V", v)
            CURRENT -> String.format(Locale.US, "%.1f A", v)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChargingListScreen(
    viewModel: InsightsViewModel,
    onOpenCurrentCurve: () -> Unit,
    onOpenSessionCurve: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current

    LaunchedEffect(Unit) {
        viewModel.loadChargingOverview()
    }

    PullToRefreshBox(
        isRefreshing = state.isLoadingCharging,
        onRefresh = viewModel::loadChargingOverview,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                NioCard(onClick = onOpenCurrentCurve) {
                    NioSectionHeader(
                        title = "查看当前 / 最近实时充电曲线",
                        subtitle = state.currentCharging?.let { "已采样 ${it.items.size} 点" } ?: "实时读取功率、电压、电流曲线",
                        trailing = {
                            NioStatusPill("实时曲线", tokens.green, Icons.Outlined.BatteryChargingFull)
                        }
                    )
                }
            }

            if (state.chargingSessions.isEmpty() && !state.isLoadingCharging) {
                item {
                    NioCard {
                        Text("暂无历史充电会话记录，车辆完成一次充电并由后端采集后会显示在这里。", color = tokens.textSecondary)
                    }
                }
            } else {
                items(state.chargingSessions, key = { it.id }) { session ->
                    NioCard(onClick = { onOpenSessionCurve(session.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = formatIsoDateTime(session.startedAt),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = tokens.textPrimary
                                )
                                val socText = if (session.startSoc != null && session.endSoc != null) {
                                    "SOC ${session.startSoc.roundToInt()}% → ${session.endSoc.roundToInt()}%"
                                } else "SOC --"
                                val min = max(1, ceil(session.durationSeconds / 60.0).toInt())
                                Text(
                                    text = "$socText · ${formatDurationMin(min)} · ${session.sampleCount} 点",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tokens.textSecondary
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = session.energyKwh?.let { String.format(Locale.US, "充入 %.2f kWh", it) } ?: "电量待算",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (session.energyKwh != null) tokens.blue else tokens.amber
                                )
                                session.peakPowerWatts?.let {
                                    Text(
                                        text = String.format(Locale.US, "峰值 %.1f kW", it / 1_000.0),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tokens.textSecondary
                                    )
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
fun ChargingCurveScreen(
    viewModel: InsightsViewModel,
    sessionId: String?
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    var metric by remember { mutableStateOf(ChargingMetric.POWER) }
    var selectedIdx by remember { mutableIntStateOf(-1) }

    LaunchedEffect(sessionId) {
        if (sessionId == null) {
            viewModel.loadCurrentChargingOnly()
        } else {
            viewModel.loadSessionSamples(sessionId)
        }
    }

    val page = if (sessionId == null) state.currentCharging else state.selectedSessionSamples
    val samples = page?.items.orEmpty()
    val session = remember(sessionId, state.chargingSessions) {
        sessionId?.let { viewModel.findSessionById(it) }
    }

    val validIndices = remember(samples, metric) {
        samples.indices.filter { metric.extract(samples[it])?.isFinite() == true }
    }
    val chosenSample = remember(samples, validIndices, selectedIdx) {
        when {
            samples.isEmpty() -> null
            selectedIdx in samples.indices -> samples[selectedIdx]
            validIndices.isNotEmpty() -> samples[validIndices.last()]
            else -> samples.lastOrNull()
        }
    }

    val peakWatts = session?.peakPowerWatts ?: samples.mapNotNull { it.chargingPower }.maxOrNull()
    val durationMin = session?.let { max(1, ceil(it.durationSeconds / 60.0).toInt()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            NioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("充入电量", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                        Text(
                            text = (page?.energyKwh ?: session?.energyKwh)?.let { String.format(Locale.US, "%.2f kWh", it) } ?: "待计算",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = tokens.blue
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("充电时长", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                        Text(
                            text = durationMin?.let(::formatDurationMin) ?: "${samples.size} 采样点",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = tokens.textPrimary
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("峰值功率", style = MaterialTheme.typography.labelSmall, color = tokens.textSecondary)
                        Text(
                            text = peakWatts?.let { String.format(Locale.US, "%.1f kW", it / 1_000.0) } ?: "—",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = tokens.violet
                        )
                    }
                }
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ChargingMetric.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = metric == item,
                        onClick = {
                            metric = item
                            selectedIdx = -1
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, ChargingMetric.entries.size)
                    ) { Text(item.label) }
                }
            }
        }

        if (samples.size < 2 || validIndices.size < 2) {
            item {
                NioCard {
                    Text(
                        text = if (state.isLoadingCharging) "正在读取采样曲线…" else "暂无足够的连续曲线采样点（需要至少 2 个点）",
                        color = tokens.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            if (sessionId == null) viewModel.loadCurrentChargingOnly()
                            else viewModel.loadSessionSamples(sessionId)
                        }
                    ) { Text("重新加载") }
                }
            }
        } else {
            val lineColor = when (metric) {
                ChargingMetric.SOC -> tokens.green
                ChargingMetric.POWER -> tokens.violet
                ChargingMetric.VOLTAGE -> tokens.blue
                ChargingMetric.CURRENT -> tokens.amber
            }
            item {
                NioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${metric.label}曲线", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = tokens.textPrimary)
                        chosenSample?.let {
                            Text(
                                text = metric.format(it),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = lineColor
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CanvasChargingChart(
                        samples = samples,
                        metric = metric,
                        lineColor = lineColor,
                        gridColor = tokens.hairline.takeIf { it != Color.Transparent } ?: tokens.textSecondary.copy(alpha = 0.2f),
                        selectedIndex = if (selectedIdx in samples.indices) selectedIdx else validIndices.last(),
                        onScrubIndex = { idx -> selectedIdx = idx }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "左右滑动曲线可实时查看任意时刻数值",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                }
            }

            chosenSample?.let { pt ->
                item {
                    NioCard {
                        NioSectionHeader(
                            title = "点位明细",
                            subtitle = formatIsoDateTime(pt.sampledAt)
                        )
                        Spacer(Modifier.height(8.dp))
                        NioMetricRow("SOC", ChargingMetric.SOC.format(pt), tokens.green)
                        NioMetricRow("功率", ChargingMetric.POWER.format(pt), tokens.violet)
                        NioMetricRow("电压", ChargingMetric.VOLTAGE.format(pt), tokens.blue)
                        NioMetricRow("电流", ChargingMetric.CURRENT.format(pt), tokens.amber)
                    }
                }
            }
        }
    }
}

@Composable
private fun CanvasChargingChart(
    samples: List<VehicleChargingSample>,
    metric: ChargingMetric,
    lineColor: Color,
    gridColor: Color,
    selectedIndex: Int,
    onScrubIndex: (Int) -> Unit
) {
    val points = remember(samples, metric) {
        samples.mapIndexedNotNull { idx, s ->
            metric.extract(s)?.takeIf { it.isFinite() }?.let { idx to it }
        }
    }
    if (points.size < 2) return

    val minVal = remember(points) { points.minOf { it.second } }
    val maxVal = remember(points) {
        val rawMax = points.maxOf { it.second }
        if (rawMax - minVal < 1e-3) minVal + 1.0 else rawMax
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(Color.Transparent, RoundedCornerShape(12.dp))
            .pointerInput(samples.size) {
                detectTapGestures { offset ->
                    val frac = (offset.x / max(1, size.width).toFloat()).coerceIn(0f, 1f)
                    val targetIdx = ((samples.size - 1) * frac).roundToInt().coerceIn(0, samples.lastIndex)
                    onScrubIndex(targetIdx)
                }
            }
            .pointerInput(samples.size) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / max(1, size.width).toFloat()).coerceIn(0f, 1f)
                    val targetIdx = ((samples.size - 1) * frac).roundToInt().coerceIn(0, samples.lastIndex)
                    onScrubIndex(targetIdx)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 8.dp)) {
            val w = size.width
            val h = size.height
            val denom = max(1, samples.lastIndex).toFloat()

            for (step in 0..3) {
                val y = h * (step / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.5f
                )
            }

            fun mapOffset(idx: Int, value: Double): Offset {
                val x = (idx / denom) * w
                val normY = ((value - minVal) / (maxVal - minVal)).toFloat().coerceIn(0f, 1f)
                val y = h - normY * h
                return Offset(x, y)
            }

            val linePath = Path()
            val fillPath = Path()
            val firstOffset = mapOffset(points.first().first, points.first().second)
            linePath.moveTo(firstOffset.x, firstOffset.y)
            fillPath.moveTo(firstOffset.x, h)
            fillPath.lineTo(firstOffset.x, firstOffset.y)

            for (i in 1 until points.size) {
                val p0 = mapOffset(points[i - 1].first, points[i - 1].second)
                val p1 = mapOffset(points[i].first, points[i].second)
                val cx = (p0.x + p1.x) / 2f
                linePath.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                fillPath.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }

            val lastOffset = mapOffset(points.last().first, points.last().second)
            fillPath.lineTo(lastOffset.x, h)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f))
                )
            )
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            val selVal = metric.extract(samples[selectedIndex])
            if (selVal != null && selVal.isFinite()) {
                val pt = mapOffset(selectedIndex, selVal)
                drawLine(
                    color = lineColor.copy(alpha = 0.45f),
                    start = Offset(pt.x, 0f),
                    end = Offset(pt.x, h),
                    strokeWidth = 2.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                )
                drawCircle(color = Color.White, radius = 12f, center = pt)
                drawCircle(color = lineColor, radius = 8f, center = pt)
            }
        }
    }
}

private fun formatDurationMin(minutes: Int): String =
    if (minutes >= 60) "${minutes / 60}小时${minutes % 60}分" else "$minutes 分钟"

private val isoDisplayFormatter = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.getDefault())
    .withZone(ZoneId.systemDefault())

internal fun formatIsoDateTime(iso: String): String = try {
    isoDisplayFormatter.format(Instant.parse(iso))
} catch (_: Throwable) {
    iso.take(16).replace("T", " ")
}
