package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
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
    private lateinit var sourceSettings: DataStoreBackupSettings
    private lateinit var targetSettings: DataStoreBackupSettings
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
        sourceSettings.writePortable(
            PortablePreferences(weightUnit = "LB", appearance = "LIGHT", visualStyle = "RETRO"),
        )
        backupFile = File(context.filesDir, "backup_roundtrip.json")
    }

    @After
    fun tearDown() {
        sourceDb.close()
        targetDb.close()
        backupFile.delete()
        File(backupFile.parentFile, "test_backup_settings_rt_source.preferences_pb").delete()
        File(backupFile.parentFile, "test_backup_settings_rt_target.preferences_pb").delete()
        harnessSource.cleanup()
        harnessTarget.cleanup()
    }

    @Test
    fun exportThenRestoreReproducesEveryTableAndAnalyticsOutput() = runBlocking {
        val exporter = BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings, "0.1.0")
        val outcome = exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        assertTrue("Export must verify: $outcome", outcome is BackupExporter.ExportOutcome.Verified)

        val analyticsBefore = RoomAnalyticsRepository(sourceDb.analyticsDao()).getTrainedExercises()

        val restorer = BackupRestorer(targetDb, targetDb.backupDao(), targetSettings)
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
            targetSettings.readPortable(),
        )
        // The last-backup timestamp stays on the source device only.
        assertNull(targetSettings.lastBackupEpochMs())
    }

    @Test
    fun restoredBuiltInExercisesAreNeverDuplicatedByCatalogSeeding() = runBlocking {
        val exporter = BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings, "0.1.0")
        exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        BackupRestorer(targetDb, targetDb.backupDao(), targetSettings).restore {
            backupFile.inputStream()
        }
        val before = targetDb.backupDao().getAllExercises().size
        // The idempotent INSERT OR IGNORE seeding path runs again after a restore.
        RoomExerciseRepository(targetDb.exerciseDao()).ensureCatalogSeeded()
        assertEquals(before, targetDb.backupDao().getAllExercises().size)
    }
}