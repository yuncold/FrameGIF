// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.ui

import android.os.Build
import android.view.Window
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

internal enum class Appearance(val label: String) {
    System("跟随系统"), Light("浅色"), Dark("深色");

    fun isDark(systemDark: Boolean) = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }
}

internal val Day = lightColorScheme(
    primary = Color(0xFF5940BE), onPrimary = Color.White,
    primaryContainer = Color(0xFFE8DFFF), onPrimaryContainer = Color(0xFF291567),
    secondary = Color(0xFF006B59), onSecondary = Color.White,
    secondaryContainer = Color(0xFFACF5DF), onSecondaryContainer = Color(0xFF00382D),
    tertiary = Color(0xFF884C28), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDBC6), onTertiaryContainer = Color(0xFF532706),
    background = Color(0xFFFBF8FF), onBackground = Color(0xFF1D1A25),
    surface = Color(0xFFFBF8FF), onSurface = Color(0xFF1D1A25),
    surfaceVariant = Color(0xFFE8E3F2), onSurfaceVariant = Color(0xFF4B4656),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF6F2FC),
    surfaceContainer = Color(0xFFF0ECF7), surfaceContainerHigh = Color(0xFFEAE6F3),
    surfaceContainerHighest = Color(0xFFE5E0EF), outline = Color(0xFF787285),
    outlineVariant = Color(0xFFCBC4D8), surfaceTint = Color(0xFF5940BE),
    inversePrimary = Color(0xFFCDBFFF), inverseSurface = Color(0xFF322E3C),
    inverseOnSurface = Color(0xFFF6F2FC),
)

internal val Night = darkColorScheme(
    primary = Color(0xFFCBBEFF), onPrimary = Color(0xFF2D167D),
    primaryContainer = Color(0xFF4429A0), onPrimaryContainer = Color(0xFFEAE2FF),
    secondary = Color(0xFF83D9C1), onSecondary = Color(0xFF00382D),
    secondaryContainer = Color(0xFF005143), onSecondaryContainer = Color(0xFFA6F6DD),
    tertiary = Color(0xFFFFB78E), onTertiary = Color(0xFF4D260B),
    tertiaryContainer = Color(0xFF6C3717), onTertiaryContainer = Color(0xFFFFDBC6),
    background = Color(0xFF141219), onBackground = Color(0xFFE9E4F2),
    surface = Color(0xFF141219), onSurface = Color(0xFFE9E4F2),
    surfaceVariant = Color(0xFF494554), onSurfaceVariant = Color(0xFFCDC7D8),
    surfaceContainerLowest = Color(0xFF0E0C13), surfaceContainerLow = Color(0xFF1D1A23),
    surfaceContainer = Color(0xFF211E29), surfaceContainerHigh = Color(0xFF2B2833),
    surfaceContainerHighest = Color(0xFF36323E), outline = Color(0xFF968FA3),
    outlineVariant = Color(0xFF494453), surfaceTint = Color(0xFFCBBEFF),
    inversePrimary = Color(0xFF5940BE), inverseSurface = Color(0xFFE8E3F2),
    inverseOnSurface = Color(0xFF322E3C),
)

/** Keep the sheets distinct even when wallpaper colors share the same hue and tone. */
internal class FramePalette(colors: ColorScheme) {
    val light = colors.surface.luminance() > .5f
    val cardStart = if (light) lerp(colors.surface, colors.primaryContainer, .64f) else colors.primaryContainer
    val cardEnd = if (light) lerp(colors.surface, colors.primaryContainer, .30f) else colors.primaryContainer
    val title = if (light) lerp(colors.onPrimaryContainer, colors.onSurface, .62f) else colors.onPrimaryContainer
    val subtitle = if (light) colors.onSurfaceVariant else colors.onPrimaryContainer
    val leftSheet = if (light) lerp(colors.surface, colors.primary, .64f) else colors.secondary
    val rightSheet = if (light) lerp(colors.surface, colors.tertiary, .41f) else colors.tertiary
    val face = if (light) colors.surfaceContainerLowest else colors.primary
    val disc = if (light) colors.primary else colors.onPrimary
    val border = if (light) disc else colors.surface
    val arrow = if (light) colors.onPrimary else colors.primary
}

private val Type = Typography().run {
    copy(
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    )
}

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** A null override lets the system bar use the current theme. */
internal class ThemeBars {
    var statusLight by mutableStateOf<Boolean?>(null)
    var navigationLight by mutableStateOf<Boolean?>(null)

    fun clear() {
        statusLight = null
        navigationLight = null
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FrameTheme(
    window: Window,
    appearance: Appearance,
    dynamicColor: Boolean,
    content: @Composable (ThemeBars) -> Unit,
) {
    val dark = appearance.isDark(isSystemInDarkTheme())
    val context = LocalContext.current
    val colors = remember(context, LocalConfiguration.current, dynamicColor, dark) {
        when {
            dynamicColor && Build.VERSION.SDK_INT >= 31 -> {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            dark -> Night
            else -> Day
        }
    }
    val bars = remember { ThemeBars() }
    val statusLight = bars.statusLight ?: !dark
    val navigationLight = bars.navigationLight ?: !dark
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    SideEffect {
        controller.isAppearanceLightStatusBars = statusLight
        controller.isAppearanceLightNavigationBars = navigationLight
    }
    MaterialExpressiveTheme(colorScheme = colors, typography = Type, shapes = Corners) { content(bars) }
}
