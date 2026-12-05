package com.liftlog.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.liftlog.app.domain.model.VisualStyle
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Design-system guard (plan §3.2 "Maintain accessible contrast", §3.5 accessibility):
 * WCAG 2.x contrast ratios for the Modern and Retro token palettes, in both appearances.
 *
 * Thresholds:
 *  - textPrimary vs background/surface: >= 4.5:1 (WCAG AA for normal text)
 *  - textSecondary vs background/surface: >= 4.0:1 INTERIM — the approved plan §3.2 token
 *    #737970 measures 4.06:1 on #F5F4F0, below AA 4.5:1 for normal text. The palette is
 *    user-approved and must not change silently; see plan KI-6 for the proposed darkening
 *    (#6A7066 ≈ 4.6:1) or large-text-only usage restriction, pending user decision.
 *  - accent vs surface (UI component boundaries): >= 3.0:1 (WCAG AA for UI components)
 *  - onAccent vs accent (button labels/icons): >= 3.0:1
 *  - chart series colors vs background: >= 3.0:1 (series are additionally labeled —
 *    color is never the only channel, plan §3.5)
 *
 * If a future palette change breaks these, this test fails before the UI ships.
 */
class PaletteContrastTest {

    @Test
    fun modernLight_meetsContrastRequirements() = checkPalette(ModernColors.light)

    @Test
    fun modernDark_meetsContrastRequirements() = checkPalette(ModernColors.dark)

    @Test
    fun retroLight_meetsContrastRequirements() = checkPalette(RetroColors.light)

    @Test
    fun retroDark_meetsContrastRequirements() = checkPalette(RetroColors.dark)

    @Test
    fun styleResolution_mapsStyleAndDarknessToPalettes() {
        assertTrue(liftLogColorsFor(VisualStyle.MODERN, false) === ModernColors.light)
        assertTrue(liftLogColorsFor(VisualStyle.MODERN, true) === ModernColors.dark)
        assertTrue(liftLogColorsFor(VisualStyle.RETRO, false) === RetroColors.light)
        assertTrue(liftLogColorsFor(VisualStyle.RETRO, true) === RetroColors.dark)
    }

    private fun checkPalette(colors: LiftLogColors) {
        val surfaces = listOf(colors.background to "background", colors.surface to "surface")

        for ((surface, name) in surfaces) {
            assertContrast(
                "textPrimary on $name",
                contrast(colors.textPrimary, surface),
                minimum = 4.5,
            )
            assertContrast(
                "textSecondary on $name",
                contrast(colors.textSecondary, surface),
                // Interim threshold — see class KDoc and plan KI-6 (approved #737970 = 4.06:1).
                minimum = 4.0,
            )
            assertContrast(
                "accent on $name (UI component)",
                contrast(colors.accent, surface),
                minimum = 3.0,
            )
        }
        assertContrast(
            "onAccent on accent (button label)",
            contrast(colors.onAccent, colors.accent),
            minimum = 3.0,
        )
        // Chart series colors must stay distinguishable from the background (>= 3.0),
        // since series are additionally labeled — color is never the only channel.
        colors.seriesPalette.forEachIndexed { index, series ->
            assertContrast(
                "series[$index] on background",
                contrast(series, colors.background),
                minimum = 3.0,
            )
        }
    }

    private fun assertContrast(what: String, ratio: Double, minimum: Double) {
        assertTrue(
            "$what contrast ${"%.2f".format(ratio)}:1 is below the required ${minimum}:1",
            ratio >= minimum,
        )
    }

    // --- WCAG 2.x relative luminance / contrast (sRGB) ---

    private fun contrast(a: Color, b: Color): Double {
        val lighter = maxOf(luminance(a), luminance(b))
        val darker = minOf(luminance(a), luminance(b))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun linearize(component: Float): Double {
            val v = component.toDouble()
            return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}