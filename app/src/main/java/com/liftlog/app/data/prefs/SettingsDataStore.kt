package com.liftlog.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.weightUnitOrDefault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "liftlog_settings")

/**
 * DataStore-backed user preferences (ARCHITECTURE.md §4.3): appearance, visual style, and
 * weight units, stored as TEXT enum names. Unknown/corrupt values fall back to the defaults
 * rather than crashing; enum values are never stored as ordinals (ARCHITECTURE.md §5.1).
 *
 * Weight units (Task 6, resolves KI-8): a display/input preference ONLY — the canonical
 * storage unit stays kilograms, unrounded. An installation with no stored unit key defaults
 * to kilograms ([weightUnitOrDefault]), preserving the pre-Task-6 behavior; switching units
 * never rewrites a database value.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    val appearance: Flow<AppearancePreference> = dataStore.data.map { preferences ->
        preferences[SettingsKeys.APPEARANCE]
            ?.let { name -> runCatching { AppearancePreference.valueOf(name) }.getOrNull() }
            ?: DEFAULT_APPEARANCE
    }

    val visualStyle: Flow<VisualStyle> = dataStore.data.map { preferences ->
        preferences[SettingsKeys.VISUAL_STYLE]
            ?.let { name -> runCatching { VisualStyle.valueOf(name) }.getOrNull() }
            ?: DEFAULT_VISUAL_STYLE
    }

    /** Task 6 (KI-8): kg/lb display preference; missing key ⇒ kilograms (the default). */
    val weightUnit: Flow<WeightUnit> = dataStore.data.map { preferences ->
        weightUnitOrDefault(preferences[SettingsKeys.WEIGHT_UNIT])
    }

    suspend fun setAppearance(value: AppearancePreference) {
        dataStore.edit { it[SettingsKeys.APPEARANCE] = value.name }
    }

    suspend fun setVisualStyle(value: VisualStyle) {
        dataStore.edit { it[SettingsKeys.VISUAL_STYLE] = value.name }
    }

    suspend fun setWeightUnit(value: WeightUnit) {
        dataStore.edit { it[SettingsKeys.WEIGHT_UNIT] = value.name }
    }

    companion object {
        val DEFAULT_APPEARANCE = AppearancePreference.SYSTEM
        val DEFAULT_VISUAL_STYLE = VisualStyle.MODERN
    }
}

/**
 * DataStore keys. Shared with the backup code (BACKUP.md): the portable keys travel in a
 * backup file; the last-backup timestamp stays on the device and is NEVER exported.
 */
internal object SettingsKeys {
    val APPEARANCE = stringPreferencesKey("appearance")
    val VISUAL_STYLE = stringPreferencesKey("visual_style")
    val WEIGHT_UNIT = stringPreferencesKey("weight_unit")
    val LAST_BACKUP_EPOCH_MS = longPreferencesKey("last_backup_epoch_ms")
}