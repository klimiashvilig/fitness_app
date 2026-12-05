package com.liftlog.app.ui.theme

import com.liftlog.app.domain.model.AppearancePreference
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkThemeResolutionTest {

    @Test
    fun system_followsSystemFlag() {
        assertTrue(resolveUseDarkTheme(AppearancePreference.SYSTEM, systemIsDark = true))
        assertFalse(resolveUseDarkTheme(AppearancePreference.SYSTEM, systemIsDark = false))
    }

    @Test
    fun light_alwaysResolvesLight() {
        assertFalse(resolveUseDarkTheme(AppearancePreference.LIGHT, systemIsDark = true))
        assertFalse(resolveUseDarkTheme(AppearancePreference.LIGHT, systemIsDark = false))
    }

    @Test
    fun dark_alwaysResolvesDark() {
        assertTrue(resolveUseDarkTheme(AppearancePreference.DARK, systemIsDark = true))
        assertTrue(resolveUseDarkTheme(AppearancePreference.DARK, systemIsDark = false))
    }
}