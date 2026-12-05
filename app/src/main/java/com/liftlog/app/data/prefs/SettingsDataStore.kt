package com.liftlog.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "liftlog_settings")

/**
 * DataStore-backed user preferences (ARCHITECTURE.md §4.3): appearance and visual style,
 * stored as TEXT enum names. Unknown/corrupt values fall back to the defaults rather
 * than crashing; enum values are never stored as ordinals (ARCHITECTURE.md §5.1).
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val appearance: Flow<AppearancePreference> = dataStore.data.map { preferences ->
        preferences[Keys.APPEARANCE]
            ?.let { name -> runCatching { AppearancePreference.valueOf(name) }.getOrNull() }
            ?: DEFAULT_APPEARANCE
    }

    val visualStyle: Flow<VisualStyle> = dataStore.data.map { preferences ->
        preferences[Keys.VISUAL_STYLE]
            ?.let { name -> runCatching { VisualStyle.valueOf(name) }.getOrNull() }
            ?: DEFAULT_VISUAL_STYLE
    }

    suspend fun setAppearance(value: AppearancePreference) {
        dataStore.edit { it[Keys.APPEARANCE] = value.name }
    }

    suspend fun setVisualStyle(value: VisualStyle) {
        dataStore.edit { it[Keys.VISUAL_STYLE] = value.name }
    }

    companion object {
        val DEFAULT_APPEARANCE = AppearancePreference.SYSTEM
        val DEFAULT_VISUAL_STYLE = VisualStyle.MODERN

        private object Keys {
            val APPEARANCE = stringPreferencesKey("appearance")
            val VISUAL_STYLE = stringPreferencesKey("visual_style")
        }
    }
}