package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.TestDatabaseHarness
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * SIMULATED WRITE FAILURE (not a real ENOSPC test): populate the live database with a known
 * dataset, snapshot all seven tables, then restore a DIFFERENT valid backup with the stage
 * hook throwing at each failure point in turn — "after_deletes", "after_insert:exercises",
 * "after_insert:set_entries", and "after_insert:bodyweight_measurements" (the last insert,
 * just before commit). For every point: [RestoreFailedException] is thrown and every table
 * equals the pre-restore snapshot row for row, with the DataStore preferences untouched.
 * A control run without a failure proves the restore really replaces the data (so the
 * rollback assertions are not vacuous). This proves Room's transaction rollback leaves the
 * live dataset unchanged; real disk-full behavior is covered only by the same rollback path
 * and is not separately tested (BACKUP.md — failure and rollback behavior).
 */
@RunWith(AndroidJUnit4::class)
class RestoreAtomicityTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var harnessSource: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var settingsFixture: SettingsFixture
    private lateinit var backupFile: File

    @Before
    fun setUp() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            harness = TestDatabaseHarness.forContext("backup_atomicity")
            database = harness.factory().create()
            settingsFixture = BackupTestData.settingsPort(context, "atomicity")
            BackupTestData.populateSevenTables(database)
            settingsFixture.port.writePortable(
                PortablePreferences(weightUnit = "LB", appearance = "DARK"),
            )

            // A DIFFERENT valid backup: the shared seven-table dataset plus an extra custom
            // exercise, an extra completed session with its own set, and an extra bodyweight
            // row — and different portable preferences.
            harnessSource = TestDatabaseHarness.forContext("backup_atomicity_src")
            val sourceDb = harnessSource.factory().create()
            BackupTestData.populateSevenTables(sourceDb)
            val extraExercise = BackupTestData.customExercise("ex-extra")
            sourceDb.backupDao().insertExercises(listOf(extraExercise))
            sourceDb.backupDao().insertSessions(
                listOf(BackupTestData.session("se-extra", "Extra day", routineId = null)),
            )
            sourceDb.backupDao().insertSessionExercises(
                listOf(BackupTestData.sessionExercise("sx-x1", "se-extra", "ex-extra")),
            )
            sourceDb.backupDao().insertSetEntries(
                listOf(BackupTestData.weightSet("st-x1", "sx-x1", 1, 42.0)),
            )
            sourceDb.backupDao().insertBodyweightMeasurements(
                listOf(BackupTestData.bodyweight("bw-extra", 99.9)),
            )

            backupFile = File(context.filesDir, "backup_atomicity.json")
            val sourceSettings = BackupTestData.settingsPort(context, "atomicity_src")
            sourceSettings.port.writePortable(
                PortablePreferences(weightUnit = "KG", appearance = "LIGHT", visualStyle = "RETRO"),
            )
            try {
                BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings.port, "0.1.0").export(
                    openDestination = { backupFile.outputStream() },
                    openForVerification = { backupFile.inputStream() },
                )
            } finally {
                sourceDb.close()
                sourceSettings.close()
            }
        }
    }

    @After
    fun tearDown() {
        database.close()
        backupFile.delete()
        settingsFixture.close()
        harness.cleanup()
        harnessSource.cleanup()
    }

    @Test
    fun simulatedWriteFailureAtEachStageRollsBackEverything() = runBlocking {
        val liveBefore = snapshot()
        val livePreferences = settingsFixture.port.readPortable()

        for (stage in FAILURE_STAGES) {
            val failingRestorer = BackupRestorer(
                database = database,
                backupDao = database.backupDao(),
                settings = settingsFixture.port,
                onStage = { current ->
                    if (current == stage) {
                        throw IllegalStateException("Simulated write failure at $stage")
                    }
                },
            )
            try {
                failingRestorer.restore { backupFile.inputStream() }
                fail("Expected RestoreFailedException when failing at $stage")
            } catch (expected: RestoreFailedException) {
                require(expected.message!!.contains("not changed")) {
                    "Unexpected message when failing at $stage: ${expected.message}"
                }
            }

            assertTablesUnchanged(liveBefore, snapshot())
            assertEquals(
                "Preferences must not be applied when the restore fails at $stage",
                livePreferences,
                settingsFixture.port.readPortable(),
            )
        }
    }

    @Test
    fun controlRunWithoutFailureActuallyReplacesTheData() = runBlocking {
        val liveBefore = snapshot()
        assertTrue(
            "The control run needs a genuinely different backup than the live dataset",
            liveBefore.exercises.size < 4,
        )

        val result = BackupRestorer(
            database = database,
            backupDao = database.backupDao(),
            settings = settingsFixture.port,
        ).restore { backupFile.inputStream() }

        assertTrue(result.settingsApplied)
        val liveAfter = snapshot()
        // The restore really changed the data: every extra row of the backup is now present,
        // so the rollback assertions above are not passing vacuously.
        assertTrue(liveAfter.exercises.size > liveBefore.exercises.size)
        assertTrue(liveAfter.bodyweight.any { it.measurementId == "bw-extra" })
        assertTrue(liveAfter.sessions.any { it.sessionId == "se-extra" })
        assertTrue(liveAfter.setEntries.any { it.setId == "st-x1" })
        assertEquals(
            PortablePreferences(weightUnit = "KG", appearance = "LIGHT", visualStyle = "RETRO"),
            settingsFixture.port.readPortable(),
        )
    }

    @Test
    fun cancelledRestoreRollsBackAndLeavesTheJobCancelled() = runBlocking {
        val liveBefore = snapshot()
        val livePreferences = settingsFixture.port.readPortable()

        var restoreJob: Job? = null
        val cancellingRestorer = BackupRestorer(
            database = database,
            backupDao = database.backupDao(),
            settings = settingsFixture.port,
            onStage = { stage ->
                if (stage == "after_insert:set_entries") {
                    restoreJob?.cancel()
                    throw CancellationException("Restore cancelled mid-transaction")
                }
            },
        )
        restoreJob = launch { cancellingRestorer.restore { backupFile.inputStream() } }
        restoreJob.join()

        assertTrue("The restore job must end cancelled", restoreJob!!.isCancelled)
        // Cancellation rolled the transaction back and was NOT wrapped into a restore failure.
        assertTablesUnchanged(liveBefore, snapshot())
        assertEquals(livePreferences, settingsFixture.port.readPortable())
    }

    private fun assertTablesUnchanged(before: TableSnapshot, after: TableSnapshot) {
        assertEquals(before.exercises, after.exercises)
        assertEquals(before.routines, after.routines)
        assertEquals(before.routineExercises, after.routineExercises)
        assertEquals(before.sessions, after.sessions)
        assertEquals(before.sessionExercises, after.sessionExercises)
        assertEquals(before.setEntries, after.setEntries)
        assertEquals(before.bodyweight, after.bodyweight)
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

    private companion object {
        /** The failure points exercised by the rollback loop. */
        val FAILURE_STAGES = listOf(
            "after_deletes",
            "after_insert:exercises",
            "after_insert:set_entries",
            "after_insert:bodyweight_measurements",
        )
    }
}