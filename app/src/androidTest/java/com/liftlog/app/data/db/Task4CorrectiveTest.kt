package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.ActiveSessionConflictException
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
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression coverage for the Task 4 corrective review (`LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md`)
 * against isolated encrypted version-1 databases:
 *
 * - **Finding A** — reordering session exercises must not destroy the sets of retained exercises
 *   (the old delete-then-reinsert fired the `set_entries` ON DELETE CASCADE), removal must stay
 *   destructive only for the specifically removed exercise, and foreign/reassigned row ids must
 *   be rejected without changing anything.
 * - **Finding C** — the one-active-workout policy must hold at the repository transaction
 *   boundary: concurrent starts produce exactly one session and a typed conflict for the loser,
 *   a refused start never touches the existing session, and starting works again after finishing.
 *
 * Finding B (finish flushes pending debounced edits) is ViewModel behavior and is covered by
 * `ui/Task4CorrectiveUiTest`.
 */
@RunWith(AndroidJUnit4::class)
class Task4CorrectiveTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("corrective4")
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

    // ---- Finding A: reorder must be lossless ----

    @Test
    fun reorderPreservesRetainedRowsAndEverySetValue() = runBlocking {
        val a = saveExercise("Corrective A")
        val b = saveExercise("Corrective B")
        val session = sessionRepository.startEmptyWorkout("Reorder data", System.currentTimeMillis())
        val exerciseA = sessionRepository.addExercise(session.sessionId, a.exerciseId)
        val exerciseB = sessionRepository.addExercise(session.sessionId, b.exerciseId)
        val setA1 = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        val setA2 = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        val setB1 = sessionRepository.appendSet(exerciseB.sessionExerciseId)
        val setB2 = sessionRepository.appendSet(exerciseB.sessionExerciseId)

        // Every set carries distinct weight / reps / target range / warm-up / completion / RIR so
        // a single field being lost or reset is detectable.
        sessionRepository.saveSet(setA1.copy(weightKg = 100.0, actualReps = 5, targetRepMin = 4, targetRepMax = 6, isWarmup = false, isCompleted = true, rir = 2))
        sessionRepository.saveSet(setA2.copy(weightKg = 60.0, actualReps = 12, targetRepMin = 10, targetRepMax = 12, isWarmup = true, isCompleted = false, rir = null))
        sessionRepository.saveSet(setB1.copy(weightKg = 82.5, actualReps = 8, targetRepMin = null, targetRepMax = null, isWarmup = false, isCompleted = true, rir = 0))
        sessionRepository.saveSet(setB2.copy(weightKg = 40.0, actualReps = 15, targetRepMin = 12, targetRepMax = 15, isWarmup = true, isCompleted = true, rir = 1))
        val setsBefore = setsById(session.sessionId)
        assertEquals(4, setsBefore.size)

        // Reorder B above A through the same repository operation the UI's move action uses,
        // reusing the existing row ids (the reorder path).
        sessionRepository.replaceSessionExercises(
            session.sessionId,
            listOf(
                SessionExercise(exerciseB.sessionExerciseId, session.sessionId, b.exerciseId, 1, null),
                SessionExercise(exerciseA.sessionExerciseId, session.sessionId, a.exerciseId, 2, null),
            ),
        )

        val exercisesAfter = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(b.exerciseId, a.exerciseId), exercisesAfter.map { it.exerciseId })
        assertEquals(listOf(1, 2), exercisesAfter.map { it.exerciseOrder })
        // Row identity is retained — the reorder updated rows in place, never deleted them.
        assertEquals(exerciseB.sessionExerciseId, exercisesAfter[0].sessionExerciseId)
        assertEquals(exerciseA.sessionExerciseId, exercisesAfter[1].sessionExerciseId)
        // Every original set id and every field is unchanged (Finding A: sets survive a reorder).
        assertEquals(setsBefore, setsById(session.sessionId))

        // The same guarantee holds after closing and reopening the encrypted database.
        database.close()
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
        val reopened = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(b.exerciseId, a.exerciseId), reopened.map { it.exerciseId })
        assertEquals(setsBefore, setsById(session.sessionId))
    }

    @Test
    fun removingOneExerciseDestroysOnlyItsOwnSets() = runBlocking {
        val a = saveExercise("Remove A")
        val b = saveExercise("Remove B")
        val session = sessionRepository.startEmptyWorkout("Remove one", System.currentTimeMillis())
        val exerciseA = sessionRepository.addExercise(session.sessionId, a.exerciseId)
        val exerciseB = sessionRepository.addExercise(session.sessionId, b.exerciseId)
        val setA = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        val setB1 = sessionRepository.appendSet(exerciseB.sessionExerciseId)
        val setB2 = sessionRepository.appendSet(exerciseB.sessionExerciseId)
        sessionRepository.saveSet(setA.copy(weightKg = 90.0, actualReps = 3, isCompleted = true))
        sessionRepository.saveSet(setB1.copy(weightKg = 70.0, actualReps = 8, isWarmup = true))
        sessionRepository.saveSet(setB2.copy(weightKg = 72.5, actualReps = 6, rir = 1))
        val bSetsBefore = sessionRepository.getSets(exerciseB.sessionExerciseId)

        // Removal stays destructive — but only for the specifically removed exercise.
        sessionRepository.deleteExercise(exerciseA.sessionExerciseId)

        val exercisesAfter = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(exerciseB.sessionExerciseId), exercisesAfter.map { it.sessionExerciseId })
        assertEquals(0, sessionRepository.getSets(exerciseA.sessionExerciseId).size)
        assertEquals(bSetsBefore, sessionRepository.getSets(exerciseB.sessionExerciseId))
        // The library exercises themselves are untouched.
        assertTrue(exerciseRepository.getExercise(a.exerciseId) != null)
        assertTrue(exerciseRepository.getExercise(b.exerciseId) != null)
    }

    @Test
    fun reorderRejectsRowIdsFromAnotherSessionAndChangesNothing() = runBlocking {
        val a = saveExercise("Foreign A")
        val b = saveExercise("Foreign B")
        // A second *concurrent* session is impossible by policy (Finding C), so session two is
        // created and finished FIRST: completed sessions keep their rows, which yields a row
        // belonging to another session without ever violating the one-active-workout policy.
        // Session one is then started as the only active session.
        val sessionTwo = sessionRepository.startEmptyWorkout("Session two", System.currentTimeMillis() - 3_000L)
        val exerciseTwo = sessionRepository.addExercise(sessionTwo.sessionId, b.exerciseId)
        val setTwo = sessionRepository.appendSet(exerciseTwo.sessionExerciseId)
        sessionRepository.saveSet(setTwo.copy(weightKg = 55.0, actualReps = 9))
        sessionRepository.completeSession(sessionTwo.sessionId, System.currentTimeMillis() - 2_500L)
        val sessionOne = sessionRepository.startEmptyWorkout("Session one", System.currentTimeMillis() - 1_000L)
        val exerciseOne = sessionRepository.addExercise(sessionOne.sessionId, a.exerciseId)
        val twoSetsBefore = sessionRepository.getSets(exerciseTwo.sessionExerciseId)

        // Submitting session two's row to session one is a cross-session reassignment: rejected.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    sessionOne.sessionId,
                    listOf(
                        SessionExercise(exerciseTwo.sessionExerciseId, sessionOne.sessionId, b.exerciseId, 1, null),
                    ),
                )
            }
        }
        // Neither session changed: session one still has its own row, session two is untouched.
        assertEquals(listOf(exerciseOne.sessionExerciseId), sessionRepository.getSessionExercises(sessionOne.sessionId).map { it.sessionExerciseId })
        assertEquals(twoSetsBefore, sessionRepository.getSets(exerciseTwo.sessionExerciseId))
    }

    @Test
    fun reorderRejectsExerciseChangeOnRetainedRowAndChangesNothing() = runBlocking {
        val a = saveExercise("Retain A")
        val b = saveExercise("Retain B")
        val session = sessionRepository.startEmptyWorkout("Retain", System.currentTimeMillis())
        val exerciseA = sessionRepository.addExercise(session.sessionId, a.exerciseId)
        val exerciseB = sessionRepository.addExercise(session.sessionId, b.exerciseId)
        val setA = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        sessionRepository.saveSet(setA.copy(weightKg = 66.0, actualReps = 4))
        val setsBefore = setsById(session.sessionId)

        // A retained row keeps its exercise: swapping it to another exercise is rejected.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    session.sessionId,
                    listOf(
                        SessionExercise(exerciseA.sessionExerciseId, session.sessionId, b.exerciseId, 1, null),
                    ),
                )
            }
        }
        val unchanged = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(2, unchanged.size)
        assertEquals(a.exerciseId, unchanged.first { it.sessionExerciseId == exerciseA.sessionExerciseId }.exerciseId)
        assertEquals(setsBefore, setsById(session.sessionId))
    }

    @Test
    fun reorderRejectsUnknownExerciseAndBadOrderingWithoutWriting() = runBlocking {
        val a = saveExercise("Validate A")
        val session = sessionRepository.startEmptyWorkout("Validate", System.currentTimeMillis())
        val exerciseA = sessionRepository.addExercise(session.sessionId, a.exerciseId)
        val setA = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        sessionRepository.saveSet(setA.copy(weightKg = 77.0, actualReps = 10, isCompleted = true))
        val setsBefore = setsById(session.sessionId)

        // An add (blank id) must reference a known exercise.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    session.sessionId,
                    listOf(
                        SessionExercise(exerciseA.sessionExerciseId, session.sessionId, a.exerciseId, 1, null),
                        SessionExercise("", session.sessionId, "no-such-exercise", 2, null),
                    ),
                )
            }
        }
        // Ordering must be a normalized 1..n permutation.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    session.sessionId,
                    listOf(
                        SessionExercise(exerciseA.sessionExerciseId, session.sessionId, a.exerciseId, 1, null),
                        SessionExercise("", session.sessionId, a.exerciseId, 3, null),
                    ),
                )
            }
        }
        // A repeated row id is rejected as well.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    session.sessionId,
                    listOf(
                        SessionExercise(exerciseA.sessionExerciseId, session.sessionId, a.exerciseId, 1, null),
                        SessionExercise(exerciseA.sessionExerciseId, session.sessionId, a.exerciseId, 2, null),
                    ),
                )
            }
        }
        // Every rejected operation left the session exactly as it was.
        assertEquals(setsBefore, setsById(session.sessionId))
        assertEquals(1, sessionRepository.getSessionExercises(session.sessionId).size)
    }

    // ---- Finding C: the one-active-session policy is atomic ----

    @Test
    fun concurrentStartsCreateExactlyOneSession() = runBlocking {
        val exercise = saveExercise("Race exercise")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 2, min = 5, max = 8)
        val now = System.currentTimeMillis()

        // Two start attempts racing from an initially empty database, through different paths.
        val results = coroutineScope {
            val emptyStart = async { runCatching { sessionRepository.startEmptyWorkout("Racer one", now) } }
            val routineStart = async { runCatching { sessionRepository.startWorkoutFromRoutine(routine.routineId, now) } }
            listOf(emptyStart.await(), routineStart.await())
        }
        val winners = results.mapNotNull { it.getOrNull() }
        val conflicts = results.mapNotNull { it.exceptionOrNull() as? ActiveSessionConflictException }

        // Exactly one start succeeds and exactly one session exists.
        assertEquals(1, winners.size)
        assertEquals(1, conflicts.size)
        assertEquals(1, sessionRepository.getSessions().size)
        val inProgress = sessionRepository.getInProgressSession()
        assertEquals(winners[0].sessionId, inProgress?.sessionId)
        // The loser's typed conflict carries the winning session so the UI can offer resume.
        assertEquals(winners[0].sessionId, conflicts[0].unfinishedSession.sessionId)
        assertEquals(winners[0].sessionName, conflicts[0].unfinishedSession.sessionName)
        // The winning session is fully formed for its own path (the routine has one slot).
        if (winners[0].routineId == routine.routineId) {
            assertEquals(1, sessionRepository.getSessionExercises(winners[0].sessionId).size)
        } else {
            assertTrue(sessionRepository.getSessionExercises(winners[0].sessionId).isEmpty())
        }
        // The source routine was only ever read.
        assertEquals(1, routineRepository.getRoutineExercises(routine.routineId).size)
    }

    @Test
    fun refusedStartLeavesTheExistingSessionUntouched() = runBlocking {
        val exercise = saveExercise("Guarded exercise")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 1, min = null, max = null)
        val existing = sessionRepository.startEmptyWorkout("Existing", System.currentTimeMillis() - 60_000L)
        val existingExercise = sessionRepository.addExercise(existing.sessionId, exercise.exerciseId)
        val existingSet = sessionRepository.appendSet(existingExercise.sessionExerciseId)
        sessionRepository.saveSet(existingSet.copy(weightKg = 88.0, actualReps = 7, isCompleted = true, rir = 1))
        val setsBefore = sessionRepository.getSets(existingExercise.sessionExerciseId)

        // All three start paths refuse while the session is unfinished — typed and actionable.
        val emptyConflict = assertThrows(ActiveSessionConflictException::class.java) {
            runBlocking { sessionRepository.startEmptyWorkout("New empty", System.currentTimeMillis()) }
        }
        val routineConflict = assertThrows(ActiveSessionConflictException::class.java) {
            runBlocking { sessionRepository.startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis()) }
        }
        val previousConflict = assertThrows(ActiveSessionConflictException::class.java) {
            runBlocking { sessionRepository.startWorkoutFromPreviousSession(existing.sessionId, System.currentTimeMillis()) }
        }
        listOf(emptyConflict, routineConflict, previousConflict).forEach { conflict ->
            assertEquals(existing.sessionId, conflict.unfinishedSession.sessionId)
            assertEquals("Existing", conflict.unfinishedSession.sessionName)
        }

        // The pre-existing session was never modified, completed, or deleted.
        val reloaded = sessionRepository.getSession(existing.sessionId)!!
        assertEquals("Existing", reloaded.sessionName)
        assertEquals(existing.startedAt, reloaded.startedAt)
        assertNull(reloaded.completedAt)
        assertEquals(setsBefore, sessionRepository.getSets(existingExercise.sessionExerciseId))
        assertEquals(1, sessionRepository.getSessions().size)
        assertEquals(existing.sessionId, sessionRepository.getInProgressSession()?.sessionId)
        // No session exercises were created by the refused attempts.
        assertEquals(1, sessionRepository.getSessionExercises(existing.sessionId).size)
    }

    @Test
    fun startSucceedsAgainAfterCompletingTheActiveSession() = runBlocking {
        val first = sessionRepository.startEmptyWorkout("First", System.currentTimeMillis() - 120_000L)
        sessionRepository.completeSession(first.sessionId, System.currentTimeMillis() - 60_000L)
        val completedAt = sessionRepository.getSession(first.sessionId)!!.completedAt

        val second = sessionRepository.startEmptyWorkout("Second", System.currentTimeMillis())
        assertNotEquals(first.sessionId, second.sessionId)
        assertEquals(second.sessionId, sessionRepository.getInProgressSession()?.sessionId)
        assertEquals(2, sessionRepository.getSessions().size)
        // The finished session stays finished and untouched.
        val reloaded = sessionRepository.getSession(first.sessionId)!!
        assertEquals(completedAt, reloaded.completedAt)
    }

    // ---- helpers ----

    /** Every set of a session keyed by id, so reorder assertions can compare row-for-row. */
    private suspend fun setsById(sessionId: String): Map<String, SetEntry> =
        sessionRepository.getSessionExercises(sessionId)
            .flatMap { sessionRepository.getSets(it.sessionExerciseId) }
            .associateBy { it.setId }

    private suspend fun saveExercise(name: String): Exercise = exerciseRepository.saveExercise(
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

    private suspend fun createRoutineWith(
        exerciseId: String,
        targetSets: Int,
        min: Int?,
        max: Int?,
    ): WorkoutRoutine = routineRepository.createRoutineWithExercises(
        WorkoutRoutine("", "Corrective routine $exerciseId", null, 0L, 0L),
        listOf(RoutineExercise("", "", exerciseId, 1, targetSets, false, min, max, null, null, null)),
    )
}