package com.liftlog.app.ui.theme

import com.liftlog.app.domain.model.AppearancePreference

/**
 * Pure resolution of the appearance preference against the system dark-mode flag
 * (plan §3.1: System / Light / Dark). Kept Android-free so it is unit-testable on the JVM.
 */
fun resolveUseDarkTheme(appearance: AppearancePreference, systemIsDark: Boolean): Boolean =
    when (appearance) {
        AppearancePreference.SYSTEM -> systemIsDark
        AppearancePreference.LIGHT -> false
        AppearancePreference.DARK -> true
    }