package com.liftlog.app.domain.model

/**
 * Appearance preference (plan §3.1): System follows the OS theme, Light/Dark force it.
 * Stored as its TEXT name (never ordinals) per ARCHITECTURE.md §5.1 conventions.
 */
enum class AppearancePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

/**
 * Visual style preference (plan §3.1): Modern Utility ships first; Retro Gym Logbook
 * is scheduled for Task 8 on the same token/component architecture (ARCHITECTURE.md §4.3).
 */
enum class VisualStyle {
    MODERN,
    RETRO,
}