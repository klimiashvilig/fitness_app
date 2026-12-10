package com.liftlog.app.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.liftlog.app.data.prefs.SettingsKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The portable user preferences carried by a backup (BACKUP.md — the exact DataStore keys:
 * `weight_unit`, `appearance`, `visual_style`). Nullable: a missing key falls back to the app
 * default after restore. The last-backup timestamp is NOT portable.
 */
data class PortablePreferences(
    val weightUnit: String? = null,
    val appearance: String? = null,
    val visualStyle: String? = null,
)

/**
 * Settings seam for the backup exporter/restorer: read and write the portable preferences in
 * single edits, and keep the device-local last-backup timestamp. [DataStoreBackupSettings] is
 * the production implementation over the app's preferences DataStore.
 */
interface BackupSettingsPort {
    suspend fun readPortable(): PortablePreferences

    /** Applies the portable preferences in ONE DataStore edit (null removes the key). */
    suspend fun writePortable(preferences: PortablePreferences)

    suspend fun lastBackupEpochMs(): Long?

    /** Records the export time after a VERIFIED export only. */
    suspend fun recordBackup(epochMs: Long)
}

class DataStoreBackupSettings(private val dataStore: DataStore<Preferences>) : BackupSettingsPort {

    override suspend fun readPortable(): PortablePreferences =
        dataStore.data.map { preferences ->
            PortablePreferences(
                weightUnit = preferences[SettingsKeys.WEIGHT_UNIT],
                appearance = preferences[SettingsKeys.APPEARANCE],
                visualStyle = preferences[SettingsKeys.VISUAL_STYLE],
            )
        }.first()

    override suspend fun writePortable(preferences: PortablePreferences) {
        dataStore.edit { stored ->
            setOrRemove(stored, SettingsKeys.WEIGHT_UNIT, preferences.weightUnit)
            setOrRemove(stored, SettingsKeys.APPEARANCE, preferences.appearance)
            setOrRemove(stored, SettingsKeys.VISUAL_STYLE, preferences.visualStyle)
        }
    }

    override suspend fun lastBackupEpochMs(): Long? =
        dataStore.data.map { it[SettingsKeys.LAST_BACKUP_EPOCH_MS] }.first()

    override suspend fun recordBackup(epochMs: Long) {
        dataStore.edit { it[SettingsKeys.LAST_BACKUP_EPOCH_MS] = epochMs }
    }

    private fun setOrRemove(
        stored: MutablePreferences,
        key: Preferences.Key<String>,
        value: String?,
    ) {
        if (value == null) stored.remove(key) else stored[key] = value
    }
}