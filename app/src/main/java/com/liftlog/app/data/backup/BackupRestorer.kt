package com.liftlog.app.data.backup

import androidx.room.withTransaction
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.BackupDao
import java.io.InputStream
import kotlinx.coroutines.CancellationException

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
     * Test seam: called inside the transaction at fixed stages — "after_deletes" once all
     * deletes are done, then "after_insert:<tableName>" after each table's batch insert.
     * A no-op in production; tests throw (or cancel) through it to simulate a mid-transaction
     * write failure at a precise point.
     */
    private val onStage: (stage: String) -> Unit = { },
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
                onStage("after_deletes")

                backupDao.insertExercises(file.tables.exercises.map { it.toEntity() })
                onStage("after_insert:exercises")

                backupDao.insertRoutines(file.tables.workoutRoutines.map { it.toEntity() })
                onStage("after_insert:workout_routines")

                backupDao.insertRoutineExercises(file.tables.routineExercises.map { it.toEntity() })
                onStage("after_insert:routine_exercises")

                backupDao.insertSessions(file.tables.workoutSessions.map { it.toEntity() })
                onStage("after_insert:workout_sessions")

                backupDao.insertSessionExercises(file.tables.sessionExercises.map { it.toEntity() })
                onStage("after_insert:session_exercises")

                backupDao.insertSetEntries(file.tables.setEntries.map { it.toEntity() })
                onStage("after_insert:set_entries")

                backupDao.insertBodyweightMeasurements(
                    file.tables.bodyweightMeasurements.map { it.toEntity() },
                )
                onStage("after_insert:bodyweight_measurements")
            }
        } catch (cancellation: CancellationException) {
            // Cancellation rolls the transaction back like any other exception, but must
            // NOT be reported as a restore failure — the coroutine is ending, not the restore.
            throw cancellation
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