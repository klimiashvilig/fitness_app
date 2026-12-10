package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}