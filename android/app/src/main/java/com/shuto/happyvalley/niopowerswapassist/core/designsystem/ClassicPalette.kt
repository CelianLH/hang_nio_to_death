package com.shuto.happyvalley.niopowerswapassist.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.DarkGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LightGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.toStyleTokens

/**
 * Semantic colour tokens consumed by feature screens. Values are projected from
 * the Liquid Glass palette so no screen needs to know about material or blur.
 */
@Immutable
data class NioStyleTokens(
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
    val textTertiary: Color,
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
    fun tokens(isDark: Boolean): NioStyleTokens =
        (if (isDark) DarkGlassColors else LightGlassColors).toStyleTokens()

    fun batteryTint(soc: Double?, tokens: NioStyleTokens): Color {
        if (soc == null) return tokens.graphite
        return when {
            soc < 20.0 -> tokens.red
            soc < 50.0 -> tokens.amber
            else -> tokens.green
        }
    }
}
