package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.WorkoutSession
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 3 historical-reference invariants (plan §6.3/§10, ARCHITECTURE.md §5.2): routine
 * edits/deletes/duplicates and exercise archival must never mutate or break completed
 * session data. Sessions here are built from the Task 2 session primitives (the
 * start-from-routine copy workflow itself is Task 4); the provenance columns
 * (`routine_id`, `routine_name_snapshot`) and RESTRICT-protected exercise references are
 * what these tests guard. Isolated encrypted databases only.
 */
@RunWith(AndroidJUnit4::class)
class HistoryPreservationTask3Test {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var sessionRepository: RoomSessionRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("history3")
        database = harness.factory().create()
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun routineRenameNeverTouchesSessionProvenance() = runBlocking {
        val routine = routineRepository.saveRoutine(WorkoutRoutine("", "Push Day", null, 0L, 0L))
        val session = saveCompletedSession(routine.routineId, "Push Day")

        routineRepository.saveRoutine(routine.copy(name = "Push Day v2"))

        val loaded = sessionRepository.getSession(session.sessionId)!!
        assertEquals(routine.routineId, loaded.routineId)
        assertEquals("Frozen snapshot must keep the name at start time", "Push Day", loaded.routineNameSnapshot)
        assertEquals("Morning session", loaded.sessionName)
    }

    @Test
    fun routineDeletionNeverTouchesSessions() = runBlocking {
        val routine = routineRepository.saveRoutine(WorkoutRoutine("", "Tempo", null, 0L, 0L))
        val session = saveCompletedSession(routine.routineId, "Tempo")

        routineRepository.deleteRoutine(routine.routineId)

        val loaded = sessionRepository.getSession(session.sessionId)!!
        assertNotNull("Session must survive routine deletion", loaded)
        assertEquals(routine.routineId, loaded.routineId)
        assertEquals("Tempo", loaded.routineNameSnapshot)
        assertEquals("Morning session", loaded.sessionName)
    }

    @Test
    fun routineSlotEditsNeverMutateSessionExercisesOrSets() = runBlocking {
        val exerciseA = saveExercise("Exercise A")
        val exerciseB = saveExercise("Exercise B")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "R", null, 0L, 0L),
            listOf(RoutineExercise("", "", exerciseA.exerciseId, 1, 3, false, 5, 8, null, null, 90)),
        )
        val session = saveCompletedSession(routine.routineId, "R")
        val sessionExercise = sessionRepository.saveSessionExercise(
            SessionExercise("", session.sessionId, exerciseA.exerciseId, 1, null),
        )
        sessionRepository.saveSet(
            SetEntry(
                setId = "",
                sessionExerciseId = sessionExercise.sessionExerciseId,
                setNumber = 1,
                weightKg = 80.0,
                actualReps = 6,
                targetRepMin = 5,
                targetRepMax = 8,
                isWarmup = false,
                isCompleted = true,
                rir = null,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )

        // Heavy routine edit: swap the exercise, change defaults, add another slot.
        routineRepository.saveRoutineWithExercises(
            routineRepository.getRoutine(routine.routineId)!!.copy(name = "R edited"),
            listOf(
                RoutineExercise("", routine.routineId, exerciseB.exerciseId, 1, 5, false, 3, 5, null, null, 60),
                RoutineExercise("", routine.routineId, exerciseA.exerciseId, 2, 3, false, null, null, null, null, null),
            ),
        )

        // The historical session rows are exactly as they were.
        val sessionExercises = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(1, sessionExercises.size)
        assertEquals(exerciseA.exerciseId, sessionExercises[0].exerciseId)
        val sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(1, sets.size)
        assertEquals(80.0, sets[0].weightKg!!, 0.0)
        assertEquals(6, sets[0].actualReps)
        assertEquals("Copied target range must not be re-derived", 5, sets[0].targetRepMin)
        assertEquals(8, sets[0].targetRepMax)
        assertTrue(sets[0].isCompleted)
    }

    @Test
    fun archivingAnExerciseKeepsHistoricalReferencesValid() = runBlocking {
        val exercise = saveExercise("Legacy Move")
        val session = saveCompletedSession(routineId = null, routineName = null)
        val sessionExercise = sessionRepository.saveSessionExercise(
            SessionExercise("", session.sessionId, exercise.exerciseId, 1, null),
        )
        sessionRepository.saveSet(
            SetEntry(
                setId = "",
                sessionExerciseId = sessionExercise.sessionExerciseId,
                setNumber = 1,
                weightKg = null,
                actualReps = 20,
                targetRepMin = null,
                targetRepMax = null,
                isWarmup = false,
                isCompleted = true,
                rir = null,
                createdAt = 1L,
                updatedAt = 1L,
            ),
        )

        // Archive (the only exercise lifecycle — there is no delete).
        exerciseRepository.saveExercise(
            exerciseRepository.getExercise(exercise.exerciseId)!!.copy(isArchived = true),
        )

        // The archived exercise stays resolvable for historical displays…
        val archived = exerciseRepository.getExercise(exercise.exerciseId)
        assertNotNull(archived)
        assertTrue(archived!!.isArchived)
        // …hidden from default listings but joinable on demand…
        assertTrue(exerciseRepository.getExercises().none { it.exerciseId == exercise.exerciseId })
        assertTrue(
            exerciseRepository.getExercises(includeArchived = true)
                .any { it.exerciseId == exercise.exerciseId },
        )
        // …and the session's references and sets are untouched.
        assertEquals(
            exercise.exerciseId,
            sessionRepository.getSessionExercises(session.sessionId)[0].exerciseId,
        )
        assertEquals(1, sessionRepository.getSets(sessionExercise.sessionExerciseId).size)
    }

    @Test
    fun duplicatingAndDeletingACopyLeavesSessionsUntouched() = runBlocking {
        val exercise = saveExercise("Exercise A")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Orig", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 3, false, null, null, null, null, null)),
        )
        val session = saveCompletedSession(routine.routineId, "Orig")

        val copy = routineRepository.duplicateRoutine(routine.routineId)
        routineRepository.deleteRoutine(copy.routineId)

        val loaded = sessionRepository.getSession(session.sessionId)!!
        assertEquals(routine.routineId, loaded.routineId)
        assertEquals("Orig", loaded.routineNameSnapshot)
        assertEquals(1, routineRepository.getRoutineExercises(routine.routineId).size)
    }

    private suspend fun saveCompletedSession(routineId: String?, routineName: String?): WorkoutSession {
        val startedAt = System.currentTimeMillis() - 3_600_000L
        return sessionRepository.saveSession(
            WorkoutSession(
                sessionId = "",
                routineId = routineId,
                routineNameSnapshot = routineName,
                sessionName = "Morning session",
                startedAt = startedAt,
                completedAt = startedAt + 3_000_000L,
                notes = null,
                createdAt = startedAt,
                updatedAt = startedAt,
            ),
        )
    }

    private suspend fun saveExercise(name: String): Exercise =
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
                defaultRepMin = null,
                defaultRepMax = null,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
}