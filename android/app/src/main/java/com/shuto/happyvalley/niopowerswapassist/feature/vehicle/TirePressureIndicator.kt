package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.LocalNioTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleDashboardUi
import com.shuto.happyvalley.niopowerswapassist.core.domain.WheelTireInfo
import java.util.Locale

/**
 * Compact I-beam ("工") wheel layout showing tire pressure and temperature
 * for all four wheels. The values use the same units/rounding as NIO's
 * official VehicleTireTemperatureTextView: bar (one decimal) and Celsius.
 *
 * Values live in the left/right columns and never cover the schematic. The
 * center column explicitly marks the front (车头) and rear (车尾) ends.
 */
@Composable
fun TirePressureIndicator(
    dash: VehicleDashboardUi,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalNioTokens.current
    val colors = LocalGlassColors.current
    Box(
        modifier = modifier
            .wrapContentWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(12.dp))
            // The user requested a 30% opacity card.
            .background(colors.cardSurface.copy(alpha = 0.30f))
            .padding(4.dp)
    ) {
        Row(
            modifier = Modifier.wrapContentWidth().fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(
                modifier = Modifier.wrapContentWidth().fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                TireWheelValue(dash.tireFrontLeft, Alignment.End)
                TireWheelValue(dash.tireRearLeft, Alignment.End)
            }

            Column(
                modifier = Modifier.width(32.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "车头",
                    color = tokens.textSecondary,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    maxLines = 1,
                )
                Canvas(
                    modifier = Modifier
                        .width(30.dp)
                        .height(24.dp)
                ) {
                    val railColor = tokens.textTertiary.copy(alpha = 0.58f)
                    val wheelInset = 3.5.dp.toPx()
                    val topRailY = 5.dp.toPx()
                    val bottomRailY = size.height - 5.dp.toPx()
                    val leftX = wheelInset
                    val rightX = size.width - wheelInset
                    val centerX = size.width / 2f
                    val stroke = 1.dp.toPx()

                    // 工字：上横梁（车头）、下横梁（车尾）、中间竖梁。
                    drawLine(
                        color = railColor,
                        start = Offset(leftX, topRailY),
                        end = Offset(rightX, topRailY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = railColor,
                        start = Offset(leftX, bottomRailY),
                        end = Offset(rightX, bottomRailY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = railColor,
                        start = Offset(centerX, topRailY),
                        end = Offset(centerX, bottomRailY),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )

                    val wheelWidth = 5.dp.toPx()
                    val wheelHeight = 9.dp.toPx()
                    val wheelFill = tokens.textSecondary.copy(alpha = 0.26f)
                    val wheelStroke = tokens.textTertiary.copy(alpha = 0.55f)
                    listOf(
                        Offset(leftX, topRailY),
                        Offset(rightX, topRailY),
                        Offset(leftX, bottomRailY),
                        Offset(rightX, bottomRailY),
                    ).forEach { center ->
                        val topLeft = Offset(center.x - wheelWidth / 2f, center.y - wheelHeight / 2f)
                        val wheelSize = Size(wheelWidth, wheelHeight)
                        drawRoundRect(
                            color = wheelFill,
                            topLeft = topLeft,
                            size = wheelSize,
                            cornerRadius = CornerRadius(2.dp.toPx()),
                        )
                        drawRoundRect(
                            color = wheelStroke,
                            topLeft = topLeft,
                            size = wheelSize,
                            cornerRadius = CornerRadius(2.dp.toPx()),
                            style = Stroke(stroke),
                        )
                    }
                }
                Text(
                    text = "车尾",
                    color = tokens.textSecondary,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    maxLines = 1,
                )
            }

            Column(
                modifier = Modifier.wrapContentWidth().fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.Start,
            ) {
                TireWheelValue(dash.tireFrontRight, Alignment.Start)
                TireWheelValue(dash.tireRearRight, Alignment.Start)
            }
        }
    }
}

@Composable
private fun TireWheelValue(info: WheelTireInfo?, alignment: Alignment.Horizontal) {
    val tokens = LocalNioTokens.current
    val pressureColor = when {
        info?.pressureAlarm == true -> tokens.red
        info?.pressureBar == null -> tokens.textTertiary
        else -> tokens.textPrimary
    }
    val temperatureColor = when {
        info?.temperatureAlarm == true -> tokens.red
        info?.temperatureC == null -> tokens.textTertiary
        else -> tokens.textSecondary
    }
    Column(
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Text(
            text = tirePressureText(info),
            color = pressureColor,
            fontSize = 9.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Text(
            text = tireTemperatureText(info),
            color = temperatureColor,
            fontSize = 8.sp,
            lineHeight = 9.sp,
            maxLines = 1,
        )
    }
}

private fun tirePressureText(info: WheelTireInfo?): String {
    val pressure = info?.pressureBar?.takeIf { it != Float.MIN_VALUE && it.isFinite() }
        ?: return "--"
    return String.format(Locale.US, "%.1fbar", pressure.coerceAtLeast(0f))
}

private fun tireTemperatureText(info: WheelTireInfo?): String {
    val temperature = info?.temperatureC?.takeIf { it != Int.MIN_VALUE } ?: return "--"
    return "${temperature.coerceIn(-50, 205)}℃"
}
