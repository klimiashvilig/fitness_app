package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.POUNDS_PER_KILOGRAM
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.domain.model.tracksWeightConvention
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Repository behavior for the workout-tracking rules: completion DERIVED from the logged
 * channels on every write path, the entered weight unit persisted with each entry, warm-up
 * block insertion and renumbering, routine-slot "No weights" persistence and snapshot at
 * start, repeat-previous carrying the source snapshot and units, and the no-weights switch
 * clearing stored weights. Every assertion reads the database back through the repository.
 */
@RunWith(AndroidJUnit4::class)
class SessionTrackingRulesTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("tracking")
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    // ---- derived completion on every write path ----

    @Test
    fun externalWeightRequiresTheWeightChannelToLog() = runBlocking {
        val session = singleExerciseSession(
            saveExercise("Bench", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS),
        )
        val set = onlySet(session)
        // Weight only → NOT logged (reps missing).
        sessionRepository.saveSet(set.copy(weightKg = 80.0))
        assertFalse(sessionRepository.getSet(set.setId)!!.isCompleted)
        // Weight + reps → logged, with no flag passed by the caller.
        sessionRepository.saveSet(
            sessionRepository.getSet(set.setId)!!.copy(actualReps = 8, isCompleted = false),
        )
        assertTrue("A caller-supplied false must not survive the write boundary",
            sessionRepository.getSet(set.setId)!!.isCompleted)
        // Clearing reps → un-logged again.
        sessionRepository.saveSet(
            sessionRepository.getSet(set.setId)!!.copy(actualReps = null),
        )
        assertFalse(sessionRepository.getSet(set.setId)!!.isCompleted)
    }

    @Test
    fun zeroWeightCountsAsSpecified() = runBlocking {
        val session = singleExerciseSession(
            saveExercise("Bench", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS),
        )
        val set = onlySet(session)
        sessionRepository.saveSet(set.copy(weightKg = 0.0, actualReps = 5))
        assertTrue(sessionRepository.getSet(set.setId)!!.isCompleted)
    }

    @Test
    fun bodyweightPlusLoadLogsWithRepsOnly() = runBlocking {
        val session = singleExerciseSession(
            saveExercise("Pull-up", LoadMode.BODYWEIGHT_PLUS_LOAD, MeasurementMode.REPS),
        )
        val set = onlySet(session)
        sessionRepository.saveSet(set.copy(actualReps = 12))
        assertTrue(sessionRepository.getSet(set.setId)!!.isCompleted)
    }

    @Test
    fun durationModeLogsWithDurationOnly() = runBlocking {
        val session = singleExerciseSession(
            saveExercise("Plank", LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.DURATION),
        )
        val set = onlySet(session)
        sessionRepository.saveSet(set.copy(actualDurationSeconds = 90))
        assertTrue(sessionRepository.getSet(set.setId)!!.isCompleted)
    }

    @Test
    fun repsAndDurationModeAcceptsEitherChannel() = runBlocking {
        val session = singleExerciseSession(
            saveExercise("Complex", LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS_AND_DURATION),
        )
        val set = onlySet(session)
        sessionRepository.saveSet(set.copy(actualDurationSeconds = 60))
        assertTrue(sessionRepository.getSet(set.setId)!!.isCompleted)
        sessionRepository.saveSet(
            sessionRepository.getSet(set.setId)!!.copy(actualDurationSeconds = null, actualReps = 5),
        )
        assertTrue(sessionRepository.getSet(set.setId)!!.isCompleted)
        sessionRepository.saveSet(
            sessionRepository.getSet(set.setId)!!.copy(actualReps = null),
        )
        assertFalse(sessionRepository.getSet(set.setId)!!.isCompleted)
    }

    @Test
    fun noWeightsExerciseLogsWithRepsOnly() = runBlocking {
        // A routine slot marked no-weights starts a workout whose snapshot records no load;
        // reps alone then log the set.
        val exercise = saveExercise("Leg Press", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "No weights day", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 1, defaultRepMin = null, defaultRepMax = null, defaultRestSeconds = null, noWeights = true)),
        )
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        val set = onlySet(session)
        sessionRepository.saveSet(set.copy(actualReps = 15))
        assertTrue(sessionRepository.getSet(set.setId)!!.isCompleted)
        // A weight under the no-load snapshot is still rejected by the validation boundary.
        var rejected = false
        try {
            sessionRepository.saveSet(
                sessionRepository.getSet(set.setId)!!.copy(weightKg = 40.0),
            )
        } catch (expected: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    // ---- entered unit persistence ----

    @Test
    fun enteredUnitRoundTripsWithoutConversion() = runBlocking {
        val session = singleExerciseSession(
            saveExercise("Bench", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS),
        )
        val set = onlySet(session)
        // 110 lb typed: canonical kg is unrounded, the entered unit is stored alongside.
        sessionRepository.saveSet(
            set.copy(
                weightKg = 110.0 / POUNDS_PER_KILOGRAM,
                weightUnit = WeightUnit.LB,
                actualReps = 5,
            ),
        )
        val reloaded = sessionRepository.getSet(set.setId)!!
        assertEquals(WeightUnit.LB, reloaded.weightUnit)
        assertEquals(110.0 / POUNDS_PER_KILOGRAM, reloaded.weightKg!!, 1e-9)

        // appendSet inherits the entered unit of the preceding set.
        val appended = sessionRepository.appendSet(set.sessionExerciseId)
        assertEquals(WeightUnit.LB, appended.weightUnit)
    }

    @Test
    fun noWeightsSwitchClearsStoredWeightsAndUnits() = runBlocking {
        val exercise = saveExercise("Bench", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = singleExerciseSession(exercise)
        val sessionExercise = sessionRepository
            .getSessionExercises(session.sessionId).single()
        val set = onlySet(session)
        sessionRepository.saveSet(
            set.copy(
                weightKg = 100.0,
                weightUnit = WeightUnit.KG,
                actualReps = 5,
            ),
        )

        sessionRepository.setExerciseNoWeights(sessionExercise.sessionExerciseId, true)
        val switched = sessionRepository.getSessionExercises(session.sessionId).single()
        assertEquals(LoadMode.NO_EXTERNAL_LOAD, switched.loadMode)
        assertEquals(WeightConvention.NONE, switched.weightConvention)
        val cleared = sessionRepository.getSet(set.setId)!!
        assertNull(cleared.weightKg)
        assertNull(cleared.weightUnit)
        assertEquals(5, cleared.actualReps)
        assertTrue("Reps alone log the set under the no-load snapshot", cleared.isCompleted)

        // Switching back restores the base load mode; weights stay empty.
        sessionRepository.setExerciseNoWeights(sessionExercise.sessionExerciseId, false)
        val restored = sessionRepository.getSessionExercises(session.sessionId).single()
        assertEquals(LoadMode.EXTERNAL_WEIGHT, restored.loadMode)
        assertEquals(WeightConvention.COMBINED_TOTAL, restored.weightConvention)
        val still = sessionRepository.getSet(set.setId)!!
        assertNull(still.weightKg)
        assertNull(still.weightUnit)
    }

    // ---- warm-up block ----

    @Test
    fun warmUpsInsertAtTheEndOfTheLeadingBlockAndRenumber() = runBlocking {
        val exercise = saveExercise("Bench", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Bench day", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 2, defaultRepMin = null, defaultRepMax = null, defaultRestSeconds = null)),
        )
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()

        sessionRepository.appendWarmUpSet(sessionExercise.sessionExerciseId)
        sessionRepository.appendWarmUpSet(sessionExercise.sessionExerciseId)
        val sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(listOf(1, 2, 3, 4), sets.map { it.setNumber })
        assertEquals(listOf(true, true, false, false), sets.map { it.isWarmup })

        // Removing a warm-up renumbers the rest 1..n; the working order is untouched.
        sessionRepository.removeSet(sessionExercise.sessionExerciseId, sets[0].setId)
        val afterRemoval = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(listOf(1, 2, 3), afterRemoval.map { it.setNumber })
        assertEquals(listOf(true, false, false), afterRemoval.map { it.isWarmup })
    }

    // ---- routine noWeights persistence and start snapshots ----

    @Test
    fun routineNoWeightsPersistsAndSnapshotsAtStart() = runBlocking {
        val press = saveExercise("Shoulder Press", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val pull = saveExercise("Pull-up", LoadMode.BODYWEIGHT_PLUS_LOAD, MeasurementMode.REPS)
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Mixed", null, 0L, 0L),
            listOf(
                RoutineExercise(
                    "", "", press.exerciseId, 1, 1,
                    defaultRepMin = null, defaultRepMax = null, defaultRestSeconds = null,
                    noWeights = true,
                ),
                RoutineExercise(
                    "", "", pull.exerciseId, 2, 1,
                    defaultRepMin = null, defaultRepMax = null, defaultRestSeconds = null,
                ),
            ),
        )
        // The flag survives a repository round trip.
        val slots = routineRepository.getRoutineExercises(routine.routineId)
        assertTrue(slots.first { it.exerciseId == press.exerciseId }.noWeights)
        assertFalse(slots.first { it.exerciseId == pull.exerciseId }.noWeights)

        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        val started = sessionRepository
            .getSessionExercises(session.sessionId).sortedBy { it.exerciseOrder }
        // EXTERNAL_WEIGHT + no-weights → NO_EXTERNAL_LOAD / NONE.
        assertEquals(LoadMode.NO_EXTERNAL_LOAD, started[0].loadMode)
        assertEquals(WeightConvention.NONE, started[0].weightConvention)
        // BODYWEIGHT_PLUS_LOAD without the flag keeps its base configuration.
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, started[1].loadMode)
    }

    @Test
    fun repeatPreviousCarriesTheSourceSnapshotAndUnits() = runBlocking {
        val exercise = saveExercise("Bench", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = singleExerciseSession(exercise)
        val sessionExercise = sessionRepository
            .getSessionExercises(session.sessionId).single()
        val set = onlySet(session)
        sessionRepository.saveSet(
            set.copy(
                weightKg = 110.0 / POUNDS_PER_KILOGRAM,
                weightUnit = WeightUnit.LB,
                actualReps = 8,
            ),
        )
        sessionRepository.completeSession(session.sessionId, 5_000L)

        val repeated = sessionRepository.startWorkoutFromPreviousSession(
            sourceSessionId = session.sessionId,
            startedAt = 10_000L,
        )
        val repeatedExercise = sessionRepository
            .getSessionExercises(repeated.sessionId).single()
        assertEquals(sessionExercise.loadMode, repeatedExercise.loadMode)
        val repeatedSet = onlySet(repeated)
        assertEquals(WeightUnit.LB, repeatedSet.weightUnit)
        assertEquals(110.0 / POUNDS_PER_KILOGRAM, repeatedSet.weightKg!!, 1e-9)
        assertNull("Results are never copied", repeatedSet.actualReps)
        assertFalse(repeatedSet.isCompleted)
    }

    @Test
    fun repeatPreviousKeepsANoWeightsSnapshot() = runBlocking {
        val exercise = saveExercise("Leg Press", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "No weights day", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 1, defaultRepMin = null, defaultRepMax = null, defaultRestSeconds = null, noWeights = true)),
        )
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        val set = onlySet(session)
        sessionRepository.saveSet(set.copy(actualReps = 15))
        sessionRepository.completeSession(session.sessionId, 5_000L)

        val repeated = sessionRepository.startWorkoutFromPreviousSession(
            sourceSessionId = session.sessionId,
            startedAt = 10_000L,
        )
        val repeatedExercise = sessionRepository
            .getSessionExercises(repeated.sessionId).single()
        assertEquals("The no-weights choice persists into the repeated session",
            LoadMode.NO_EXTERNAL_LOAD, repeatedExercise.loadMode)
        val repeatedSet = onlySet(repeated)
        sessionRepository.saveSet(repeatedSet.copy(actualReps = 15))
        assertTrue(sessionRepository.getSet(repeatedSet.setId)!!.isCompleted)
    }

    // ---- helpers ----

    private suspend fun saveExercise(
        name: String,
        loadMode: LoadMode,
        measurementMode: MeasurementMode,
    ): Exercise = exerciseRepository.saveExercise(
        Exercise(
            exerciseId = "",
            name = name,
            category = ExerciseCategory.CHEST,
            equipment = null,
            exerciseType = loadMode.legacyExerciseTypeAlias,
            loadMode = loadMode,
            measurementMode = measurementMode,
            weightConvention = if (loadMode.tracksWeightConvention) {
                WeightConvention.COMBINED_TOTAL
            } else {
                WeightConvention.NONE
            },
            defaultRepMin = null,
            defaultRepMax = null,
            isCustom = true,
            isArchived = false,
            createdAt = 0L,
            updatedAt = 0L,
        ),
    )

    /** Starts an empty workout with one ad-hoc exercise (plus one empty set) and returns the session. */
    private suspend fun singleExerciseSession(
        exercise: Exercise,
    ): com.liftlog.app.domain.model.WorkoutSession {
        val session = sessionRepository.startEmptyWorkout("Test", 1_000L)
        val sessionExercise = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
        sessionRepository.appendSet(sessionExercise.sessionExerciseId)
        return session
    }

    private suspend fun onlySet(session: com.liftlog.app.domain.model.WorkoutSession) =
        sessionRepository.getSets(
            sessionRepository.getSessionExercises(session.sessionId).single().sessionExerciseId,
        ).single()
}