package com.liftlog.app.data.backup

import androidx.room.withTransaction
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.BackupDao
import java.io.InputStream

/**
 * Replaces ALL local data from a backup file (BACKUP.md — restore sequence). Steps happen
 * strictly in order: bounded read → strict decode → structural validation (nothing has been
 * written anywhere yet) → preview → active-workout pre-check → one all-or-nothing Room
 * transaction (delete-all in reverse-FK order, insert in FK order) → portable preferences in
 * ONE DataStore edit AFTER the database commit.
 *
 * Any exception inside the transaction rolls the whole thing back (Room guarantees this; a
 * real storage failure behaves like any other failure) and surfaces as
 * [RestoreFailedException] with the live dataset unchanged. Preference-application failure
 * does NOT roll back the database; the result reports that settings could not be applied.
 *
 * Restore validates structure only and inserts rows verbatim — including legacy anomaly
 * shapes the v1→v2 migration can produce. Built-in exercises keep their fixed UUIDs, so the
 * idempotent catalog seeding (`INSERT OR IGNORE`) can never duplicate restored rows.
 */
class BackupRestorer(
    private val database: LiftLogDatabase,
    private val backupDao: BackupDao,
    private val settings: BackupSettingsPort,
    /**
     * Test seam: called inside the transaction after each inserted row, with the table name
     * and the row's index in that table's array. A no-op in production; tests throw through
     * it to simulate a mid-transaction write failure.
     */
    private val onRowInserted: (tableName: String, indexInTable: Int) -> Unit = { _, _ -> },
) {

    /** Per-table row counts of a decoded, validated backup (the restore preview). */
    data class BackupPreview(
        val rowCountByTable: Map<String, Int>,
        val exportedAtEpochMs: Long,
        val appVersionName: String,
    )

    /** Result of a completed restore. */
    data class RestoreResult(
        val rowCountByTable: Map<String, Int>,
        val settingsApplied: Boolean,
    )

    /** Reads, decodes, and validates the source; returns the preview counts. Writes nothing. */
    suspend fun preview(source: () -> InputStream) = loadAndValidate(source).let { file ->
        BackupPreview(
            rowCountByTable = file.tables.rowCounts(),
            exportedAtEpochMs = file.exportedAtEpochMs,
            appVersionName = file.appVersionName,
        )
    }

    /**
     * Performs the full restore of [source]. Throws [BackupTooLargeException],
     * [BackupFormatException], [BackupValidationException], or [ActiveWorkoutPendingException]
     * before any write happens; throws [RestoreFailedException] if the transaction fails.
     */
    suspend fun restore(source: () -> InputStream): RestoreResult {
        val file = loadAndValidate(source)
        if (backupDao.countUnfinishedSessions() > 0) {
            throw ActiveWorkoutPendingException(
                "Finish or discard your active workout before restoring.",
            )
        }
        val rowCountByTable = file.tables.rowCounts()
        try {
            database.withTransaction {
                // Delete-all in reverse-FK order, then insert in FK order.
                backupDao.deleteAllSetEntries()
                backupDao.deleteAllSessionExercises()
                backupDao.deleteAllSessions()
                backupDao.deleteAllRoutineExercises()
                backupDao.deleteAllRoutines()
                backupDao.deleteAllBodyweightMeasurements()
                backupDao.deleteAllExercises()

                val exercises = file.tables.exercises.map { it.toEntity() }
                backupDao.insertExercises(exercises)
                exercises.forEachIndexed { index, _ -> onRowInserted("exercises", index) }

                val routines = file.tables.workoutRoutines.map { it.toEntity() }
                backupDao.insertRoutines(routines)
                routines.forEachIndexed { index, _ -> onRowInserted("workout_routines", index) }

                val routineExercises = file.tables.routineExercises.map { it.toEntity() }
                backupDao.insertRoutineExercises(routineExercises)
                routineExercises.forEachIndexed { index, _ ->
                    onRowInserted("routine_exercises", index)
                }

                val sessions = file.tables.workoutSessions.map { it.toEntity() }
                backupDao.insertSessions(sessions)
                sessions.forEachIndexed { index, _ -> onRowInserted("workout_sessions", index) }

                val sessionExercises = file.tables.sessionExercises.map { it.toEntity() }
                backupDao.insertSessionExercises(sessionExercises)
                sessionExercises.forEachIndexed { index, _ ->
                    onRowInserted("session_exercises", index)
                }

                val setEntries = file.tables.setEntries.map { it.toEntity() }
                backupDao.insertSetEntries(setEntries)
                setEntries.forEachIndexed { index, _ -> onRowInserted("set_entries", index) }

                val bodyweight = file.tables.bodyweightMeasurements.map { it.toEntity() }
                backupDao.insertBodyweightMeasurements(bodyweight)
                bodyweight.forEachIndexed { index, _ ->
                    onRowInserted("bodyweight_measurements", index)
                }
            }
        } catch (error: Exception) {
            throw RestoreFailedException(
                "Restore failed and your data was not changed. ${error.message.orEmpty()}".trim(),
                error,
            )
        }

        // Preferences are applied AFTER the database commit; a failure here is reported, not
        // rolled back (BACKUP.md — restore step 8).
        val settingsApplied = runCatching {
            settings.writePortable(
                PortablePreferences(
                    weightUnit = file.preferences.weightUnit,
                    appearance = file.preferences.appearance,
                    visualStyle = file.preferences.visualStyle,
                ),
            )
        }.isSuccess
        return RestoreResult(rowCountByTable = rowCountByTable, settingsApplied = settingsApplied)
    }

    private suspend fun loadAndValidate(source: () -> InputStream): BackupFile {
        val bytes = readAllBounded(source())
        val file = BackupCodec.decode(bytes)
        BackupValidator.validate(file)
        return file
    }

    private fun BackupTables.rowCounts(): Map<String, Int> = linkedMapOf(
        "exercises" to exercises.size,
        "workout_routines" to workoutRoutines.size,
        "routine_exercises" to routineExercises.size,
        "workout_sessions" to workoutSessions.size,
        "session_exercises" to sessionExercises.size,
        "set_entries" to setEntries.size,
        "bodyweight_measurements" to bodyweightMeasurements.size,
    )
}