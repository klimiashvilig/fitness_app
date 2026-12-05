package com.liftlog.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.liftlog.app.domain.model.VisualStyle

/**
 * LiftLog color tokens (ARCHITECTURE.md §4.3). Screens and shared components consume these
 * via [LocalLiftLogColors] and never hardcode colors, so Modern/Retro styles and
 * light/dark appearances swap through one component tree (plan §3.1: no forked screens).
 */
@Immutable
interface LiftLogColors {
    val background: Color
    val surface: Color
    val surfaceAlt: Color
    val textPrimary: Color
    val textSecondary: Color
    val accent: Color
    val accentAlt: Color
    val onAccent: Color
    val divider: Color
    val error: Color

    /** Fixed-order chart-series palette; series identity is always also labeled (plan §3.5). */
    val seriesPalette: List<Color>
}

/** Access point for the active token set inside composition. */
val LocalLiftLogColors = staticCompositionLocalOf<LiftLogColors> { ModernColors.light }

/**
 * Modern Utility palette — light values are the exact tokens from plan §3.2.
 * Dark values are deep charcoal/green-tinted per plan §3.2 ("avoid pure-black surfaces"),
 * with restrained elevation and readable off-white text.
 */
object ModernColors {

    val light = object : LiftLogColors {
        override val background = Color(0xFFF5F4F0)
        override val surface = Color(0xFFFFFFFF)
        override val surfaceAlt = Color(0xFFECEAE3)
        override val textPrimary = Color(0xFF252925)
        override val textSecondary = Color(0xFF737970)
        override val accent = Color(0xFF35634E)
        override val accentAlt = Color(0xFFA4B69A)
        override val onAccent = Color(0xFFFFFFFF)
        // Subtle warm gray (plan §3.2 "Divider")
        override val divider = Color(0xFFD8D5CB)
        override val error = Color(0xFFB3261E)
        // Chart-series palette is an implementation choice (the plan specifies the brand
        // tokens, not chart colors). Every series color must keep >= 3.0:1 contrast against
        // the background (enforced by PaletteContrastTest); accentAlt #A4B69A is too light
        // for that role, so series[1] uses a darkened same-hue sage.
        override val seriesPalette = listOf(
            Color(0xFF35634E), // primary accent
            Color(0xFF6E8464), // darkened secondary-accent hue (chart-safe)
            Color(0xFF4E6E8E), // muted steel blue
            Color(0xFFB0715A), // muted clay
            Color(0xFF68734B), // muted olive
        )
    }

    val dark = object : LiftLogColors {
        override val background = Color(0xFF141815)
        override val surface = Color(0xFF1C211D)
        override val surfaceAlt = Color(0xFF242A25)
        override val textPrimary = Color(0xFFE7EAE5)
        override val textSecondary = Color(0xFFA9B1A7)
        // Lightened accent for dark-mode contrast on deep surfaces
        override val accent = Color(0xFF8FB8A2)
        override val accentAlt = Color(0xFF5E7364)
        override val onAccent = Color(0xFF10241A)
        override val divider = Color(0xFF3A423B)
        override val error = Color(0xFFCF6679)
        override val seriesPalette = listOf(
            Color(0xFF8FB8A2),
            Color(0xFFA4B69A),
            Color(0xFF7FA3C0),
            Color(0xFFD09177),
            Color(0xFF9AA87E),
        )
    }
}

/** Resolve the token set for a visual style + dark-mode flag (ARCHITECTURE.md §4.3). */
fun liftLogColorsFor(style: VisualStyle, dark: Boolean): LiftLogColors =
    when (style) {
        VisualStyle.MODERN -> if (dark) ModernColors.dark else ModernColors.light
        VisualStyle.RETRO -> if (dark) RetroColors.dark else RetroColors.light
    }