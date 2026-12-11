package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.SeedExercises
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.data.repo.RoomAnalyticsRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Full round trip: populate all seven tables (custom + archived + built-in exercise, a
 * routine with slots, a completed weight session with warm-up sets, a DURATION session,
 * several bodyweight rows, non-default preferences), export to a file, restore into a fresh
 * database, then compare ALL seven tables row by row and one analytics projection before vs
 * after (BACKUP.md acceptance).
 */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {

    private lateinit var harnessSource: TestDatabaseHarness
    private lateinit var harnessTarget: TestDatabaseHarness
    private lateinit var sourceDb: LiftLogDatabase
    private lateinit var targetDb: LiftLogDatabase
    private lateinit var sourceSettings: SettingsFixture
    private lateinit var targetSettings: SettingsFixture
    private lateinit var backupFile: File

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        harnessSource = TestDatabaseHarness.forContext("backup_rt_source")
        harnessTarget = TestDatabaseHarness.forContext("backup_rt_target")
        sourceDb = harnessSource.factory().create()
        targetDb = harnessTarget.factory().create()
        sourceSettings = BackupTestData.settingsPort(context, "rt_source")
        targetSettings = BackupTestData.settingsPort(context, "rt_target")
        BackupTestData.populateSevenTables(sourceDb)
        sourceSettings.port.writePortable(
            PortablePreferences(weightUnit = "LB", appearance = "LIGHT", visualStyle = "RETRO"),
        )
        backupFile = File(context.filesDir, "backup_roundtrip.json")
    }

    @After
    fun tearDown() {
        sourceDb.close()
        targetDb.close()
        backupFile.delete()
        sourceSettings.close()
        targetSettings.close()
        harnessSource.cleanup()
        harnessTarget.cleanup()
    }

    @Test
    fun exportThenRestoreReproducesEveryTableAndAnalyticsOutput() = runBlocking {
        val exporter = BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings.port, "0.1.0")
        val outcome = exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        assertTrue("Export must verify: $outcome", outcome is BackupExporter.ExportOutcome.Verified)

        val analyticsBefore = RoomAnalyticsRepository(sourceDb.analyticsDao()).getTrainedExercises()

        val restorer = BackupRestorer(targetDb, targetDb.backupDao(), targetSettings.port)
        val result = restorer.restore { backupFile.inputStream() }
        assertTrue(result.settingsApplied)

        // All seven tables, row by row (entity equality covers every field).
        assertEquals(sourceDb.backupDao().getAllExercises(), targetDb.backupDao().getAllExercises())
        assertEquals(sourceDb.backupDao().getAllRoutines(), targetDb.backupDao().getAllRoutines())
        assertEquals(
            sourceDb.backupDao().getAllRoutineExercises(),
            targetDb.backupDao().getAllRoutineExercises(),
        )
        assertEquals(sourceDb.backupDao().getAllSessions(), targetDb.backupDao().getAllSessions())
        assertEquals(
            sourceDb.backupDao().getAllSessionExercises(),
            targetDb.backupDao().getAllSessionExercises(),
        )
        assertEquals(sourceDb.backupDao().getAllSetEntries(), targetDb.backupDao().getAllSetEntries())
        assertEquals(
            sourceDb.backupDao().getAllBodyweightMeasurements(),
            targetDb.backupDao().getAllBodyweightMeasurements(),
        )

        // One analytics projection matches before vs after.
        assertEquals(
            analyticsBefore,
            RoomAnalyticsRepository(targetDb.analyticsDao()).getTrainedExercises(),
        )

        // Non-default preferences came across in one edit.
        assertEquals(
            PortablePreferences(weightUnit = "LB", appearance = "LIGHT", visualStyle = "RETRO"),
            targetSettings.port.readPortable(),
        )
        // The last-backup timestamp stays on the source device only.
        assertNull(targetSettings.port.lastBackupEpochMs())
    }

    @Test
    fun restoredBuiltInExercisesAreNeverDuplicatedByCatalogSeeding() = runBlocking {
        val exporter = BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings.port, "0.1.0")
        exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        BackupRestorer(targetDb, targetDb.backupDao(), targetSettings.port).restore {
            backupFile.inputStream()
        }
        val restored = targetDb.backupDao().getAllExercises()
        // The idempotent INSERT OR IGNORE seeding path runs again after a restore. It fills
        // the catalog back up, so the correct invariant is: no exercise_id appears twice, the
        // restored rows survive exactly once, and the restored built-in is not duplicated.
        RoomExerciseRepository(targetDb.exerciseDao()).ensureCatalogSeeded()
        val after = targetDb.backupDao().getAllExercises()
        val ids = after.map { it.exerciseId }
        assertEquals("exercise_id must never appear twice", ids.size, ids.toSet().size)
        assertEquals(after.size, SeedExercises.catalog.size + 2) // 2 custom + full catalog
        val restoredBuiltInId = SeedExercises.catalog.first().exerciseId
        assertEquals(1, after.count { it.exerciseId == restoredBuiltInId })
        restored.forEach { row ->
            assertEquals(1, after.count { it.exerciseId == row.exerciseId })
            assertEquals(row, after.first { it.exerciseId == row.exerciseId })
        }
    }
}