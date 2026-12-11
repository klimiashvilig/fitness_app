package com.liftlog.app.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.data.backup.BackupExporter.ExportOutcome
import com.liftlog.app.data.backup.BackupRestorer
import com.liftlog.app.data.backup.orBackupFileError
import com.liftlog.app.data.prefs.SettingsRepository
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle
import com.liftlog.app.domain.model.WeightUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SettingsUiState(
    val appearance: AppearancePreference = AppearancePreference.SYSTEM,
    val visualStyle: VisualStyle = VisualStyle.MODERN,
    /** kg/lb display preference; kilograms is the default. */
    val weightUnit: WeightUnit = WeightUnit.KG,
    /** Last VERIFIED export time, or null when never backed up ("Last backup: never"). */
    val lastBackupEpochMs: Long? = null,
    /** True while an export or restore is running; both buttons are disabled then. */
    val isBackupRunning: Boolean = false,
    /** One-shot snackbar text; consumed by the screen via [consumeMessage]. */
    val message: String? = null,
    /** Non-null while the restore preview dialog is showing. */
    val restorePreview: RestorePreviewState? = null,
)

/** A validated backup offered for restore: counts, date, and the source app version. */
data class RestorePreviewState(
    val uri: Uri,
    val rowCountByTable: Map<String, Int>,
    val exportedAtEpochMs: Long,
    val appVersionName: String,
)

/**
 * Settings ViewModel (MVVM): exposes DataStore-backed preferences as a StateFlow and forwards
 * user events. Also drives the backup/restore flows (BACKUP.md): export writes to a
 * user-chosen document and reports verified/not-verified; restore previews first, then
 * replaces all data after explicit confirmation. Every failure surfaces as a readable
 * one-shot message — nothing here crashes.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: SettingsRepository =
        (application as LiftLogApp).container.settingsRepository
    private val backupExporter = (application as LiftLogApp).container.backupExporter
    private val backupRestorer = (application as LiftLogApp).container.backupRestorer
    private val backupSettings = (application as LiftLogApp).container.backupSettings
    private val contentResolver = application.contentResolver

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> =
        combine(repository.appearance, repository.visualStyle, repository.weightUnit) {
            appearance, visualStyle, weightUnit ->
            _state.value.copy(
                appearance = appearance,
                visualStyle = visualStyle,
                weightUnit = weightUnit,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS),
            initialValue = SettingsUiState(),
        )

    init {
        viewModelScope.launch {
            backupSettings.lastBackupEpochMs()?.let { epochMs ->
                _state.update { it.copy(lastBackupEpochMs = epochMs) }
            }
        }
    }

    fun setAppearance(value: AppearancePreference) {
        viewModelScope.launch { repository.setAppearance(value) }
    }

    fun setVisualStyle(value: VisualStyle) {
        viewModelScope.launch { repository.setVisualStyle(value) }
    }

    fun setWeightUnit(value: WeightUnit) {
        viewModelScope.launch { repository.setWeightUnit(value) }
    }

    /** Exports to the user-chosen document and reports the verified outcome. */
    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isBackupRunning = true, message = null) }
            try {
                val outcome = backupExporter.export(
                    openDestination = {
                        contentResolver.openOutputStream(uri, "wt").orBackupFileError()
                    },
                    openForVerification = {
                        contentResolver.openInputStream(uri).orBackupFileError()
                    },
                )
                _state.update {
                    it.copy(
                        isBackupRunning = false,
                        lastBackupEpochMs = (outcome as? ExportOutcome.Verified)
                            ?.exportedAtEpochMs ?: it.lastBackupEpochMs,
                        message = when (outcome) {
                            is ExportOutcome.Verified -> "Backup exported and verified."
                            is ExportOutcome.WrittenNotVerified ->
                                "Backup written but NOT verified: ${outcome.reason}"
                        },
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _state.update {
                    it.copy(isBackupRunning = false, message = readableMessage(error))
                }
            }
        }
    }

    /** Reads, decodes, and validates the picked file; shows the preview dialog on success. */
    fun previewRestore(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(isBackupRunning = true, message = null) }
            try {
                val preview = backupRestorer.preview {
                    contentResolver.openInputStream(uri).orBackupFileError()
                }
                _state.update {
                    it.copy(
                        isBackupRunning = false,
                        restorePreview = RestorePreviewState(
                            uri = uri,
                            rowCountByTable = preview.rowCountByTable,
                            exportedAtEpochMs = preview.exportedAtEpochMs,
                            appVersionName = preview.appVersionName,
                        ),
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _state.update {
                    it.copy(isBackupRunning = false, message = readableMessage(error))
                }
            }
        }
    }

    fun dismissRestorePreview() {
        _state.update { it.copy(restorePreview = null) }
    }

    /** Applies the confirmed restore (replaces ALL data) and reports the outcome. */
    fun confirmRestore() {
        val uri = _state.value.restorePreview?.uri ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBackupRunning = true, message = null) }
            try {
                val result = backupRestorer.restore {
                    contentResolver.openInputStream(uri).orBackupFileError()
                }
                _state.update {
                    it.copy(
                        isBackupRunning = false,
                        restorePreview = null,
                        message = if (result.settingsApplied) {
                            "Backup restored."
                        } else {
                            "Data restored, settings could not be applied."
                        },
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isBackupRunning = false,
                        restorePreview = null,
                        message = readableMessage(error),
                    )
                }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun readableMessage(error: Exception): String =
        error.message?.takeIf { it.isNotBlank() } ?: "Something went wrong. No data was changed."

    private companion object {
        const val SUBSCRIPTION_TIMEOUT_MS = 5_000L
    }
}

/** "Last backup: <date>" or "Last backup: never", for the settings row. */
internal fun formatLastBackup(epochMs: Long?): String =
    if (epochMs == null) "Last backup: never"
    else "Last backup: ${LAST_BACKUP_FORMAT.format(Date(epochMs))}"

private val LAST_BACKUP_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)