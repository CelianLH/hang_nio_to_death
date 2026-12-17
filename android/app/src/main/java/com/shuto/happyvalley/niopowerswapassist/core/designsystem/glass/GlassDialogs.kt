package com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass

import com.shuto.happyvalley.niopowerswapassist.core.designsystem.InAppToastHost
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * A fully custom glass dialog. It uses a private backdrop containing a soft
 * gradient so the refraction still works in a separate dialog window while the
 * real app remains visible through the scrim.
 */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    confirmText: String = "确定",
    onConfirm: (() -> Unit)? = null,
    dismissText: String? = "取消",
    onDismiss: (() -> Unit)? = null,
    destructive: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalGlassColors.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.scrim.copy(alpha = if (colors.isDark) 0.46f else 0.24f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest
                )
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                GlassPanel(
                        modifier = modifier
                            .widthIn(max = 440.dp)
                            .fillMaxWidth(),
                        shape = ContinuousRoundedRectangle(28.dp),
                        fill = colors.cardSurface,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                    ) {
                        Column(
                            Modifier
                                .heightIn(max = 620.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp)
                        ) {
                            Text(
                                text = title,
                                color = colors.textPrimary,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    color = colors.textSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(top = 5.dp)
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            content()
                            Spacer(Modifier.height(22.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (dismissText != null) {
                                    GlassButton(
                                        text = dismissText,
                                        onClick = {
                                            onDismiss?.invoke() ?: onDismissRequest()
                                        },
                                        modifier = Modifier.weight(1f),
                                        tone = GlassButtonTone.Secondary,
                                        height = 48.dp
                                    )
                                }
                                if (onConfirm != null || dismissText == null) {
                                    GlassButton(
                                        text = confirmText,
                                        onClick = {
                                            onConfirm?.invoke() ?: onDismissRequest()
                                        },
                                        modifier = Modifier.weight(1f),
                                        tone = if (destructive) GlassButtonTone.Danger else GlassButtonTone.Primary,
                                        height = 48.dp
                                    )
                                }
                            }
                        }
                    }
            }
        }
    }
}

/** A glass bottom sheet with drag-to-dismiss and a private backdrop. */
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalGlassColors.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val maxHeight = with(density) { (configuration.screenHeightDp * 0.9f).dp }
    val dragOffset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val dismissThreshold = with(density) { 96.dp.toPx() }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.scrim.copy(alpha = if (colors.isDark) 0.42f else 0.22f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissRequest
                    )
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentAlignment = Alignment.BottomCenter
            ) {
                GlassPanel(
                        modifier = modifier
                            .fillMaxWidth()
                            .graphicsLayer { translationY = dragOffset.value },
                        shape = ContinuousRoundedRectangle(28.dp),
                        fill = colors.cardSurface,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .pointerInput(Unit) {
                                    detectVerticalDragGestures(
                                        onDragStart = { },
                                        onDragEnd = {
                                            if (dragOffset.value > dismissThreshold) {
                                                onDismissRequest()
                                            } else {
                                                scope.launch {
                                                    dragOffset.animateTo(
                                                        0f,
                                                        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
                                                    )
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch { dragOffset.animateTo(0f) }
                                        }
                                    ) { _, amount ->
                                        scope.launch {
                                            dragOffset.snapTo((dragOffset.value + amount).coerceAtLeast(0f))
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .width(38.dp)
                                    .height(5.dp)
                                    .clip(ContinuousCapsule)
                                    .background(colors.textTertiary.copy(alpha = 0.45f))
                            )
                        }
                        Column(
                            Modifier
                                .heightIn(max = maxHeight)
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 24.dp)
                                .navigationBarsPadding(),
                            content = content
                        )
                    }
            }
            InAppToastHost(modifier = Modifier.matchParentSize())
        }
    }
}

/** Small glass confirmation dialog used for one-shot / destructive actions. */
@Composable
fun GlassConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    dismissText: String = "取消",
    destructive: Boolean = false
) {
    GlassDialog(
        onDismissRequest = onDismissRequest,
        title = title,
        confirmText = confirmText,
        onConfirm = onConfirm,
        dismissText = dismissText,
        onDismiss = onDismissRequest,
        destructive = destructive
    ) {
        Text(
            text = message,
            color = LocalGlassColors.current.textSecondary,
            fontSize = 14.sp,
            lineHeight = 21.sp
        )
    }
}
