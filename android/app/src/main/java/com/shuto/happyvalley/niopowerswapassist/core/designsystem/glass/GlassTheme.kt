package com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.emptyBackdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.NioStyleTokens
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.ThemeMode

/**
 * Colour + material tokens for the Liquid Glass design language.
 *
 * The palette keeps the NIO blue/green accents of the original iOS client.
 * Refractive glass is reserved for navigation chrome and modal surfaces; cards
 * and controls use opaque/near-opaque surfaces for GPU performance.
 */
@Immutable
data class GlassColors(
    val isDark: Boolean,
    val canvas: Color,
    val canvasTop: Color,
    val canvasBottom: Color,
    val glowBlue: Color,
    val glowGreen: Color,
    val glowViolet: Color,
    val glowWarm: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val violet: Color,
    val graphite: Color,
    val climate: Color,
    val stationNight: Color,
    val glassFill: Color,
    val glassFillStrong: Color,
    val glassStroke: Color,
    val glassHighlight: Color,
    val scrim: Color,
    val navContainer: Color,
    val navIndicator: Color,
    val batteryLow: Color,
    val batteryMid: Color,
    val batteryHigh: Color,
    val cardSurface: Color,
    val cardSurfaceSecondary: Color,
    val cardStroke: Color
)

val DarkGlassColors = GlassColors(
    isDark = true,
    canvas = Color(0xFF0F1217),
    canvasTop = Color(0xFF0F1217),
    canvasBottom = Color(0xFF0F1217),
    glowBlue = Color(0xFF1F5E92),
    glowGreen = Color(0xFF14615A),
    glowViolet = Color(0xFF4A3178),
    glowWarm = Color(0xFF7A4A26),
    textPrimary = Color(0xFFF5F7FA),
    textSecondary = Color(0xFFAEB8C6),
    textTertiary = Color(0xFF7D8796),
    accent = Color(0xFF8FBDF2),
    accentSoft = Color(0xFF8CBDF5).copy(alpha = 0.16f),
    green = Color(0xFF73D19E),
    amber = Color(0xFFF2B563),
    red = Color(0xFFF57D75),
    violet = Color(0xFFBDA6F0),
    graphite = Color(0xFFC7D4E6),
    climate = Color(0xFF2E261F),
    stationNight = Color(0xFF212B3D),
    glassFill = Color(0x14FFFFFF),
    glassFillStrong = Color(0x24FFFFFF),
    glassStroke = Color(0x38FFFFFF),
    glassHighlight = Color(0x66FFFFFF),
    scrim = Color(0x99000000),
    navContainer = Color(0xFF10151C),
    navIndicator = Color(0xFF8CBDF5).copy(alpha = 0.18f),
    batteryLow = Color(0xFFFF7E76),
    batteryMid = Color(0xFFF4BC72),
    batteryHigh = Color(0xFF6FDCA8),
    cardSurface = Color(0xFF1C2027),
    cardSurfaceSecondary = Color(0xFF272D37),
    cardStroke = Color(0x16FFFFFF)
)

val LightGlassColors = GlassColors(
    isDark = false,
    canvas = Color(0xFFF4F5F6),
    canvasTop = Color(0xFFF4F5F6),
    canvasBottom = Color(0xFFF4F5F6),
    glowBlue = Color(0xFFB9D5F6),
    glowGreen = Color(0xFFC3EDDD),
    glowViolet = Color(0xFFDCCBF5),
    glowWarm = Color(0xFFF6DDBE),
    textPrimary = Color(0xFF12161C),
    textSecondary = Color(0xFF5C6675),
    textTertiary = Color(0xFF8B95A3),
    accent = Color(0xFF3D70B8),
    accentSoft = Color(0xFF2F6FC4).copy(alpha = 0.12f),
    green = Color(0xFF26855C),
    amber = Color(0xFFB86924),
    red = Color(0xFFBD3630),
    violet = Color(0xFF7563B0),
    graphite = Color(0xFF2B3647),
    climate = Color(0xFFFBF0DD),
    stationNight = Color(0xFF212B3D),
    glassFill = Color(0x66FFFFFF),
    glassFillStrong = Color(0x8FFFFFFF),
    glassStroke = Color(0xB3FFFFFF),
    glassHighlight = Color(0xFFFFFFFF),
    scrim = Color(0x66000000),
    navContainer = Color(0xFFFFFFFF),
    navIndicator = Color(0xFF2F6FC4).copy(alpha = 0.12f),
    batteryLow = Color(0xFFB83A34),
    batteryMid = Color(0xFFA8621D),
    batteryHigh = Color(0xFF227C58),
    cardSurface = Color(0xFFFFFFFF),
    cardSurfaceSecondary = Color(0xFFF1F2F5),
    cardStroke = Color(0x0E000000)
)

val LocalGlassColors = staticCompositionLocalOf { LightGlassColors }
val LocalGlassBackdrop = staticCompositionLocalOf<Backdrop> { emptyBackdrop() }

fun GlassColors.toStyleTokens(): NioStyleTokens = NioStyleTokens(
    isDark = isDark,
    canvas = canvas,
    surface = cardSurface,
    surfaceSecondary = cardSurfaceSecondary,
    hairline = cardStroke,
    cardShadowColor = if (isDark) Color.Transparent else Color.Black.copy(alpha = 0.06f),
    cardCornerRadius = 20.dp,
    cardBorderWidth = 1.dp,
    cardElevation = 0.dp,
    textPrimary = textPrimary,
    textSecondary = textSecondary,
    textTertiary = textTertiary,
    blue = accent,
    green = green,
    amber = amber,
    red = red,
    violet = violet,
    graphite = graphite,
    climate = climate,
    stationNight = stationNight,
    navContainer = navContainer,
    navIndicator = navIndicator
)

private val GlassTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 52.sp,
        letterSpacing = (-1.2).sp
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.8).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.4).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.3.sp
    )
)

@Composable
fun GlassTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (isDark) DarkGlassColors else LightGlassColors
    val backdrop = rememberLayerBackdrop()

    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = Color(0xFF06121F),
            secondary = colors.green,
            tertiary = colors.violet,
            error = colors.red,
            background = colors.canvas,
            onBackground = colors.textPrimary,
            surface = colors.canvasTop,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.glassFillStrong,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.glassStroke,
            outlineVariant = colors.glassStroke
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = Color.White,
            secondary = colors.green,
            tertiary = colors.violet,
            error = colors.red,
            background = colors.canvas,
            onBackground = colors.textPrimary,
            surface = colors.canvasTop,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.glassFillStrong,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.glassStroke,
            outlineVariant = colors.glassStroke
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        GlassBackground(
            backdrop = backdrop,
            colors = colors,
            modifier = Modifier.fillMaxSize()
        )
        CompositionLocalProvider(
            LocalGlassColors provides colors,
            LocalGlassBackdrop provides backdrop
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = GlassTypography,
                shapes = Shapes(
                    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                    small = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    medium = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                    large = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(34.dp)
                ),
                content = content
            )
        }
    }
}

/**
 * Full-screen ambient wallpaper sampled by every glass surface.
 *
 * It is intentionally low-contrast: the glass highlights and the content should
 * stay readable, while still giving the refraction something to bend.
 */
@Composable
fun GlassBackground(
    backdrop: LayerBackdrop,
    colors: GlassColors,
    modifier: Modifier = Modifier
) {
    // iOS uses a flat canvas; the system materials/glass are layered on top of it.
    Box(
        modifier = modifier
            .layerBackdrop(backdrop)
            .background(colors.canvas)
    )
}
