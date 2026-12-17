package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.ExerciseAdjustPlan
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The rest-between-sets plan (schema v4) across the start flows: a routine start COPIES the
 * slot's planned rest into the session exercise, a slot without rest plans none, repeat-
 * previous carries the recorded rest of the source session, and an exercise added mid-workout
 * plans none. The Adjust sheet's rest field stores and clears the value through
 * [RoomSessionRepository.applyExerciseAdjustments].
 */
@RunWith(AndroidJUnit4::class)
class SessionRestSecondsTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var sessionRepository: RoomSessionRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("rest_seconds")
        database = harness.factory().create()
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun startingFromARoutineCopiesTheSlotsRestPlan() = runBlocking {
        val exercise = saveExercise("Rest Bench")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine(routineId = "", name = "Rest day", description = null, createdAt = 0L, updatedAt = 0L),
            listOf(slot(exercise.exerciseId, restSeconds = 90)),
        )

        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000_000L)

        assertEquals(90, sessionRepository.getSessionExercises(session.sessionId).single().restSeconds)
    }

    @Test
    fun startingFromARoutineWithoutRestPlansNone() = runBlocking {
        val exercise = saveExercise("Rest NoPlan")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine(routineId = "", name = "No rest", description = null, createdAt = 0L, updatedAt = 0L),
            listOf(slot(exercise.exerciseId, restSeconds = null)),
        )

        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000_000L)

        assertNull(sessionRepository.getSessionExercises(session.sessionId).single().restSeconds)
    }

    @Test
    fun repeatingThePreviousSessionCarriesTheRecordedRest() = runBlocking {
        val exercise = saveExercise("Rest Repeat")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine(routineId = "", name = "Repeat day", description = null, createdAt = 0L, updatedAt = 0L),
            listOf(slot(exercise.exerciseId, restSeconds = 120)),
        )
        val source = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000_000L)
        // Repeat-previous reads the MOST RECENT COMPLETED session; an in-progress one is
        // refused as an active-session conflict.
        sessionRepository.completeSession(source.sessionId, 1_500_000L)

        val repeated = sessionRepository.startWorkoutFromPreviousSession(
            sourceSessionId = source.sessionId,
            startedAt = 2_000_000L,
            sessionName = null,
        )

        assertEquals(120, sessionRepository.getSessionExercises(repeated.sessionId).single().restSeconds)
    }

    @Test
    fun addingAnExerciseMidWorkoutPlansNoRest() = runBlocking {
        val exercise = saveExercise("Rest MidAdd")
        val session = sessionRepository.startEmptyWorkout("Mid add", 1_000_000L)

        sessionRepository.addExercise(session.sessionId, exercise.exerciseId)

        assertNull(sessionRepository.getSessionExercises(session.sessionId).single().restSeconds)
    }

    @Test
    fun adjustSheetStoresAndClearsTheRestSeconds() = runBlocking {
        val exercise = saveExercise("Rest Adjust")
        val session = sessionRepository.startEmptyWorkout("Adjust rest", 1_000_000L)
        val sessionExerciseId = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
            .sessionExerciseId

        sessionRepository.applyExerciseAdjustments(
            sessionExerciseId,
            ExerciseAdjustPlan(restSeconds = 90),
        )
        assertEquals(
            90,
            sessionRepository.getSessionExercises(session.sessionId).single().restSeconds,
        )

        sessionRepository.applyExerciseAdjustments(
            sessionExerciseId,
            ExerciseAdjustPlan(restCleared = true),
        )
        assertNull(sessionRepository.getSessionExercises(session.sessionId).single().restSeconds)
    }

    // ---- helpers ----

    private fun slot(exerciseId: String, restSeconds: Int?) = RoutineExercise(
        routineExerciseId = "",
        routineId = "",
        exerciseId = exerciseId,
        exerciseOrder = 1,
        targetSets = 3,
        defaultRepMin = 5,
        defaultRepMax = 8,
        defaultRestSeconds = restSeconds,
    )

    private fun saveExercise(name: String): Exercise = runBlocking {
        exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.REPS,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = 5,
                defaultRepMax = 8,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }
}
