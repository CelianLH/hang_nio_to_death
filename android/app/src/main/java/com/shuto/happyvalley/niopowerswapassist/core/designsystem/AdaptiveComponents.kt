package com.shuto.happyvalley.niopowerswapassist.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unified container adapting automatically to [AppDesignStyle.CLASSIC] vs [AppDesignStyle.MATERIAL_YOU].
 */
@Composable
fun NioCard(
    modifier: Modifier = Modifier,
    backgroundColor: Color? = null,
    cornerRadius: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = LocalNioTokens.current
    val resolvedBg = backgroundColor ?: tokens.surface
    val resolvedRadius = cornerRadius ?: tokens.cardCornerRadius
    val shape = RoundedCornerShape(resolvedRadius)
    val border = if (tokens.cardBorderWidth > 0.dp && tokens.hairline != Color.Transparent) {
        BorderStroke(tokens.cardBorderWidth, tokens.hairline)
    } else null

    val cardModifier = modifier.fillMaxWidth()

    if (onClick == null) {
        Surface(
            modifier = cardModifier,
            shape = shape,
            color = resolvedBg,
            border = border,
            shadowElevation = tokens.cardElevation,
            tonalElevation = if (tokens.designStyle == AppDesignStyle.MATERIAL_YOU) 2.dp else 0.dp
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "cardScale"
    )

    Surface(
        modifier = cardModifier
            .scale(scale)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = shape,
        color = resolvedBg,
        border = border,
        shadowElevation = tokens.cardElevation,
        tonalElevation = if (tokens.designStyle == AppDesignStyle.MATERIAL_YOU) 2.dp else 0.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun NioSectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val tokens = LocalNioTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.textPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun NioStatusPill(
    text: String,
    tint: Color,
    icon: ImageVector? = null,
    pulsing: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tokens = LocalNioTokens.current
    val bg by animateColorAsState(
        targetValue = if (tokens.designStyle == AppDesignStyle.CLASSIC) {
            tint.copy(alpha = if (tokens.isDark) 0.18f else 0.12f)
        } else {
            tint.copy(alpha = 0.16f)
        },
        label = "pillBg"
    )
    val surfaceModifier = modifier.height(28.dp).let { base ->
        if (onClick != null) base.clip(CircleShape).clickable(onClick = onClick) else base
    }
    Surface(
        modifier = surfaceModifier,
        shape = CircleShape,
        color = bg,
        border = if (tokens.designStyle == AppDesignStyle.CLASSIC) {
            BorderStroke(1.dp, tint.copy(alpha = 0.25f))
        } else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
        ) {
            if (pulsing) {
                LivePulseDot(color = tint, isPulsing = true, size = 6.dp)
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tint,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun NioMetricRow(
    label: String,
    value: String,
    valueColor: Color = LocalNioTokens.current.textPrimary,
    icon: ImageVector? = null
) {
    val tokens = LocalNioTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tokens.textSecondary,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.textSecondary,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun LivePulseDot(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 7.dp,
    isPulsing: Boolean = true
) {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseFractionState = infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseScale"
    )
    val pulseAlphaState = infiniteTransition.animateFloat(
        initialValue = 0.7f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulseAlpha"
    )

    Box(
        modifier = modifier.size(size * 2.1f),
        contentAlignment = Alignment.Center
    ) {
        if (isPulsing) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = color.copy(alpha = pulseAlphaState.value * 0.45f),
                    radius = (size.toPx() / 2f) * pulseFractionState.value
                )
            }
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/**
 * Clockwise progress ring sweeping from 12 o'clock (-90 deg), mirroring IconHoldProgressRing in Theme.swift.
 */
@Composable
fun IconHoldProgressRing(
    progress: Float,
    isVisible: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 3.5.dp,
    cornerRadius: Dp? = null
) {
    val alpha by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = tween(160),
        label = "ringAlpha"
    )
    if (alpha <= 0.01f) return

    val clamped = progress.coerceIn(0f, 1f)
    Canvas(modifier = modifier) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        if (cornerRadius == null) {
            drawCircle(
                color = color.copy(alpha = 0.22f * alpha),
                radius = (size.minDimension / 2f) - inset,
                style = Stroke(width = strokePx)
            )
            drawArc(
                color = color.copy(alpha = alpha),
                startAngle = -90f,
                sweepAngle = 360f * clamped,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        } else {
            val r = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
            drawRoundRect(
                color = color.copy(alpha = 0.22f * alpha),
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = strokePx)
            )
            drawArc(
                color = color.copy(alpha = alpha),
                startAngle = -90f,
                sweepAngle = 360f * clamped,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
        }
    }
}

/**
 * Supports quick tap (confirm dialog) and press-and-hold direct execution (100ms grace + 850ms hold),
 * faithfully reproducing HoldToExecuteButton from NIOPowerSwapAssist/Theme.swift.
 */
@Composable
fun HoldToExecuteBox(
    modifier: Modifier = Modifier,
    holdEnabled: Boolean = true,
    enabled: Boolean = true,
    graceMs: Long = 100L,
    holdDurationMs: Long = 850L,
    onTap: () -> Unit,
    onLongPressComplete: () -> Unit,
    content: @Composable BoxScope.(progress: Float, isHolding: Boolean) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var isPressed by remember { mutableStateOf(false) }
    var isHolding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "holdScale"
    )

    Box(
        modifier = modifier
            .scale(scale)
            .pointerInput(enabled, holdEnabled, onTap, onLongPressComplete) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        isPressed = true
                        progress = 0f
                        isHolding = false
                        var holdJob: Job? = null
                        var completed = false
                        if (holdEnabled) {
                            holdJob = scope.launch {
                                delay(graceMs)
                                isHolding = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val frameMs = 16L
                                val start = System.currentTimeMillis()
                                while (true) {
                                    val elapsed = (System.currentTimeMillis() - start).toFloat()
                                    val p = (elapsed / holdDurationMs.toFloat()).coerceIn(0f, 1f)
                                    progress = p
                                    if (p >= 1f) {
                                        completed = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onLongPressComplete()
                                        delay(220)
                                        isHolding = false
                                        progress = 0f
                                        break
                                    }
                                    delay(frameMs)
                                }
                            }
                        }
                        val released = tryAwaitRelease()
                        isPressed = false
                        holdJob?.cancel()
                        if (!completed) {
                            val enteredHold = isHolding
                            isHolding = false
                            progress = 0f
                            if (released && !enteredHold) {
                                onTap()
                            }
                        }
                    }
                )
            }
    ) {
        content(progress, isHolding)
    }
}

@Composable
fun StyleQuickTogglePill(
    currentStyle: AppDesignStyle,
    onToggle: () -> Unit
) {
    val tokens = LocalNioTokens.current
    val label = if (currentStyle == AppDesignStyle.CLASSIC) "经典" else "Material"
    Surface(
        modifier = Modifier.clip(CircleShape).clickable(onClick = onToggle),
        shape = CircleShape,
        color = tokens.surfaceSecondary,
        border = if (tokens.cardBorderWidth > 0.dp) BorderStroke(1.dp, tokens.hairline) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Palette,
                contentDescription = "切换界面风格",
                tint = tokens.blue,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = tokens.textPrimary
            )
        }
    }
}
