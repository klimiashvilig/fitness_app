package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.allowsExternalWeight
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Frozen-catalog correction tests (the Push-up bodyweight-only fix). Each test starts from an
 * existing-install state — the SHIPPED Push-up row (BODYWEIGHT_PLUS_LOAD + COMBINED_TOTAL) —
 * and checks what [RoomExerciseRepository.ensureCatalogSeeded] does to it: corrects it only
 * while it still holds the shipped values, never touches owner edits, custom exercises, or
 * frozen session snapshots, and is a no-op on re-run.
 */
@RunWith(AndroidJUnit4::class)
class CatalogCorrectionTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var repository: RoomExerciseRepository
    private lateinit var sessions: RoomSessionRepository

    private val pushUpId = "2417a0c4-0157-481b-bbf4-ecb5836a8189"

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("correction")
        database = harness.factory().create()
        repository = RoomExerciseRepository(database.exerciseDao())
        sessions = RoomSessionRepository(database, database.sessionDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    /** Writes the SHIPPED (old) Push-up row directly — an existing install's state. */
    private fun insertShippedPushUpRow() {
        runBlocking {
            database.backupDao().insertExercises(listOf(shippedPushUp()))
        }
    }

    /** The Push-up row exactly as it shipped before the bodyweight-only fix. */
    private fun shippedPushUp() = ExerciseEntity(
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
    )

    @Test
    fun shippedPushUpRowIsCorrectedBySeeding() {
        insertShippedPushUpRow()

        // A fresh repository seeding around the old row (as a later launch would).
        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }

        val pushUp = runBlocking { repository.getExercises().first { it.exerciseId == pushUpId } }
        assertEquals("Push-up", pushUp.name)
        assertEquals(ExerciseType.BODYWEIGHT_ONLY, pushUp.exerciseType)
        assertEquals(LoadMode.BODYWEIGHT_ONLY, pushUp.loadMode)
        assertEquals(WeightConvention.NONE, pushUp.weightConvention)
        assertEquals(MeasurementMode.REPS, pushUp.measurementMode)
        assertFalse(pushUp.isCustom)
        assertFalse(pushUp.isArchived)
        assertNotEquals(
            "The correction must bump updated_at",
            SeedExercises.CATALOG_FROZEN_AT,
            pushUp.updatedAt,
        )
        // The rest of the catalog is seeded around it (56 built-ins, one row per UUID).
        assertEquals(56, runBlocking { repository.getExercises().size })
    }

    @Test
    fun ownerEditedPushUpKeepsTheOwnersValues() {
        insertShippedPushUpRow()
        val shipped = runBlocking { repository.getExercise(pushUpId)!! }
        // The owner reconfigures Push-up BEFORE the correction ever runs — e.g. leans on it
        // with a weighted vest: the exact dimensions the correction targets, now owned.
        runBlocking {
            repository.saveExercise(
                shipped.copy(
                    exerciseType = ExerciseType.WEIGHTED,
                    loadMode = LoadMode.EXTERNAL_WEIGHT,
                    measurementMode = MeasurementMode.REPS,
                    weightConvention = WeightConvention.PER_ITEM,
                ),
            )
        }
        val owned = runBlocking { repository.getExercise(pushUpId)!! }

        // Seeding must NOT rewrite the owner's configuration.
        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }

        val after = runBlocking { repository.getExercise(pushUpId)!! }
        assertEquals(ExerciseType.WEIGHTED, after.exerciseType)
        assertEquals(LoadMode.EXTERNAL_WEIGHT, after.loadMode)
        assertEquals(WeightConvention.PER_ITEM, after.weightConvention)
        assertEquals(owned.updatedAt, after.updatedAt)
    }

    @Test
    fun runningTheCorrectionTwiceIsANoOp() {
        insertShippedPushUpRow()
        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }
        val corrected = runBlocking { repository.getExercise(pushUpId)!! }

        // A second seeding pass (restore, later launch) leaves the row byte-identical.
        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }

        val again = runBlocking { repository.getExercise(pushUpId)!! }
        assertEquals(corrected, again)
    }

    @Test
    fun customExerciseNamedPushUpIsUntouched() {
        runBlocking { repository.ensureCatalogSeeded() }
        // A custom exercise carrying the SAME name and the SAME old shipped values — the
        // correction is keyed on the frozen UUID, never on name or configuration values.
        val custom = runBlocking {
            repository.saveExercise(
                Exercise(
                    exerciseId = "",
                    name = "Push-up",
                    category = ExerciseCategory.CHEST,
                    equipment = "Bodyweight",
                    exerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD,
                    loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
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
        }

        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }

        val after = runBlocking { repository.getExercise(custom.exerciseId)!! }
        assertEquals(custom, after)
        assertEquals(
            "Exactly one built-in Push-up row may exist",
            2,
            runBlocking { repository.getExercises() }.count { it.name == "Push-up" },
        )
    }

    @Test
    fun correctedPushUpDrivesNoWeightFieldInNewSessions() {
        insertShippedPushUpRow()
        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }

        // A workout started AFTER the correction snapshots the corrected configuration:
        // bodyweight-only, so the workout UI offers no weight field for it.
        val session = runBlocking { sessions.startEmptyWorkout("Push-up check", System.currentTimeMillis()) }
        val added = runBlocking {
            sessions.addExerciseWithSets(session.sessionId, pushUpId, ExerciseSetupPlan(3, null, null, null, null))
        }
        assertEquals(LoadMode.BODYWEIGHT_ONLY, added.loadMode)
        assertEquals(WeightConvention.NONE, added.weightConvention)
        assertFalse("Bodyweight-only push-ups must not offer a weight field", added.loadMode.allowsExternalWeight)
    }

    @Test
    fun correctionNeverRewritesSessionSnapshots() {
        insertShippedPushUpRow()
        // A workout in progress with the OLD shipped row keeps its frozen snapshot forever.
        val session = runBlocking { sessions.startEmptyWorkout("Legacy push-up", System.currentTimeMillis()) }
        val added = runBlocking {
            sessions.addExerciseWithSets(session.sessionId, pushUpId, ExerciseSetupPlan(3, null, null, null, null))
        }
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, added.loadMode)

        // The correction runs — the live session's snapshot must NOT change.
        runBlocking { RoomExerciseRepository(database.exerciseDao()).ensureCatalogSeeded() }

        val stillAdded = runBlocking { sessions.getSessionExercises(session.sessionId) }.first()
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, stillAdded.loadMode)
        assertEquals(WeightConvention.COMBINED_TOTAL, stillAdded.weightConvention)
        assertEquals(3, runBlocking { sessions.getSets(stillAdded.sessionExerciseId) }.size)
    }
}