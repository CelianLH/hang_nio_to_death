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
import androidx.compose.material3.Text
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
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTextButton
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassPullToRefreshBox
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassSegmented
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.network.VehicleChargingSample
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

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

@Composable
fun ChargingListScreen(
    viewModel: InsightsViewModel,
    onOpenCurrentCurve: () -> Unit,
    onOpenSessionCurve: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current

    LaunchedEffect(Unit) { viewModel.loadChargingOverview() }

    GlassPullToRefreshBox(
        isRefreshing = state.isLoadingCharging,
        onRefresh = viewModel::loadChargingOverview,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!state.errorMessage.isNullOrBlank()) {
                item(key = "error") {
                    NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                        Text(state.errorMessage.orEmpty(), color = colors.red, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        GlassButton(text = "重试", onClick = viewModel::loadChargingOverview)
                    }
                }
            }

            item(key = "current") {
                NioCard(onClick = onOpenCurrentCurve) {
                    NioSectionHeader(
                        title = "实时充电曲线",
                        subtitle = state.currentCharging?.let { "已采样 ${it.items.size} 点" } ?: "读取功率、电压、电流曲线",
                        trailing = { NioStatusPill("实时", tokens.green, Icons.Outlined.BatteryChargingFull) }
                    )
                }
            }

            if (state.chargingSessions.isEmpty() && !state.isLoadingCharging) {
                item(key = "empty") {
                    NioCard {
                        Text(
                            "暂无历史充电记录。车辆完成一次充电并同步数据后会显示在这里。",
                            color = colors.textSecondary
                        )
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
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = formatIsoDateTime(session.startedAt),
                                    color = colors.textPrimary,
                                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val socText = if (session.startSoc != null && session.endSoc != null) {
                                    "SOC ${session.startSoc.roundToInt()}% → ${session.endSoc.roundToInt()}%"
                                } else "SOC --"
                                val min = max(1, ceil(session.durationSeconds / 60.0).toInt())
                                Text(
                                    text = "$socText · ${formatDurationMin(min)} · ${session.sampleCount} 点",
                                    color = colors.textSecondary,
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = session.energyKwh?.let { String.format(Locale.US, "充入 %.2f kWh", it) } ?: "电量待算",
                                    color = if (session.energyKwh != null) tokens.blue else tokens.amber,
                                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                session.peakPowerWatts?.let {
                                    Text(
                                        text = String.format(Locale.US, "峰值 %.1f kW", it / 1_000.0),
                                        color = colors.textSecondary,
                                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                        if (session.energyKwh == null) {
                            Spacer(Modifier.height(6.dp))
                            GlassTextButton(
                                text = "补算电量",
                                onClick = { viewModel.hydrateChargingSession(session.id) }
                            )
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
    val colors = LocalGlassColors.current
    var metric by remember { mutableStateOf(ChargingMetric.POWER) }
    var selectedIdx by remember { mutableIntStateOf(-1) }

    LaunchedEffect(sessionId) {
        if (sessionId == null) viewModel.loadCurrentChargingOnly()
        else viewModel.loadSessionSamples(sessionId)
    }

    val page = if (sessionId == null) state.currentCharging else state.selectedSessionSamples
    val samples = page?.items.orEmpty()

    LaunchedEffect(sessionId, samples.size, samples.lastOrNull()?.chargeState) {
        if (sessionId == null) {
            while (true) {
                delay(if (samples.lastOrNull()?.chargeState == 1) 15_000 else 60_000)
                viewModel.loadCurrentChargingOnly()
            }
        }
    }

    val session = remember(sessionId, state.chargingSessions, samples.size) {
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.errorMessage.isNullOrBlank()) {
            item(key = "error") {
                NioCard(backgroundColor = colors.red.copy(alpha = 0.14f)) {
                    Text(state.errorMessage.orEmpty(), color = colors.red, style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    GlassButton(text = "重试", onClick = {
                        if (sessionId == null) viewModel.loadCurrentChargingOnly() else viewModel.loadSessionSamples(sessionId)
                    })
                }
            }
        }

        item(key = "summary") {
            NioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SummaryMetric("充入电量", (page?.energyKwh ?: session?.energyKwh)?.let { String.format(Locale.US, "%.2f kWh", it) } ?: "待计算", tokens.blue)
                    SummaryMetric("充电时长", durationMin?.let(::formatDurationMin) ?: "—", colors.textPrimary)
                    SummaryMetric("峰值功率", peakWatts?.let { String.format(Locale.US, "%.1f kW", it / 1_000.0) } ?: "—", tokens.violet, Alignment.End)
                }
            }
        }

        item(key = "metric") {
            GlassSegmented(
                options = ChargingMetric.entries.map { it.label },
                selectedIndex = ChargingMetric.entries.indexOf(metric),
                onSelected = {
                    metric = ChargingMetric.entries[it]
                    selectedIdx = -1
                }
            )
        }

        if (samples.size < 2 || validIndices.size < 2) {
            item(key = "empty") {
                NioCard {
                    Text(
                        text = if (state.isLoadingCharging) "正在读取采样曲线…" else "暂无足够的连续曲线采样点（至少需要 2 个点）",
                        color = colors.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    GlassButton(
                        text = "重新加载",
                        onClick = {
                            if (sessionId == null) viewModel.loadCurrentChargingOnly()
                            else viewModel.loadSessionSamples(sessionId)
                        }
                    )
                }
            }
        } else {
            val lineColor = when (metric) {
                ChargingMetric.SOC -> tokens.green
                ChargingMetric.POWER -> tokens.violet
                ChargingMetric.VOLTAGE -> tokens.blue
                ChargingMetric.CURRENT -> tokens.amber
            }
            item(key = "chart") {
                NioCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${metric.label}曲线",
                            color = colors.textPrimary,
                            style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        chosenSample?.let {
                            Text(
                                text = metric.format(it),
                                color = lineColor,
                                style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    CanvasChargingChart(
                        samples = samples,
                        validIndices = validIndices,
                        metric = metric,
                        lineColor = lineColor,
                        gridColor = colors.glassStroke,
                        selectedIndex = if (selectedIdx in samples.indices) selectedIdx else validIndices.last(),
                        onScrubIndex = { idx -> selectedIdx = idx }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "左右滑动曲线可查看任意时刻的点位数据",
                        color = colors.textSecondary,
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall
                    )
                }
            }

            chosenSample?.let { pt ->
                item(key = "point") {
                    NioCard {
                        NioSectionHeader(title = "点位明细", subtitle = formatIsoDateTime(pt.sampledAt))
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
private fun SummaryMetric(label: String, value: String, color: Color, align: Alignment.Horizontal = Alignment.Start) {
    Column(horizontalAlignment = align) {
        Text(label, color = LocalGlassColors.current.textSecondary, style = androidx.compose.material3.MaterialTheme.typography.labelSmall)
        Text(value, color = color, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun CanvasChargingChart(
    samples: List<VehicleChargingSample>,
    validIndices: List<Int>,
    metric: ChargingMetric,
    lineColor: Color,
    gridColor: Color,
    selectedIndex: Int,
    onScrubIndex: (Int) -> Unit
) {
    val points = remember(validIndices, metric) {
        validIndices.mapNotNull { idx ->
            metric.extract(samples[idx])?.takeIf { it.isFinite() }?.let { idx to it }
        }
    }
    if (points.size < 2) return

    val minVal = remember(points) { points.minOf { it.second } }
    val maxVal = remember(points) {
        val rawMax = points.maxOf { it.second }
        if (rawMax - minVal < 1e-3) minVal + 1.0 else rawMax
    }

    fun targetFromX(x: Float, width: Int): Int {
        val frac = (x / max(1, width).toFloat()).coerceIn(0f, 1f)
        val target = (frac * (points.size - 1)).roundToInt().coerceIn(0, points.lastIndex)
        return points[target].first
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(Color.Transparent, RoundedCornerShape(12.dp))
            .pointerInput(points.size) {
                detectTapGestures { offset -> onScrubIndex(targetFromX(offset.x, size.width)) }
            }
            .pointerInput(points.size) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onScrubIndex(targetFromX(change.position.x, size.width))
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 8.dp)
        ) {
            val w = size.width
            val h = size.height
            val denom = max(1, points.lastIndex).toFloat()

            for (step in 0..3) {
                val y = h * (step / 3f)
                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.5f)
            }

            fun mapOffset(position: Int, value: Double): Offset {
                val x = (position / denom) * w
                val normY = ((value - minVal) / (maxVal - minVal)).toFloat().coerceIn(0f, 1f)
                return Offset(x, h - normY * h)
            }

            val linePath = Path()
            val fillPath = Path()
            val first = mapOffset(0, points.first().second)
            linePath.moveTo(first.x, first.y)
            fillPath.moveTo(first.x, h)
            fillPath.lineTo(first.x, first.y)
            for (i in 1 until points.size) {
                val p0 = mapOffset(i - 1, points[i - 1].second)
                val p1 = mapOffset(i, points[i].second)
                val cx = (p0.x + p1.x) / 2f
                linePath.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                fillPath.cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
            val last = mapOffset(points.lastIndex, points.last().second)
            fillPath.lineTo(last.x, h)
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
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            val sel = points.indexOfFirst { it.first == selectedIndex }.takeIf { it >= 0 }
                ?: points.indexOfLast { it.first <= selectedIndex }.takeIf { it >= 0 }
                ?: 0
            val pt = mapOffset(sel, points[sel].second)
            drawLine(
                color = lineColor.copy(alpha = 0.45f),
                start = Offset(pt.x, 0f),
                end = Offset(pt.x, h),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
            )
            drawCircle(color = Color.White, radius = 7.dp.toPx(), center = pt)
            drawCircle(color = lineColor, radius = 4.dp.toPx(), center = pt)
        }
    }
}

private fun formatDurationMin(minutes: Int): String =
    if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分" else "$minutes 分钟"

internal fun formatIsoDateTime(iso: String): String = try {
    DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.getDefault())
        .withZone(ZoneId.systemDefault())
        .format(Instant.parse(iso))
} catch (_: Throwable) {
    iso.take(16).replace("T", " ")
}
