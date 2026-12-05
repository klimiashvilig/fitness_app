package com.liftlog.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle
import com.liftlog.app.ui.nav.LiftLogAppShell
import com.liftlog.app.ui.theme.LiftLogTheme

/**
 * Single activity (ARCHITECTURE.md §4.1). All screens are Compose destinations inside
 * [LiftLogAppShell]; navigation state is retained across configuration changes and no
 * workout state depends on it (recovery is database-driven, ARCHITECTURE.md §7.3).
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val container = (application as LiftLogApp).container

        setContent {
            val lifecycleOwner = LocalLifecycleOwner.current
            // Initial values mirror the documented DataStore defaults
            // (SettingsRepository.DEFAULT_APPEARANCE / DEFAULT_VISUAL_STYLE) and are shown
            // only until the first emission on cold start.
            val appearance by container.settingsRepository.appearance
                .collectAsStateWithLifecycle(AppearancePreference.SYSTEM, lifecycleOwner)
            val visualStyle by container.settingsRepository.visualStyle
                .collectAsStateWithLifecycle(VisualStyle.MODERN, lifecycleOwner)

            LiftLogTheme(
                appearance = appearance,
                visualStyle = visualStyle,
            ) {
                LiftLogAppShell()
            }
        }
    }
}