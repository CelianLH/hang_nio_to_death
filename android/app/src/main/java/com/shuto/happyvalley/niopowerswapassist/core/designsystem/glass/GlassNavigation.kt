package com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousCapsule

/**
 * iOS-style transparent navigation bar: centered inline title, optional glass
 * back button and one floating glass action capsule on the trailing edge.
 * Place it inside a Box and apply status-bar padding.
 */
@Composable
fun GlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backLabel: String? = null,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null
) {
    val colors = LocalGlassColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
    ) {
        if (onBack != null) {
            if (backLabel != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp)
                        .height(40.dp)
                        .background(colors.cardSurface.copy(alpha = 0.92f), ContinuousCapsule)
                        .border(1.dp, colors.cardStroke, ContinuousCapsule)
                        .clip(ContinuousCapsule)
                        .clickable(onClick = onBack)
                        .padding(horizontal = 15.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = backLabel,
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                GlassIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                    size = 40.dp,
                    tone = GlassButtonTone.Secondary,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp)
                )
            }
        } else if (navigationIcon != null) {
            Box(Modifier.align(Alignment.CenterStart).padding(start = 16.dp)) {
                navigationIcon()
            }
        }

        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 112.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                color = colors.textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (actions != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .height(44.dp)
                    .background(colors.cardSurface.copy(alpha = 0.92f), ContinuousCapsule)
                    .border(1.dp, colors.cardStroke, ContinuousCapsule)
                    .clip(ContinuousCapsule)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                content = actions
            )
        }
    }
}

@Composable
fun GlassTopAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = LocalGlassColors.current.textPrimary
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(ContinuousCapsule)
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
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(21.dp)
        )
    }
}

data class GlassTab(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon
)

/**
 * Floating four-tab bar with an animated glass selection pill.
 * Caller is responsible for navigationBarPadding().
 */
@Composable
fun GlassTabBar(
    tabs: List<GlassTab>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: BottomNavStyle = BottomNavStyle.LIQUID_GLASS
) {
    val colors = LocalGlassColors.current
    if (tabs.isEmpty()) return
    val backdrop = LocalGlassBackdrop.current
    val surfaceModifier = when (style) {
        BottomNavStyle.LIQUID_GLASS -> Modifier.liquidGlass(
            backdrop = backdrop,
            shape = ContinuousCapsule,
            fill = colors.glassFillStrong,
            tint = colors.accent.copy(alpha = 0.10f),
            blurRadius = 16.dp,
            lensHeight = 14.dp,
            lensAmount = 20.dp,
            shadow = colors.isDark
        )
        BottomNavStyle.BACKGROUND_BLUR -> Modifier.backgroundBlurGlass(
            backdrop = backdrop,
            shape = ContinuousCapsule,
            fill = colors.glassFillStrong,
            blurRadius = 18.dp,
            shadow = colors.isDark
        )
        BottomNavStyle.TRANSLUCENT -> Modifier
            .clip(ContinuousCapsule)
            .background(colors.cardSurface.copy(alpha = 0.88f), ContinuousCapsule)
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth(0.64f)
            .height(64.dp)
            .then(surfaceModifier)
            .border(1.dp, colors.cardStroke, ContinuousCapsule)
            .clip(ContinuousCapsule)
            .padding(5.dp)
    ) {
        val tabWidth = maxWidth / tabs.size
        val indicatorX by animateDpAsState(
            targetValue = tabWidth * selectedIndex.coerceIn(0, tabs.lastIndex).toFloat(),
            animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
            label = "tabIndicator"
        )
        Box(
            Modifier
                .offset(x = indicatorX)
                .width(tabWidth)
                .fillMaxHeight()
                .clip(ContinuousCapsule)
                .background(colors.accent.copy(alpha = 0.14f), ContinuousCapsule)
                .border(1.dp, colors.accent.copy(alpha = 0.22f), ContinuousCapsule)
        )
        Row(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                val tint by animateColorAsState(
                    targetValue = if (selected) colors.accent else colors.textSecondary,
                    label = "tabTint"
                )
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(ContinuousCapsule)
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            role = Role.Tab,
                            onClick = { onSelected(index) }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = tab.label,
                        color = tint,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun GlassFloatingActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalGlassColors.current
    Box(
        modifier = modifier
            .size(52.dp)
            .clip(ContinuousCapsule)
            .background(colors.accent, ContinuousCapsule)
            .border(1.dp, colors.accent.copy(alpha = 0.35f), ContinuousCapsule)
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}
