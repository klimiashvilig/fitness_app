package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.SeedExercises
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.data.repo.RoomAnalyticsRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    @Test
    fun editedBuiltInExerciseSurvivesBackupRoundTripAndReseeding() = runBlocking {
        val sourceRepo = RoomExerciseRepository(sourceDb.exerciseDao())
        sourceRepo.ensureCatalogSeeded()
        val benchPressId = SeedExercises.catalog.first { it.name == "Bench Press" }.exerciseId
        // Edit every catalog-owned field of the built-in (built-ins are fully editable).
        sourceRepo.saveExercise(
            sourceRepo.getExercise(benchPressId)!!.copy(
                name = "My Bench Press",
                category = ExerciseCategory.BACK,
                equipment = "Machine",
                exerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD,
                loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
                weightConvention = WeightConvention.PER_ITEM,
                defaultRepMin = 5,
                defaultRepMax = 12,
            ),
        )

        val exporter = BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings.port, "0.1.0")
        exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        BackupRestorer(targetDb, targetDb.backupDao(), targetSettings.port).restore {
            backupFile.inputStream()
        }

        val targetRepo = RoomExerciseRepository(targetDb.exerciseDao())
        val restored = targetRepo.getExercise(benchPressId)
        assertNotNull("The edited built-in must come across in the backup", restored)
        assertEquals("My Bench Press", restored!!.name)
        assertEquals(ExerciseCategory.BACK, restored.category)
        assertEquals("Machine", restored.equipment)
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, restored.loadMode)
        assertEquals(WeightConvention.PER_ITEM, restored.weightConvention)
        assertEquals(5, restored.defaultRepMin)
        assertEquals(12, restored.defaultRepMax)

        // Re-seeding on the target fills the rest of the catalog but must never overwrite the
        // edited built-in (INSERT OR IGNORE keyed on the frozen UUID).
        targetRepo.ensureCatalogSeeded()
        val afterReseed = targetRepo.getExercise(benchPressId)!!
        assertEquals("The edit must survive re-seeding", "My Bench Press", afterReseed.name)
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, afterReseed.loadMode)
        assertEquals(5, afterReseed.defaultRepMin)
        assertEquals(12, afterReseed.defaultRepMax)
    }

    @Test
    fun restoreOfOldPushUpRowIsCorrectedByReseeding() = runBlocking {
        // An install from before the bodyweight-only fix: the source library holds the SHIPPED
        // Push-up row (BODYWEIGHT_PLUS_LOAD + COMBINED_TOTAL). The backup carries it across …
        val pushUpId = "2417a0c4-0157-481b-bbf4-ecb5836a8189"
        sourceDb.backupDao().insertExercises(
            listOf(
                ExerciseEntity(
                    exerciseId = pushUpId,
                    name = "Push-up",
                    category = ExerciseCategory.CHEST,
                    equipment = "Bodyweight",
                    exerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD,
                    loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
                    measurementMode = MeasurementMode.REPS,
                    weightConvention = WeightConvention.COMBINED_TOTAL,
                    defaultRepMin = null,
                    defaultRepMax = null,
                    defaultDurationMinSeconds = null,
                    defaultDurationMaxSeconds = null,
                    isCustom = false,
                    isArchived = false,
                    createdAt = SeedExercises.CATALOG_FROZEN_AT,
                    updatedAt = SeedExercises.CATALOG_FROZEN_AT,
                ),
            ),
        )
        val exporter = BackupExporter(sourceDb, sourceDb.backupDao(), sourceSettings.port, "0.1.0")
        exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        BackupRestorer(targetDb, targetDb.backupDao(), targetSettings.port).restore {
            backupFile.inputStream()
        }

        val targetRepo = RoomExerciseRepository(targetDb.exerciseDao())
        // … and the frozen correction runs when the restored library is re-seeded.
        targetRepo.ensureCatalogSeeded()
        val pushUp = targetRepo.getExercise(pushUpId)
        assertNotNull("The restored Push-up row must survive", pushUp)
        assertEquals(ExerciseType.BODYWEIGHT_ONLY, pushUp!!.exerciseType)
        assertEquals(LoadMode.BODYWEIGHT_ONLY, pushUp.loadMode)
        assertEquals(WeightConvention.NONE, pushUp.weightConvention)
        assertEquals(
            "The correction must not duplicate the row",
            1,
            targetDb.backupDao().getAllExercises().count { it.exerciseId == pushUpId },
        )
    }
}