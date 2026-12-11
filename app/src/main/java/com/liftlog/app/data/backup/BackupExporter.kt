package com.liftlog.app.data.backup

import androidx.room.withTransaction
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.BackupDao
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException

/**
 * Writes a full backup file (BACKUP.md — export sequence). Everything is read inside ONE
 * Room transaction (a single consistent snapshot), encoded, size-checked against the
 * counted-byte ceiling, written to a caller-supplied destination stream, then VERIFIED by
 * re-reading the destination through a second stream: SHA-256 comparison, decode,
 * validation, and per-table row counts against the snapshot. Only a fully verified export
 * records the last-backup timestamp; anything else reports "written but NOT verified".
 *
 * The exporter never touches android.net.Uri — the UI supplies stream suppliers, which
 * keeps this class testable.
 */
class BackupExporter(
    private val database: LiftLogDatabase,
    private val backupDao: BackupDao,
    private val settings: BackupSettingsPort,
    private val appVersionName: String,
) {

    /** Outcome of an export attempt. */
    sealed class ExportOutcome {
        /** The file was written AND verified; the last-backup timestamp was recorded. */
        data class Verified(
            val byteCount: Int,
            val rowCountByTable: Map<String, Int>,
            val exportedAtEpochMs: Long,
        ) : ExportOutcome()

        /** The file was written, but re-verification failed; NOT recorded as a backup. */
        data class WrittenNotVerified(val reason: String) : ExportOutcome()
    }

    /**
     * Exports the full dataset. [openDestination] opens the write stream; the caller closes
     * it. [openForVerification] must re-open the written destination for reading (a second,
     * independent stream) so the verification checks what actually landed on storage.
     */
    suspend fun export(
        openDestination: () -> OutputStream,
        openForVerification: () -> InputStream,
    ): ExportOutcome {
        val snapshot = database.withTransaction {
            BackupTables(
                exercises = backupDao.getAllExercises().map { it.toDto() },
                workoutRoutines = backupDao.getAllRoutines().map { it.toDto() },
                routineExercises = backupDao.getAllRoutineExercises().map { it.toDto() },
                workoutSessions = backupDao.getAllSessions().map { it.toDto() },
                sessionExercises = backupDao.getAllSessionExercises().map { it.toDto() },
                setEntries = backupDao.getAllSetEntries().map { it.toDto() },
                bodyweightMeasurements = backupDao.getAllBodyweightMeasurements().map { it.toDto() },
            )
        }
        val portable = settings.readPortable()
        val payload = BackupFile(
            formatVersion = BackupCodec.FORMAT_VERSION,
            schemaVersion = LiftLogDatabase.CURRENT_VERSION,
            appVersionName = appVersionName,
            exportedAtEpochMs = System.currentTimeMillis(),
            tables = snapshot,
            preferences = BackupPreferences(
                weightUnit = portable.weightUnit,
                appearance = portable.appearance,
                visualStyle = portable.visualStyle,
            ),
        )
        val bytes = BackupCodec.encode(payload)
        if (bytes.size > MAX_BACKUP_BYTES) {
            throw BackupTooLargeException(
                "The backup would be larger than ${MAX_BACKUP_BYTES / (1024 * 1024)} MiB; nothing was written.",
            )
        }

        openDestination().use { stream ->
            stream.write(bytes)
            stream.flush()
        }

        return try {
            val readBack = readAllBounded(openForVerification())
            val expectedHash = sha256Hex(bytes)
            val actualHash = sha256Hex(readBack)
            if (expectedHash != actualHash) {
                throw IllegalStateException("The file read back differs from what was written.")
            }
            val decoded = BackupCodec.decode(readBack)
            BackupValidator.validate(decoded)
            val expectedCounts = snapshot.rowCounts()
            val actualCounts = decoded.tables.rowCounts()
            if (expectedCounts != actualCounts) {
                throw IllegalStateException("Row counts differ between the snapshot and the file.")
            }
            settings.recordBackup(payload.exportedAtEpochMs)
            ExportOutcome.Verified(
                byteCount = bytes.size,
                rowCountByTable = expectedCounts,
                exportedAtEpochMs = payload.exportedAtEpochMs,
            )
        } catch (cancellation: CancellationException) {
            // A cancelled export is not a verification failure; it propagates as cancellation.
            throw cancellation
        } catch (error: Exception) {
            ExportOutcome.WrittenNotVerified(
                error.message ?: "The written backup could not be verified.",
            )
        }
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

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}