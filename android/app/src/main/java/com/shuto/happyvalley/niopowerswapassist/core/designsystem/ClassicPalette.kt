package com.shuto.happyvalley.niopowerswapassist.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Color and surface tokens shared across both [AppDesignStyle.CLASSIC] and [AppDesignStyle.MATERIAL_YOU].
 * Classic values are ported directly from NIOPowerSwapAssist/Theme.swift.
 */
@Immutable
data class NioStyleTokens(
    val designStyle: AppDesignStyle,
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val hairline: Color,
    val cardShadowColor: Color,
    val cardCornerRadius: Dp,
    val cardBorderWidth: Dp,
    val cardElevation: Dp,
    val textPrimary: Color,
    val textSecondary: Color,
    val blue: Color,
    val green: Color,
    val amber: Color,
    val red: Color,
    val violet: Color,
    val graphite: Color,
    val climate: Color,
    val stationNight: Color,
    val navContainer: Color,
    val navIndicator: Color
)

object ClassicPalette {
    fun tokens(isDark: Boolean): NioStyleTokens = if (isDark) {
        NioStyleTokens(
            designStyle = AppDesignStyle.CLASSIC,
            isDark = true,
            canvas = Color(0xFF0F1217),          // rgb(0.06, 0.07, 0.09)
            surface = Color(0xFF1C2027),         // rgb(0.11, 0.125, 0.155)
            surfaceSecondary = Color(0xFF272D37),// rgb(0.155, 0.175, 0.215)
            hairline = Color.White.copy(alpha = 0.085f),
            cardShadowColor = Color.Transparent,
            cardCornerRadius = 20.dp,
            cardBorderWidth = 1.dp,
            cardElevation = 0.dp,
            textPrimary = Color(0xFFF3F5F8),
            textSecondary = Color(0xFF9BA5B4),
            blue = Color(0xFF8FBDF2),            // rgb(0.56, 0.74, 0.95)
            green = Color(0xFF73D19E),           // rgb(0.45, 0.82, 0.62)
            amber = Color(0xFFF2B563),           // rgb(0.95, 0.71, 0.39)
            red = Color(0xFFF57D75),             // rgb(0.96, 0.49, 0.46)
            violet = Color(0xFFBDA6F0),          // rgb(0.74, 0.65, 0.94)
            graphite = Color(0xFFC7D4E6),        // rgb(0.78, 0.83, 0.90)
            climate = Color(0xFF2E261F),         // rgb(0.18, 0.15, 0.12)
            stationNight = Color(0xFF212B3D),    // rgb(0.13, 0.17, 0.24)
            navContainer = Color(0xFF161A20),
            navIndicator = Color(0xFF8FBDF2).copy(alpha = 0.16f)
        )
    } else {
        NioStyleTokens(
            designStyle = AppDesignStyle.CLASSIC,
            isDark = false,
            canvas = Color(0xFFF4F5F6),          // rgb(0.955, 0.958, 0.965)
            surface = Color(0xFFFFFFFF),
            surfaceSecondary = Color(0xFFF1F2F5),// rgb(0.945, 0.95, 0.96)
            hairline = Color.Black.copy(alpha = 0.055f),
            cardShadowColor = Color.Black.copy(alpha = 0.06f),
            cardCornerRadius = 20.dp,
            cardBorderWidth = 1.dp,
            cardElevation = 2.dp,
            textPrimary = Color(0xFF191D24),
            textSecondary = Color(0xFF667080),
            blue = Color(0xFF3D70B8),            // rgb(0.24, 0.44, 0.72)
            green = Color(0xFF26855C),           // rgb(0.15, 0.52, 0.36)
            amber = Color(0xFFB86924),           // rgb(0.72, 0.41, 0.14)
            red = Color(0xFFBD3630),             // rgb(0.74, 0.21, 0.19)
            violet = Color(0xFF7563B0),          // rgb(0.46, 0.39, 0.69)
            graphite = Color(0xFF2B3647),        // rgb(0.17, 0.21, 0.28)
            climate = Color(0xFFFBF0DD),         // rgb(0.985, 0.94, 0.865)
            stationNight = Color(0xFF212B3D),
            navContainer = Color(0xFFFFFFFF),
            navIndicator = Color(0xFF3D70B8).copy(alpha = 0.12f)
        )
    }

    fun batteryTint(soc: Double?, tokens: NioStyleTokens): Color {
        if (soc == null) return tokens.graphite
        return when {
            soc < 20.0 -> tokens.red
            soc < 50.0 -> tokens.amber
            else -> tokens.green
        }
    }
}
