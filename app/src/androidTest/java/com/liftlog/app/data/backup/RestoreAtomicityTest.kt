package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.TestDatabaseHarness
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SIMULATED WRITE FAILURE (not a real ENOSPC test): populate the database, snapshot every
 * table, run a restore of a valid backup with the injectable hook throwing after the first
 * set_entries insert — so deletes AND inserts have already happened — assert
 * [RestoreFailedException], then assert every table equals the pre-restore snapshot. This
 * proves Room's transaction rollback leaves the live dataset unchanged; real disk-full
 * behavior is covered only by the same rollback path and is not separately tested
 * (BACKUP.md — failure and rollback behavior).
 */
@RunWith(AndroidJUnit4::class)
class RestoreAtomicityTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var settings: DataStoreBackupSettings
    private lateinit var backupFile: File

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        harness = TestDatabaseHarness.forContext("backup_atomicity")
        database = harness.factory().create()
        settings = BackupTestData.settingsPort(context, "atomicity")
        BackupTestData.populateSevenTables(database)
        settings.writePortable(PortablePreferences(weightUnit = "LB", appearance = "DARK"))
        backupFile = File(context.filesDir, "backup_atomicity.json")
        BackupExporter(database, database.backupDao(), settings, "0.1.0").export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
    }

    @After
    fun tearDown() {
        database.close()
        backupFile.delete()
        File(backupFile.parentFile, "test_backup_settings_atomicity.preferences_pb").delete()
        harness.cleanup()
    }

    @Test
    fun simulatedWriteFailureMidTransactionRollsBackEverything() = runBlocking {
        val before = snapshot()

        val failingRestorer = BackupRestorer(
            database = database,
            backupDao = database.backupDao(),
            settings = settings,
            onRowInserted = { tableName, _ ->
                if (tableName == "set_entries") {
                    throw IllegalStateException("Simulated write failure inside the transaction")
                }
            },
        )
        try {
            failingRestorer.restore { backupFile.inputStream() }
            fail("Expected RestoreFailedException from the simulated write failure")
        } catch (expected: RestoreFailedException) {
            require(expected.message!!.contains("not changed"))
        }

        val after = snapshot()
        assertEquals(before.exercises, after.exercises)
        assertEquals(before.routines, after.routines)
        assertEquals(before.routineExercises, after.routineExercises)
        assertEquals(before.sessions, after.sessions)
        assertEquals(before.sessionExercises, after.sessionExercises)
        assertEquals(before.setEntries, after.setEntries)
        assertEquals(before.bodyweight, after.bodyweight)
        // The failed restore must not have applied preferences either.
        assertEquals(PortablePreferences(weightUnit = "LB", appearance = "DARK"), settings.readPortable())
    }

    private suspend fun snapshot() = TableSnapshot(
        exercises = database.backupDao().getAllExercises(),
        routines = database.backupDao().getAllRoutines(),
        routineExercises = database.backupDao().getAllRoutineExercises(),
        sessions = database.backupDao().getAllSessions(),
        sessionExercises = database.backupDao().getAllSessionExercises(),
        setEntries = database.backupDao().getAllSetEntries(),
        bodyweight = database.backupDao().getAllBodyweightMeasurements(),
    )

    private data class TableSnapshot(
        val exercises: List<com.liftlog.app.data.db.entity.ExerciseEntity>,
        val routines: List<com.liftlog.app.data.db.entity.WorkoutRoutineEntity>,
        val routineExercises: List<com.liftlog.app.data.db.entity.RoutineExerciseEntity>,
        val sessions: List<com.liftlog.app.data.db.entity.WorkoutSessionEntity>,
        val sessionExercises: List<com.liftlog.app.data.db.entity.SessionExerciseEntity>,
        val setEntries: List<com.liftlog.app.data.db.entity.SetEntryEntity>,
        val bodyweight: List<com.liftlog.app.data.db.entity.BodyweightMeasurementEntity>,
    )
}