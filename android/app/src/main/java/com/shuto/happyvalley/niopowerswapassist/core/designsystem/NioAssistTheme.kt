package com.shuto.happyvalley.niopowerswapassist.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.GlassTheme
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.LocalGlassColors
import com.shuto.happyvalley.niopowerswapassist.core.designsystem.glass.toStyleTokens

val LocalNioTokens = staticCompositionLocalOf { ClassicPalette.tokens(isDark = false) }

@Composable
fun NioAssistTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    GlassTheme(themeMode = themeMode) {
        val colors = LocalGlassColors.current
        CompositionLocalProvider(
            LocalNioTokens provides colors.toStyleTokens(),
            content = content
        )
    }
}
