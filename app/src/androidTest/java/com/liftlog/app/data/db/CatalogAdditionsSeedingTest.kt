package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.backup.BackupExporter
import com.liftlog.app.data.backup.BackupRestorer
import com.liftlog.app.data.backup.BackupTestData
import com.liftlog.app.data.backup.SettingsFixture
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Catalog-ADDITION contract against real isolated encrypted databases: a database that
 * already holds the pre-addition built-ins (the 53 rows that existed before the three new
 * LEGS exercises) receives EXACTLY the new rows on the next catalog seeding, with user edits
 * and archived state untouched — and a backup export → restore round trip still works on the
 * resulting database (the fixed-UUID identities make the merge lossless).
 */
@RunWith(AndroidJUnit4::class)
class CatalogAdditionsSeedingTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var repository: RoomExerciseRepository
    private lateinit var harnessTarget: TestDatabaseHarness
    private lateinit var targetDatabase: LiftLogDatabase
    private lateinit var targetSettings: SettingsFixture
    private lateinit var backupFile: File

    private val newIds = setOf(
        "c861db39-6424-404b-a4d3-e6a0a054fdce", // Spanish Squat Isometric
        "ce103789-713e-43b4-98cc-9181058801d4", // Tempo Split Squat
        "0905ebf1-9c1d-4501-806d-d187cd717e78", // Copenhagen Plank
    )

    /** The pre-addition catalog: every frozen row except the three new UUIDs. */
    private val preAdditionCatalog = SeedExercises.catalog.filter { it.exerciseId !in newIds }

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("catalog_additions")
        database = harness.factory().create()
        repository = RoomExerciseRepository(database.exerciseDao())
        harnessTarget = TestDatabaseHarness.forContext("catalog_additions_target")
        targetDatabase = harnessTarget.factory().create()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        targetSettings = BackupTestData.settingsPort(context, "catalog_additions_target")
        backupFile = File(context.filesDir, "catalog_additions_backup.json")
        // Sanity: the "old" baseline really is the 53-row catalog.
        assertEquals(53, preAdditionCatalog.size)
        assertEquals(3, SeedExercises.catalog.size - preAdditionCatalog.size)
    }

    @After
    fun tearDown() {
        database.close()
        targetDatabase.close()
        backupFile.delete()
        targetSettings.close()
        harness.cleanup()
        harnessTarget.cleanup()
    }

    @Test
    fun existingDatabaseGainsExactlyTheThreeNewRowsWithUserStateIntact() = runBlocking {
        // Simulate the pre-addition install: only the old 53 built-ins exist.
        database.exerciseDao().insertIfAbsent(preAdditionCatalog)
        assertEquals(53, repository.getExercises(includeArchived = true).size)

        // The user renames + archives a built-in and creates a custom exercise.
        val squatId = preAdditionCatalog.first { it.name == "Squat" }.exerciseId
        repository.saveExercise(
            repository.getExercise(squatId)!!.copy(name = "My Squat", isArchived = true),
        )
        val custom = repository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "My Custom Curl",
                category = ExerciseCategory.BICEPS,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.REPS,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = null,
                defaultRepMax = null,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )

        // The next launch seeds the updated catalog into this existing database.
        val nextLaunch = RoomExerciseRepository(database.exerciseDao())
        nextLaunch.ensureCatalogSeeded()

        val all = nextLaunch.getExercises(includeArchived = true)
        assertEquals("53 old + 3 new + 1 custom", 57, all.size)

        // Exactly the three new rows arrived, with their frozen identities and configuration.
        val expected = listOf(
            Triple("Spanish Squat Isometric", ExerciseType.TIMED, WeightConvention.NONE),
            Triple("Tempo Split Squat", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
            Triple("Copenhagen Plank", ExerciseType.TIMED, WeightConvention.NONE),
        )
        expected.forEach { (name, type, convention) ->
            val row = all.firstOrNull { it.name == name }
            assertNotNull("New catalog row must be seeded: $name", row)
            row!!
            assertEquals(ExerciseCategory.LEGS, row.category)
            assertEquals(type, row.exerciseType)
            assertEquals(convention, row.weightConvention)
            assertFalse(row.isCustom)
            assertFalse(row.isArchived)
            assertTrue("Seeded under its fixed UUID", row.exerciseId in newIds)
        }

        // User edits and archived state are untouched by the addition.
        val squat = nextLaunch.getExercise(squatId)!!
        assertEquals("My Squat", squat.name)
        assertTrue(squat.isArchived)
        assertNotNull(nextLaunch.getExercise(custom.exerciseId))
    }

    @Test
    fun backupExportRestoreRoundTripWorksOnTheUpdatedCatalog() = runBlocking {
        database.exerciseDao().insertIfAbsent(preAdditionCatalog)
        RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded()
        val custom = repository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "Backup Check Press",
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.REPS,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = null,
                defaultRepMax = null,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
        assertEquals(57, repository.getExercises(includeArchived = true).size)

        // Export → restore into a fresh database: every row (56 built-ins + 1 custom)
        // comes across byte-for-byte, and re-seeding after the restore duplicates nothing.
        val exporter = BackupExporter(database, database.backupDao(), targetSettings.port, "0.1.0")
        exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        BackupRestorer(targetDatabase, targetDatabase.backupDao(), targetSettings.port).restore {
            backupFile.inputStream()
        }
        assertEquals(
            database.backupDao().getAllExercises(),
            targetDatabase.backupDao().getAllExercises(),
        )
        RoomExerciseRepository(targetDatabase.exerciseDao()).ensureCatalogSeeded()
        val after = targetDatabase.backupDao().getAllExercises()
        val ids = after.map { it.exerciseId }
        assertEquals("exercise_id must never appear twice", ids.size, ids.toSet().size)
        assertEquals(57, after.size)
        assertNotNull(targetDatabase.exerciseDao().getById(custom.exerciseId))
        newIds.forEach { id ->
            assertNotNull("New catalog row must survive the round trip", targetDatabase.exerciseDao().getById(id))
        }
    }
}