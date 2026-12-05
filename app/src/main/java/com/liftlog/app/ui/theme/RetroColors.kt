package com.liftlog.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Retro Gym Logbook palette structure (plan §3.3; ARCHITECTURE.md §4.3).
 *
 * STATUS: structure only. The light tokens below are the exact plan §3.3 values; the dark
 * variant is a provisional warm-charcoal mapping and the final Retro dark palette is
 * designed in Task 8 together with the full Retro refinement pass. The Task 1 Settings UI
 * keeps RETRO non-selectable until then, so these tokens are not yet rendered anywhere.
 *
 * Retro intentionally uses squared corners (4–8dp, see [RetroShapes]) and the plan's
 * third accent (#416A7C) lives in the series palette; the interface stays shared with
 * Modern so no screen ever forks per style.
 */
object RetroColors {

    val light = object : LiftLogColors {
        override val background = Color(0xFFF1E8D6) // plan §3.3
        override val surface = Color(0xFFF8F1E3) // warm paper surface
        override val surfaceAlt = Color(0xFFEADFC9)
        override val textPrimary = Color(0xFF28251F) // plan §3.3 main text
        override val textSecondary = Color(0xFF6B6455)
        override val accent = Color(0xFFC2633C) // plan §3.3 primary accent
        override val accentAlt = Color(0xFF68734B) // plan §3.3 secondary accent
        override val onAccent = Color(0xFFFFFFFF)
        override val divider = Color(0xFFD9CCB4) // fine notebook-rule tone, used sparingly
        override val error = Color(0xFFA4342A)
        override val seriesPalette = listOf(
            Color(0xFFC2633C), // primary accent
            Color(0xFF68734B), // secondary accent
            Color(0xFF416A7C), // plan §3.3 additional accent
            Color(0xFF8A5A44),
            Color(0xFF96742F), // darkened ochre (>= 3.0:1 on paper background)
        )
    }

    /**
     * PROVISIONAL (Task 8 will finalize): deep warm charcoal, ink-like off-white text,
     * lightened terracotta/olive accents. Not reachable from the Task 1 UI.
     */
    val dark = object : LiftLogColors {
        override val background = Color(0xFF1E1A15)
        override val surface = Color(0xFF262119)
        override val surfaceAlt = Color(0xFF2E2820)
        override val textPrimary = Color(0xFFEDE6D8)
        override val textSecondary = Color(0xFFB5AC99)
        override val accent = Color(0xFFD9825B)
        override val accentAlt = Color(0xFF8A9A6B)
        override val onAccent = Color(0xFF241505)
        override val divider = Color(0xFF3A332A)
        override val error = Color(0xFFE08B80)
        override val seriesPalette = listOf(
            Color(0xFFD9825B),
            Color(0xFF8A9A6B),
            Color(0xFF7FA0B2),
            Color(0xFFC4A373),
            Color(0xFFA98467),
        )
    }
}