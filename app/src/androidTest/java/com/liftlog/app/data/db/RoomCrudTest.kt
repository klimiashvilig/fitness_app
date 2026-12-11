package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomBodyweightRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.WorkoutSession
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
 * CRUD coverage for all seven core entities through the repository boundary
 * (Task 2 acceptance criterion "CRUD operations work for all core entities"), plus the
 * canonical-conventions checks (UUID identity, UTC-millisecond timestamps, enum TEXT storage).
 *
 * Exercise "delete" is deliberately absent: exercises are archive-only (plan §10,
 * ARCHITECTURE.md §5.2) — archiving is exercised here instead, and RESTRICT protection of
 * referenced exercises is covered by RoomRelationshipsTest.
 */
@RunWith(AndroidJUnit4::class)
class RoomCrudTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var bodyweightRepository: RoomBodyweightRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("crud")
        database = harness.factory().create()
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
        bodyweightRepository = RoomBodyweightRepository(database.bodyweightDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun exerciseCrudAndArchiveLifecycle() = runBlocking {
        // Create
        val created = exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "Lat Pulldown",
                category = ExerciseCategory.BACK,
                equipment = "Cable",
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.REPS,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = 8,
                defaultRepMax = 12,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
        assertTrue("Repository must assign a UUID identity", created.exerciseId.isNotBlank())
        assertTrue(created.createdAt > 0 && created.updatedAt > 0)

        // Read
        assertEquals(created.exerciseId, exerciseRepository.getExercise(created.exerciseId)?.exerciseId)

        // Update (rename + archive) — created_at must be preserved, updated_at refreshed.
        val originalCreatedAt = created.createdAt
        Thread.sleep(2)
        val updated = exerciseRepository.saveExercise(
            created.copy(name = "Lat Pulldown (wide grip)", isArchived = true),
        )
        assertEquals(originalCreatedAt, updated.createdAt)
        assertTrue(updated.updatedAt >= updated.createdAt)
        assertEquals("Lat Pulldown (wide grip)", exerciseRepository.getExercise(created.exerciseId)?.name)

        // Archived exercises are hidden by default and visible when requested.
        assertEquals(0, exerciseRepository.getExercises(includeArchived = false).size)
        assertEquals(1, exerciseRepository.getExercises(includeArchived = true).size)
    }

    @Test
    fun routineAndRoutineExerciseCrud() = runBlocking {
        val exercise = exerciseRepository.saveExercise(sampleExercise("Incline Bench Press"))

        val routine = routineRepository.saveRoutine(
            WorkoutRoutine("", "Push Day", "Heavy pressing", 0L, 0L),
        )
        assertEquals(1, routineRepository.getRoutines().size)

        routineRepository.replaceRoutineExercises(
            routine.routineId,
            listOf(
                RoutineExercise("", routine.routineId, exercise.exerciseId, 1, 3, false, 6, 8, null, null, 90),
                RoutineExercise("", routine.routineId, exercise.exerciseId, 2, 3, false, 8, 10, null, null, null),
            ),
        )
        var slots = routineRepository.getRoutineExercises(routine.routineId)
        assertEquals(2, slots.size)
        assertEquals(listOf(1, 2), slots.map { it.exerciseOrder })
        assertEquals(6, slots[0].defaultRepMin)

        // Replace keeps the transaction atomic (see RoomRelationshipsTest for rollback).
        routineRepository.replaceRoutineExercises(
            routine.routineId,
            listOf(RoutineExercise("", routine.routineId, exercise.exerciseId, 1, 5, false, null, null, null, null, null)),
        )
        assertEquals(1, routineRepository.getRoutineExercises(routine.routineId).size)

        // Update routine metadata; delete cascades to slots.
        routineRepository.saveRoutine(routine.copy(name = "Push Day v2"))
        assertEquals("Push Day v2", routineRepository.getRoutine(routine.routineId)?.name)
        routineRepository.deleteRoutine(routine.routineId)
        assertNull(routineRepository.getRoutine(routine.routineId))
        assertEquals(0, database.routineDao().countRoutineExercises())
    }

    @Test
    fun sessionExerciseAndSetCrud() = runBlocking {
        val exercise = exerciseRepository.saveExercise(sampleExercise("Romanian Deadlift"))
        val session = sessionRepository.saveSession(
            WorkoutSession(
                sessionId = "",
                routineId = null,
                routineNameSnapshot = null,
                sessionName = "Empty workout",
                startedAt = 1_000L,
                completedAt = null,
                notes = "felt strong",
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )

        // In-progress query finds the session (process-death recovery primitive, §7.2/§7.3).
        assertEquals(session.sessionId, sessionRepository.getInProgressSession()?.sessionId)

        val sessionExercise = sessionRepository.saveSessionExercise(
            SessionExercise("", session.sessionId, exercise.exerciseId, 1, "hamstrings"),
        )
        assertEquals(1, sessionRepository.getSessionExercises(session.sessionId).size)

        // Sets: create three, each independently editable (plan §7.2 — every set is its own record).
        // Set 1 is weight-only: under the derived rule it stays NOT logged, while set 2
        // (weight + reps) is logged — independence of per-set state is visible in the reads.
        val bound1 = sessionRepository.saveSet(
            set(sessionExercise.sessionExerciseId, setNumber = 1, weightKg = 80.0, targetRepMin = 6, targetRepMax = 8),
        )
        val bound2 = sessionRepository.saveSet(
            set(sessionExercise.sessionExerciseId, setNumber = 2, weightKg = 80.0, actualReps = 7, targetRepMin = 6, targetRepMax = 8, isCompleted = true),
        )
        val bound3 = sessionRepository.saveSet(
            set(sessionExercise.sessionExerciseId, setNumber = 3, weightKg = 75.5, actualReps = 6, targetRepMin = null, targetRepMax = null, isCompleted = true),
        )

        val sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(3, sets.size)
        assertEquals(listOf(1, 2, 3), sets.map { it.setNumber })
        assertEquals(80.0, sets[0].weightKg)
        assertEquals(75.5, sets[2].weightKg)
        assertNull(sets[2].targetRepMin) // explicit Unspecified bucket preserved
        assertTrue(sets[0].isCompleted.not() && sets[1].isCompleted)

        // Update a single set without touching the others.
        sessionRepository.saveSet(bound1.copy(weightKg = 82.5, isCompleted = true))
        assertEquals(82.5, sessionRepository.getSet(bound1.setId)?.weightKg)
        assertEquals(80.0, sessionRepository.getSet(bound2.setId)?.weightKg)

        // Delete one set; complete the session; in-progress query no longer matches.
        sessionRepository.deleteSet(bound3.setId)
        assertEquals(2, sessionRepository.getSets(sessionExercise.sessionExerciseId).size)
        sessionRepository.completeSession(session.sessionId, 5_000L)
        assertNull(sessionRepository.getInProgressSession())
        assertEquals(5_000L, sessionRepository.getSession(session.sessionId)?.completedAt)
    }

    @Test
    fun bodyweightCrudAndLatestOrdering() = runBlocking {
        val first = bodyweightRepository.saveMeasurement(
            BodyweightMeasurement("", 1_000L, 82.5, null, "morning", 0L, 0L),
        )
        val second = bodyweightRepository.saveMeasurement(
            BodyweightMeasurement("", 2_000L, 82.1, null, null, 0L, 0L),
        )
        val outOfOrder = bodyweightRepository.saveMeasurement(
            BodyweightMeasurement("", 1_500L, 82.3, null, null, 0L, 0L),
        )

        // Newest measurement time first, regardless of insertion order (plan §8.3).
        val all = bodyweightRepository.getMeasurements()
        assertEquals(listOf(second.measurementId, outOfOrder.measurementId, first.measurementId), all.map { it.measurementId })
        assertEquals(second.measurementId, bodyweightRepository.getLatestMeasurement()?.measurementId)

        // Update preserves measured_at (actual measurement time is never rewritten).
        val updated = bodyweightRepository.saveMeasurement(
            second.copy(weightKg = 81.9, notes = "edited"),
        )
        assertEquals(2_000L, updated.measuredAt)
        assertEquals(81.9, bodyweightRepository.getMeasurement(second.measurementId)?.weightKg)

        // Delete.
        bodyweightRepository.deleteMeasurement(outOfOrder.measurementId)
        assertEquals(2, bodyweightRepository.getMeasurements().size)
        assertNotNull(first.measurementId)
    }

    @Test
    fun enumsRoundTripAsTextNames() = runBlocking {
        val exercise = exerciseRepository.saveExercise(
            sampleExercise("Plank").copy(
                exerciseType = ExerciseType.TIMED,
                loadMode = LoadMode.NO_EXTERNAL_LOAD,
                measurementMode = MeasurementMode.DURATION,
                weightConvention = WeightConvention.NONE,
                category = ExerciseCategory.CORE,
            ),
        )
        val loaded = requireNotNull(exerciseRepository.getExercise(exercise.exerciseId))
        assertEquals(ExerciseType.TIMED, loaded.exerciseType)
        assertEquals(WeightConvention.NONE, loaded.weightConvention)
        assertEquals(ExerciseCategory.CORE, loaded.category)

        // Stored as TEXT names, not ordinals (ARCHITECTURE.md §5.1).
        val row = database.openHelper.writableDatabase
            .query("SELECT exercise_type, weight_convention, category FROM exercises WHERE exercise_id = ?", arrayOf(exercise.exerciseId))
        row.use {
            it.moveToFirst()
            assertEquals("TIMED", it.getString(0))
            assertEquals("NONE", it.getString(1))
            assertEquals("CORE", it.getString(2))
        }
    }

    // ---- helpers ----

    private fun set(
        sessionExerciseId: String,
        setNumber: Int,
        weightKg: Double?,
        actualReps: Int? = null,
        targetRepMin: Int?,
        targetRepMax: Int?,
        isWarmup: Boolean = false,
        isCompleted: Boolean = false,
    ) = SetEntry(
        setId = "",
        sessionExerciseId = sessionExerciseId,
        setNumber = setNumber,
        weightKg = weightKg,
        actualReps = actualReps,
        targetRepMin = targetRepMin,
        targetRepMax = targetRepMax,
        isWarmup = isWarmup,
        isCompleted = isCompleted,
        rir = null,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private fun sampleExercise(name: String) = Exercise(
        exerciseId = "",
        name = name,
        category = ExerciseCategory.LEGS,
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
    )
}