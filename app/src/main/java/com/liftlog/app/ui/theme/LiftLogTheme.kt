package com.liftlog.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle

/**
 * App theme entry point (ARCHITECTURE.md §4.3): resolves the appearance preference against
 * the system dark flag, selects the visual-style token set, derives the Material 3
 * [ColorScheme] from the same tokens, and provides [LocalLiftLogColors] for shared
 * components. One component tree serves Modern + Retro and light + dark — no screen forks.
 */
@Composable
fun LiftLogTheme(
    appearance: AppearancePreference = AppearancePreference.SYSTEM,
    visualStyle: VisualStyle = VisualStyle.MODERN,
    content: @Composable () -> Unit,
) {
    val useDark = resolveUseDarkTheme(appearance, isSystemInDarkTheme())
    val colors = liftLogColorsFor(visualStyle, useDark)
    val shapes = if (visualStyle == VisualStyle.RETRO) RetroShapes else ModernShapes

    MaterialTheme(
        colorScheme = colors.toLiftLogColorScheme(),
        typography = LiftLogTypography,
        shapes = shapes,
    ) {
        CompositionLocalProvider(LocalLiftLogColors provides colors) {
            content()
        }
    }
}

/**
 * Maps the LiftLog tokens onto the Material 3 [ColorScheme] (Material 3 is the component
 * base; LiftLog tokens own the visual identity). Error/inverse colors keep Material 3
 * defaults; everything brand-bearing is overridden from tokens.
 */
private fun LiftLogColors.toLiftLogColorScheme(): ColorScheme {
    val base = if (this === ModernColors.dark || this === RetroColors.dark) {
        darkColorScheme()
    } else {
        lightColorScheme()
    }
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentAlt,
        onPrimaryContainer = textPrimary,
        secondary = accentAlt,
        onSecondary = textPrimary,
        secondaryContainer = surfaceAlt,
        onSecondaryContainer = textSecondary,
        tertiary = accent,
        onTertiary = onAccent,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceAlt,
        surfaceContainerHigh = surfaceAlt,
        surfaceContainerHighest = surfaceAlt,
        outline = divider,
        outlineVariant = divider,
        error = error,
    )
}