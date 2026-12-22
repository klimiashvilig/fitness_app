package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.differsFromBuiltInCatalog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 3 seeding contract (ARCHITECTURE.md §5.4/§5.5, plan §6.1) against real isolated
 * encrypted version-1 databases via [TestDatabaseHarness] — production app data is never
 * touched.
 *
 * Covers: catalog population with stable fixed identities, idempotency, seeding against an
 * already-created v1 database (the Task 2 development-DB scenario that never sees
 * `onCreate`), preservation of user edits / archived state / custom exercises, and
 * restoration of a catalog row removed outside the app.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseCatalogSeedingTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var repository: RoomExerciseRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("seeding")
        database = harness.factory().create()
        repository = RoomExerciseRepository(database.exerciseDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun seedingPopulatesTheFrozenCatalogWithStableIdentities() = runBlocking {
        repository.ensureCatalogSeeded()

        val all = repository.getExercises(includeArchived = true)
        assertEquals(SeedExercises.catalog.size, all.size)

        SeedExercises.catalog.forEach { seed ->
            val loaded = repository.getExercise(seed.exerciseId)
            assertNotNull("Built-in ${seed.name} must exist under its fixed UUID", loaded)
            loaded!!
            assertEquals(seed.name, loaded.name)
            assertEquals(seed.category, loaded.category)
            assertEquals(seed.exerciseType, loaded.exerciseType)
            assertEquals(seed.weightConvention, loaded.weightConvention)
            assertFalse(loaded.isCustom)
            assertFalse(loaded.isArchived)
        }
    }

    @Test
    fun seedingIsIdempotentAndNeverTouchesExistingRows() = runBlocking {
        repository.ensureCatalogSeeded()
        val before = repository.getExercises(includeArchived = true)

        // A fresh repository instance simulates the next app launch re-running seeding.
        val nextLaunchRepository = RoomExerciseRepository(database.exerciseDao())
        nextLaunchRepository.ensureCatalogSeeded()

        val after = repository.getExercises(includeArchived = true)
        assertEquals("Seeding must not duplicate rows", before.size, after.size)
        before.forEach { row ->
            val same = after.first { it.exerciseId == row.exerciseId }
            assertEquals(row.name, same.name)
            assertEquals(row.updatedAt, same.updatedAt)
        }
    }

    @Test
    fun seedingOnAlreadyCreatedDatabasePreservesUserEditsArchivesAndCustoms() = runBlocking {
        repository.ensureCatalogSeeded()

        // User renames a built-in exercise and archives it.
        val benchPressId = SeedExercises.catalog.first { it.name == "Bench Press" }.exerciseId
        repository.saveExercise(repository.getExercise(benchPressId)!!.copy(name = "My Bench Press", isArchived = true))

        // User fully reconfigures ANOTHER built-in: category, load handling, and default
        // targets — built-ins are editable like custom exercises, and the edits must survive
        // re-seeding exactly like a rename does.
        val squatId = SeedExercises.catalog.first { it.name == "Squat" }.exerciseId
        repository.saveExercise(
            repository.getExercise(squatId)!!.copy(
                category = ExerciseCategory.CORE,
                exerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD,
                loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
                weightConvention = WeightConvention.PER_ITEM,
                defaultRepMin = 5,
                defaultRepMax = 12,
            ),
        )

        // User creates a custom exercise.
        val custom = repository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "Custom Press",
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

        // Simulate the next launch on this already-existing version-1 database.
        val nextLaunchRepository = RoomExerciseRepository(database.exerciseDao())
        nextLaunchRepository.ensureCatalogSeeded()

        val renamed = nextLaunchRepository.getExercise(benchPressId)!!
        assertEquals("User rename must survive re-seeding", "My Bench Press", renamed.name)
        assertTrue("Archived built-in must NOT be un-archived by seeding", renamed.isArchived)
        val reconfigured = nextLaunchRepository.getExercise(squatId)!!
        assertEquals("Edited built-in category must survive re-seeding", ExerciseCategory.CORE, reconfigured.category)
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, reconfigured.loadMode)
        assertEquals(WeightConvention.PER_ITEM, reconfigured.weightConvention)
        assertEquals(5, reconfigured.defaultRepMin)
        assertEquals(12, reconfigured.defaultRepMax)
        assertFalse("An edited built-in must stay built-in", reconfigured.isCustom)
        assertNotNull("Custom exercise must survive re-seeding", nextLaunchRepository.getExercise(custom.exerciseId))
        assertEquals(
            "No duplicate/extra rows",
            SeedExercises.catalog.size + 1,
            nextLaunchRepository.getExercises(includeArchived = true).size,
        )
    }

    @Test
    fun seedingRestoresACatalogRowRemovedOutsideTheApp() = runBlocking {
        repository.ensureCatalogSeeded()
        val squatId = SeedExercises.catalog.first { it.name == "Squat" }.exerciseId

        // The app itself never deletes exercises; simulate external row loss with raw SQL.
        database.openHelper.writableDatabase.execSQL(
            "DELETE FROM exercises WHERE exercise_id = ?",
            arrayOf(squatId),
        )
        assertNull(repository.getExercise(squatId))

        val nextLaunchRepository = RoomExerciseRepository(database.exerciseDao())
        nextLaunchRepository.ensureCatalogSeeded()

        val restored = nextLaunchRepository.getExercise(squatId)
        assertNotNull("A missing built-in is re-inserted by idempotent seeding", restored)
        assertEquals("Squat", restored!!.name)
        assertFalse(restored.isCustom)
    }

    @Test
    fun restoreBuiltInDefaultsResetsEveryEditedFieldAndKeepsArchivedState() = runBlocking {
        repository.ensureCatalogSeeded()
        val benchPressId = SeedExercises.catalog.first { it.name == "Bench Press" }.exerciseId
        val defaults = repository.getBuiltInDefaults(benchPressId)
        assertNotNull("A catalog row has a catalog definition", defaults)

        // Edit every catalog-owned field, AND archive the row (restore must not un-archive).
        repository.saveExercise(
            repository.getExercise(benchPressId)!!.copy(
                name = "Heavy Bench Press",
                category = ExerciseCategory.BACK,
                equipment = "Machine",
                exerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD,
                loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
                weightConvention = WeightConvention.PER_ITEM,
                defaultRepMin = 5,
                defaultRepMax = 12,
                isArchived = true,
            ),
        )
        val edited = repository.getExercise(benchPressId)!!
        assertTrue(
            "The edited row must read as modified",
            edited.differsFromBuiltInCatalog(defaults!!),
        )

        val restored = repository.restoreBuiltInDefaults(benchPressId)

        // Every catalog-owned field is back to the frozen definition …
        assertEquals(defaults.name, restored.name)
        assertEquals(defaults.category, restored.category)
        assertEquals(defaults.equipment, restored.equipment)
        assertEquals(defaults.exerciseType, restored.exerciseType)
        assertEquals(defaults.loadMode, restored.loadMode)
        assertEquals(defaults.measurementMode, restored.measurementMode)
        assertEquals(defaults.weightConvention, restored.weightConvention)
        assertEquals(defaults.defaultRepMin, restored.defaultRepMin)
        assertEquals(defaults.defaultRepMax, restored.defaultRepMax)
        assertFalse(
            "A restored row must read as unmodified",
            restored.differsFromBuiltInCatalog(defaults),
        )
        // … while identity, archived state, and history-facing metadata are untouched.
        assertEquals(benchPressId, restored.exerciseId)
        assertFalse("Restore must not make the exercise custom", restored.isCustom)
        assertTrue("Restore must NOT change the archived state", restored.isArchived)
        assertEquals(edited.createdAt, restored.createdAt)
        // The restored row is what the repository returns, and re-seeding never reverts it.
        assertEquals(restored, repository.getExercise(benchPressId))
        RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded()
        assertEquals(restored, repository.getExercise(benchPressId))
    }

    @Test
    fun restoreBuiltInDefaultsRefusesCustomAndUnknownExercises() = runBlocking {
        repository.ensureCatalogSeeded()
        val custom = repository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "Custom Press",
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
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.restoreBuiltInDefaults(custom.exerciseId) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.restoreBuiltInDefaults("not-a-catalog-id") }
        }
        assertNull(repository.getBuiltInDefaults(custom.exerciseId))
        assertNull(repository.getBuiltInDefaults("not-a-catalog-id"))
    }
}