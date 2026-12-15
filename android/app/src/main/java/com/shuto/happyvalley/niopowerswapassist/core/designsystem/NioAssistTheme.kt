package com.shuto.happyvalley.niopowerswapassist.core.designsystem

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

val LocalNioTokens = staticCompositionLocalOf { ClassicPalette.tokens(isDark = false) }
val LocalDesignStyle = staticCompositionLocalOf { AppDesignStyle.CLASSIC }

private val MaterialFallbackLight = lightColorScheme(
    primary = Color(0xFF1F5FA9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3D),
    secondary = Color(0xFF286B55),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFADEED4),
    onSecondaryContainer = Color(0xFF002116),
    tertiary = Color(0xFF6650A4),
    background = Color(0xFFF6F8FC),
    onBackground = Color(0xFF181C23),
    surface = Color(0xFFF6F8FC),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF3FA),
    surfaceContainer = Color(0xFFE8EEF7),
    surfaceContainerHigh = Color(0xFFE1E8F2)
)

private val MaterialFallbackDark = darkColorScheme(
    primary = Color(0xFFA9C7FF),
    onPrimary = Color(0xFF003062),
    primaryContainer = Color(0xFF00468A),
    onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFF8CD5B8),
    onSecondary = Color(0xFF003828),
    secondaryContainer = Color(0xFF08513D),
    onSecondaryContainer = Color(0xFFADEED4),
    tertiary = Color(0xFFD0BCFF),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE3E6ED),
    surface = Color(0xFF111318),
    surfaceContainerLowest = Color(0xFF0C0E13),
    surfaceContainerLow = Color(0xFF191C22),
    surfaceContainer = Color(0xFF1E222A),
    surfaceContainerHigh = Color(0xFF272C36)
)

@Composable
fun NioAssistTheme(
    designStyle: AppDesignStyle,
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val baseClassic = ClassicPalette.tokens(isDark)

    val colorScheme: ColorScheme = when (designStyle) {
        AppDesignStyle.CLASSIC -> {
            if (isDark) {
                darkColorScheme(
                    primary = baseClassic.blue,
                    onPrimary = Color(0xFF091A30),
                    primaryContainer = baseClassic.surfaceSecondary,
                    onPrimaryContainer = baseClassic.blue,
                    secondary = baseClassic.green,
                    tertiary = baseClassic.violet,
                    error = baseClassic.red,
                    background = baseClassic.canvas,
                    onBackground = baseClassic.textPrimary,
                    surface = baseClassic.surface,
                    onSurface = baseClassic.textPrimary,
                    surfaceVariant = baseClassic.surfaceSecondary,
                    onSurfaceVariant = baseClassic.textSecondary,
                    surfaceContainerLowest = baseClassic.surface,
                    surfaceContainerLow = baseClassic.surface,
                    surfaceContainer = baseClassic.surfaceSecondary,
                    surfaceContainerHigh = Color(0xFF313845),
                    outline = baseClassic.hairline,
                    outlineVariant = baseClassic.hairline
                )
            } else {
                lightColorScheme(
                    primary = baseClassic.blue,
                    onPrimary = Color.White,
                    primaryContainer = baseClassic.blue.copy(alpha = 0.12f),
                    onPrimaryContainer = baseClassic.blue,
                    secondary = baseClassic.green,
                    tertiary = baseClassic.violet,
                    error = baseClassic.red,
                    background = baseClassic.canvas,
                    onBackground = baseClassic.textPrimary,
                    surface = baseClassic.surface,
                    onSurface = baseClassic.textPrimary,
                    surfaceVariant = baseClassic.surfaceSecondary,
                    onSurfaceVariant = baseClassic.textSecondary,
                    surfaceContainerLowest = baseClassic.surface,
                    surfaceContainerLow = baseClassic.surface,
                    surfaceContainer = baseClassic.surfaceSecondary,
                    surfaceContainerHigh = Color(0xFFE7EAF0),
                    outline = baseClassic.hairline,
                    outlineVariant = baseClassic.hairline
                )
            }
        }

        AppDesignStyle.MATERIAL_YOU -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else {
                if (isDark) MaterialFallbackDark else MaterialFallbackLight
            }
        }
    }

    val tokens = when (designStyle) {
        AppDesignStyle.CLASSIC -> baseClassic
        AppDesignStyle.MATERIAL_YOU -> NioStyleTokens(
            designStyle = AppDesignStyle.MATERIAL_YOU,
            isDark = isDark,
            canvas = colorScheme.background,
            surface = colorScheme.surfaceContainerLow,
            surfaceSecondary = colorScheme.surfaceContainerHigh,
            hairline = Color.Transparent,
            cardShadowColor = Color.Transparent,
            cardCornerRadius = 28.dp,
            cardBorderWidth = 0.dp,
            cardElevation = 0.dp,
            textPrimary = colorScheme.onSurface,
            textSecondary = colorScheme.onSurfaceVariant,
            blue = colorScheme.primary,
            green = if (isDark) Color(0xFF7AD9A7) else Color(0xFF1B7E52),
            amber = if (isDark) Color(0xFFF3B768) else Color(0xFFB3621E),
            red = colorScheme.error,
            violet = colorScheme.tertiary,
            graphite = colorScheme.onSurfaceVariant,
            climate = colorScheme.tertiaryContainer,
            stationNight = Color(0xFF1F2A3E),
            navContainer = colorScheme.surfaceContainer,
            navIndicator = colorScheme.secondaryContainer
        )
    }

    val shapes = if (designStyle == AppDesignStyle.MATERIAL_YOU) {
        Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(22.dp),
            large = RoundedCornerShape(28.dp),
            extraLarge = RoundedCornerShape(32.dp)
        )
    } else {
        Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp),
            extraLarge = RoundedCornerShape(24.dp)
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !isDark
                controller.isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    CompositionLocalProvider(
        LocalNioTokens provides tokens,
        LocalDesignStyle provides designStyle
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = shapes,
            content = content
        )
    }
}
