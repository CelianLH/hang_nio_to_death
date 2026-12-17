package com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** A rounded glass panel. The default shape is a 28dp continuous rounded rectangle. */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = ContinuousRoundedRectangle(28.dp),
    fill: Color = LocalGlassColors.current.cardSurface,
    tint: Color = Color.Transparent,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalGlassColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 0.987f else 1f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
        label = "glassPanelScale"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayerScale(scale)
            .clip(shape)
            .background(fill, shape)
            .then(
                if (tint != Color.Transparent) {
                    Modifier.background(
                        tint.copy(alpha = if (tint.alpha < 1f) tint.alpha else 0.22f),
                        shape
                    )
                } else Modifier
            )
            .border(1.dp, colors.cardStroke, shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else Modifier
            )
            .padding(contentPadding)
    ) {
        Column(content = content)
    }
}

/**
 * Generic rounded solid box used for small tiles, map controls and status pills.
 * It intentionally has no backdrop/lens effect: nesting dozens of refractive
 * surfaces per screen is the main source of Android GPU jank.
 */
@Composable
fun GlassBox(
    modifier: Modifier = Modifier,
    shape: Shape = ContinuousRoundedRectangle(28.dp),
    fill: Color = LocalGlassColors.current.cardSurface,
    tint: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(fill, shape)
            .then(
                if (tint != Color.Transparent) {
                    Modifier.background(
                        tint.copy(alpha = if (tint.alpha < 1f) tint.alpha else 0.22f),
                        shape
                    )
                } else Modifier
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else Modifier
            ),
        contentAlignment = contentAlignment,
        content = content
    )
}

/** Shared glass recipe used by every surface in the app. */
fun Modifier.liquidGlass(
    backdrop: Backdrop,
    shape: Shape,
    fill: Color,
    tint: Color = Color.Transparent,
    blurRadius: Dp = 18.dp,
    lensHeight: Dp = 18.dp,
    lensAmount: Dp = 28.dp,
    shadow: Boolean = false,
    highlightAlpha: Float = 0.9f,
    innerShadowAlpha: Float = 0.22f,
    onDrawSurfaceExtra: (DrawScope.() -> Unit)? = null
): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = {
        vibrancy()
        blur(blurRadius.toPx())
        if (shape is androidx.compose.foundation.shape.CornerBasedShape) {
            lens(
                refractionHeight = lensHeight.toPx(),
                refractionAmount = lensAmount.toPx(),
                depthEffect = true,
                chromaticAberration = true
            )
        }
    },
    highlight = {
        Highlight(
            width = 1.dp,
            blurRadius = 1.25.dp,
            alpha = highlightAlpha
        )
    },
    shadow = if (shadow) {
        {
            Shadow(
                radius = 26.dp,
                offset = androidx.compose.ui.unit.DpOffset(0.dp, 12.dp),
                color = Color.Black.copy(alpha = if (fill.alpha > 0.5f) 0.10f else 0.16f)
            )
        }
    } else null,
    innerShadow = {
        InnerShadow(
            radius = 14.dp,
            offset = androidx.compose.ui.unit.DpOffset(0.dp, 8.dp),
            color = Color.Black.copy(alpha = 0.08f),
            alpha = innerShadowAlpha
        )
    },
    onDrawSurface = {
        drawRect(fill)
        if (tint != Color.Transparent) {
            drawRect(tint.copy(alpha = if (tint.alpha < 1f) tint.alpha else 0.22f))
        }
        // Top specular sheen.
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (fill.alpha < 0.2f) 0.055f else 0.14f),
                0.55f to Color.Transparent
            )
        )
        onDrawSurfaceExtra?.invoke(this)
    }
)

/** Blur-only backdrop surface for the bottom navigation style setting. */
fun Modifier.backgroundBlurGlass(
    backdrop: Backdrop,
    shape: Shape,
    fill: Color,
    tint: Color = Color.Transparent,
    blurRadius: Dp = 18.dp,
    shadow: Boolean = false,
    highlightAlpha: Float = 0.8f,
    innerShadowAlpha: Float = 0.18f
): Modifier = drawBackdrop(
    backdrop = backdrop,
    shape = { shape },
    effects = {
        vibrancy()
        blur(blurRadius.toPx())
    },
    highlight = {
        Highlight(width = 1.dp, blurRadius = 1.25.dp, alpha = highlightAlpha)
    },
    shadow = if (shadow) {
        {
            Shadow(
                radius = 24.dp,
                offset = androidx.compose.ui.unit.DpOffset(0.dp, 10.dp),
                color = Color.Black.copy(alpha = if (fill.alpha > 0.5f) 0.10f else 0.15f)
            )
        }
    } else null,
    innerShadow = {
        InnerShadow(
            radius = 14.dp,
            offset = androidx.compose.ui.unit.DpOffset(0.dp, 8.dp),
            color = Color.Black.copy(alpha = 0.07f),
            alpha = innerShadowAlpha
        )
    },
    onDrawSurface = {
        drawRect(fill)
        if (tint != Color.Transparent) {
            drawRect(tint.copy(alpha = if (tint.alpha < 1f) tint.alpha else 0.22f))
        }
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = if (fill.alpha < 0.2f) 0.05f else 0.10f),
                0.55f to Color.Transparent
            )
        )
    }
)

private fun Modifier.graphicsLayerScale(scale: Float): Modifier =
    this.then(
        Modifier.graphicsLayerCompat {
            scaleX = scale
            scaleY = scale
        }
    )

private fun Modifier.graphicsLayerCompat(block: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit): Modifier =
    this.graphicsLayer(block = block)

// ---------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------

enum class GlassButtonTone { Primary, Secondary, Danger, Ghost, Success }

@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: GlassButtonTone = GlassButtonTone.Secondary,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    shape: Shape = ContinuousCapsule,
    height: Dp = 50.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    content: @Composable RowScope.() -> Unit
) {
    val colors = LocalGlassColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed) 0.965f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "glassButtonScale"
    )
    val fill = when (tone) {
        GlassButtonTone.Primary -> colors.accent.copy(alpha = if (enabled) 1f else 0.42f)
        GlassButtonTone.Success -> colors.green.copy(alpha = if (enabled) 1f else 0.42f)
        GlassButtonTone.Danger -> colors.red.copy(alpha = if (enabled) 1f else 0.42f)
        GlassButtonTone.Secondary -> colors.cardSurfaceSecondary.copy(alpha = if (enabled) 1f else 0.45f)
        GlassButtonTone.Ghost -> Color.Transparent
    }
    val contentColor = when (tone) {
        GlassButtonTone.Primary -> if (colors.isDark) Color(0xFF05131F) else Color.White
        GlassButtonTone.Success -> Color.White
        GlassButtonTone.Danger -> Color.White
        GlassButtonTone.Secondary -> colors.textPrimary
        GlassButtonTone.Ghost -> colors.accent
    }
    val borderColor = when (tone) {
        GlassButtonTone.Secondary -> colors.cardStroke
        GlassButtonTone.Primary -> colors.accent.copy(alpha = 0.35f)
        GlassButtonTone.Success -> colors.green.copy(alpha = 0.35f)
        GlassButtonTone.Danger -> colors.red.copy(alpha = 0.35f)
        GlassButtonTone.Ghost -> Color.Transparent
    }
    Row(
        modifier = modifier
            .height(height)
            .graphicsLayerScale(if (enabled) scale else 1f)
            .clip(shape)
            .background(
                if (tone == GlassButtonTone.Primary || tone == GlassButtonTone.Danger || tone == GlassButtonTone.Success) {
                    Brush.linearGradient(
                        listOf(fill, fill.copy(alpha = fill.alpha * 0.86f))
                    )
                } else {
                    Brush.linearGradient(listOf(fill, fill))
                },
                shape
            )
            .border(1.dp, borderColor, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides if (enabled) contentColor else contentColor.copy(alpha = 0.42f)) {
            if (leadingIcon != null) {
                Icon(leadingIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            content()
        }
    }
}

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: GlassButtonTone = GlassButtonTone.Secondary,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    shape: Shape = ContinuousCapsule,
    height: Dp = 50.dp
) {
    GlassButton(
        onClick = onClick,
        modifier = modifier,
        tone = tone,
        enabled = enabled,
        leadingIcon = leadingIcon,
        shape = shape,
        height = height
    ) {
        Text(
            text = text,
            style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GlassTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LocalGlassColors.current.accent
) {
    Box(
        modifier = modifier
            .clip(ContinuousCapsule)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) color else color.copy(alpha = 0.4f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 42.dp,
    tone: GlassButtonTone = GlassButtonTone.Secondary,
    tint: Color = LocalGlassColors.current.textPrimary
) {
    val colors = LocalGlassColors.current
    val fill = when (tone) {
        GlassButtonTone.Primary -> colors.accent.copy(alpha = if (enabled) 1f else 0.4f)
        GlassButtonTone.Success -> colors.green.copy(alpha = if (enabled) 1f else 0.4f)
        GlassButtonTone.Danger -> colors.red.copy(alpha = if (enabled) 1f else 0.4f)
        else -> colors.cardSurfaceSecondary.copy(alpha = if (enabled) 1f else 0.45f)
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .border(
                1.dp,
                if (tone == GlassButtonTone.Secondary) colors.cardStroke else Color.Transparent,
                CircleShape
            )
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) {
                if (tone == GlassButtonTone.Primary || tone == GlassButtonTone.Danger) Color.White else tint
            } else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(20.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// Chips / segmented control / badges
// ---------------------------------------------------------------------------

@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    enabled: Boolean = true,
    accent: Color = LocalGlassColors.current.accent
) {
    val colors = LocalGlassColors.current
    val fill = if (selected) accent.copy(alpha = 0.14f) else colors.cardSurfaceSecondary
    val contentColor = when {
        !enabled -> colors.textTertiary.copy(alpha = 0.5f)
        selected -> accent
        else -> colors.textSecondary
    }
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(ContinuousCapsule)
            .background(fill, ContinuousCapsule)
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.28f) else colors.cardStroke,
                ContinuousCapsule
            )
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = contentColor, modifier = Modifier.size(14.dp))
        }
        Text(
            text = text,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun GlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val colors = LocalGlassColors.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(ContinuousCapsule)
            .background(colors.cardSurfaceSecondary, ContinuousCapsule)
            .border(1.dp, colors.cardStroke, ContinuousCapsule)
            .padding(4.dp)
    ) {
        val tabWidth = maxWidth / options.size
        val indicatorX by animateDpAsState(
            targetValue = tabWidth * selectedIndex.coerceIn(0, options.lastIndex).toFloat(),
            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
            label = "segmentedX"
        )
        Box(
            Modifier
                .offset(x = indicatorX)
                .width(tabWidth)
                .height(38.dp)
                .clip(ContinuousCapsule)
                .background(colors.cardSurface, ContinuousCapsule)
                .border(1.dp, colors.cardStroke, ContinuousCapsule)
        )
        Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(ContinuousCapsule)
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            role = Role.Button,
                            onClick = { onSelected(index) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.textPrimary else colors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun GlassBadge(
    text: String,
    tint: Color = LocalGlassColors.current.accent,
    icon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .height(25.dp)
            .clip(ContinuousCapsule)
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(12.dp))
        Text(text, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------
// Inputs
// ---------------------------------------------------------------------------

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    leadingIcon: ImageVector? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 6,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    textStyle: TextStyle = TextStyle(fontSize = 15.sp),
    shape: Shape = ContinuousRoundedRectangle(18.dp)
) {
    val colors = LocalGlassColors.current
    val topColor = if (isError) colors.red else colors.textTertiary
    Column(modifier = modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = topColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.cardSurfaceSecondary, shape)
                .border(1.dp, if (isError) colors.red.copy(alpha = 0.55f) else colors.cardStroke, shape)
                .padding(horizontal = 15.dp, vertical = if (singleLine) 14.dp else 12.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    leadingIcon,
                    contentDescription = null,
                    tint = colors.textTertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = if (singleLine) 20.dp else 48.dp),
                enabled = enabled,
                textStyle = textStyle.copy(color = if (enabled) colors.textPrimary else colors.textTertiary),
                cursorBrush = SolidColor(colors.accent),
                singleLine = singleLine,
                minLines = minLines,
                maxLines = maxLines,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                visualTransformation = visualTransformation,
                decorationBox = { innerTextField ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                color = colors.textTertiary.copy(alpha = 0.85f),
                                fontSize = textStyle.fontSize,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (trailingIcon != null) trailingIcon()
        }
    }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = LocalGlassColors.current
    val haptic = LocalHapticFeedback.current
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "switchProgress"
    )
    val trackFill = if (checked) colors.accent else colors.textTertiary.copy(alpha = 0.35f)
    Box(
        modifier = modifier
            .width(54.dp)
            .height(32.dp)
            .clip(ContinuousCapsule)
            .background(if (enabled) trackFill else trackFill.copy(alpha = 0.45f), ContinuousCapsule)
            .border(1.dp, colors.cardStroke, ContinuousCapsule)
            .semantics {
                toggleableState = if (checked) ToggleableState.On else ToggleableState.Off
            }
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Switch
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .offset(x = (progress * 22).dp)
                .size(26.dp)
                .shadow(3.dp, CircleShape)
                .background(Color.White, CircleShape)
        )
    }
}

@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val colors = LocalGlassColors.current
    val range = (valueRange.endInclusive - valueRange.start).takeIf { it != 0f } ?: 1f
    val fraction = ((value - valueRange.start) / range).coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange, 0)
                if (enabled) {
                    setProgress { target ->
                        onValueChange(target.coerceIn(valueRange))
                        true
                    }
                }
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        widthPx = size.width.toFloat()
                        if (widthPx > 0f) {
                            val next = valueRange.start + range * (offset.x / widthPx).coerceIn(0f, 1f)
                            onValueChange(next)
                        }
                    },
                    onDragEnd = { onValueChangeFinished?.invoke() },
                    onDragCancel = { onValueChangeFinished?.invoke() }
                ) { change, _ ->
                    change.consume()
                    if (widthPx > 0f) {
                        val next = valueRange.start + range * (change.position.x / widthPx).coerceIn(0f, 1f)
                        onValueChange(next)
                    }
                }
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    widthPx = size.width.toFloat()
                    if (widthPx > 0f) {
                        val next = valueRange.start + range * (offset.x / widthPx).coerceIn(0f, 1f)
                        onValueChange(next)
                        onValueChangeFinished?.invoke()
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
    ) {
        val trackHeight = 10.dp
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackTop = cy - trackHeight.toPx() / 2f
            val radius = CornerRadius(trackHeight.toPx() / 2f, trackHeight.toPx() / 2f)
            drawRoundRect(
                color = colors.glassFillStrong,
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight.toPx()),
                cornerRadius = radius
            )
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(colors.accent.copy(alpha = 0.65f), colors.accent)
                ),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width * fraction, trackHeight.toPx()),
                cornerRadius = radius
            )
            val thumbX = (size.width * fraction).coerceIn(13.dp.toPx(), size.width - 13.dp.toPx())
            drawCircle(
                color = colors.accent.copy(alpha = 0.22f),
                radius = 15.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = Color.White,
                radius = 11.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = colors.accent.copy(alpha = 0.35f),
                radius = 11.dp.toPx(),
                center = Offset(thumbX, cy),
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Progress / dividers / labels
// ---------------------------------------------------------------------------

@Composable
fun GlassProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    tint: Color = LocalGlassColors.current.accent,
    height: Dp = 7.dp
) {
    val colors = LocalGlassColors.current
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(450),
        label = "glassProgress"
    )
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = colors.glassFillStrong, size = size, cornerRadius = r)
        if (animated > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(tint.copy(alpha = 0.55f), tint)
                ),
                size = Size(size.width * animated, size.height),
                cornerRadius = r
            )
        }
    }
}

@Composable
fun GlassDivider(
    modifier: Modifier = Modifier,
    color: Color = LocalGlassColors.current.glassStroke
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, color, Color.Transparent)
                )
            )
    )
}

@Composable
fun GlassSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = LocalGlassColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 1.dp)
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

// ---------------------------------------------------------------------------
// Pull to refresh
// ---------------------------------------------------------------------------

@Composable
fun GlassPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val threshold = with(density) { 64.dp.toPx() }
    val maxPull = with(density) { 128.dp.toPx() }
    // A plain state is mutated synchronously from the nested-scroll callback.
    // The previous Animatable + coroutine-per-event path caused a coroutine
    // and state transaction for every pointer move while pulling.
    val pull = remember { mutableFloatStateOf(0f) }

    val connection = remember(threshold, maxPull, isRefreshing) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && !isRefreshing) {
                    pull.floatValue = (pull.floatValue + available.y * 0.55f).coerceIn(0f, maxPull)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (!isRefreshing && pull.floatValue > threshold * 0.7f) {
                    pull.floatValue = threshold
                    onRefresh()
                } else {
                    pull.floatValue = 0f
                }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }

    LaunchedEffect(isRefreshing) {
        pull.floatValue = if (isRefreshing) threshold else 0f
    }

    Box(modifier = modifier.nestedScroll(connection)) {
        content()
        // Only the tiny orb reads the pull state. The list content must not
        // be invalidated for every pointer move.
        RefreshOrbHost(offset = pull, threshold = threshold, isRefreshing = isRefreshing)
    }
}

@Composable
private fun BoxScope.RefreshOrbHost(
    offset: State<Float>,
    threshold: Float,
    isRefreshing: Boolean
) {
    val visible by remember { derivedStateOf { isRefreshing || offset.value > threshold * 0.05f } }
    if (!visible) return
    val progress = (offset.value / threshold).coerceIn(0f, 1.4f)
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .padding(top = 8.dp)
            .offset { IntOffset(0, (offset.value - threshold).roundToInt().coerceAtLeast(-threshold.roundToInt())) }
            .size(42.dp)
    ) {
        GlassRefreshOrb(
            progress = progress,
            refreshing = isRefreshing,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun GlassRefreshOrb(
    progress: Float,
    refreshing: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalGlassColors.current
    val spin = remember { Animatable(0f) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            while (true) {
                spin.animateTo(spin.value + 360f, tween(900, easing = androidx.compose.animation.core.LinearEasing))
            }
        } else {
            spin.snapTo(0f)
        }
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(colors.cardSurface, CircleShape)
            .border(1.dp, colors.cardStroke, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (refreshing) {
                rotate(spin.value) {
                    val stroke = 2.dp.toPx()
                    drawArc(
                        color = colors.accent,
                        startAngle = -90f,
                        sweepAngle = 250f,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    )
                }
            } else {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = 7.dp.toPx()
                drawLine(
                    color = colors.accent,
                    start = Offset(cx, cy - r),
                    end = Offset(cx, cy + r),
                    strokeWidth = 2.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
                drawLine(
                    color = colors.accent,
                    start = Offset(cx - r * 0.8f, cy + r * 0.2f),
                    end = Offset(cx, cy + r),
                    strokeWidth = 2.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
                drawLine(
                    color = colors.accent,
                    start = Offset(cx + r * 0.8f, cy + r * 0.2f),
                    end = Offset(cx, cy + r),
                    strokeWidth = 2.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            }
        }
    }
}
