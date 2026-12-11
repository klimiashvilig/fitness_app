package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomBodyweightRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.CompletedSessionSummary
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 5 history behaviors against isolated encrypted version-1 databases
 * (`LIFTLOG_TASK5_PROMPT.md` §3): the reactive history summary query (completed only,
 * deterministic order, honest counts), the historical-edit invariants (identity, completion
 * timestamps, and routine provenance preserved; unrelated records untouched; transactional
 * validation), and scoped deletion through the established FK/cascade contract.
 *
 * Every assertion reads the database back through the repository — the database is the only
 * source of truth.
 */
@RunWith(AndroidJUnit4::class)
class HistoryTask5Test {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var bodyweightRepository: RoomBodyweightRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("history5")
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
        bodyweightRepository = RoomBodyweightRepository(database.bodyweightDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    // ---- history list ----

    @Test
    fun historyContainsCompletedSessionsOnlyNewestFirst() = runBlocking {
        val exercise = saveExercise("History A")
        val older = startCompleted("Older session", exercise.exerciseId, startedAt = 1_000L, completedAt = 2_000L)
        val newer = startCompleted("Newer session", exercise.exerciseId, startedAt = 3_000L, completedAt = 4_000L)
        // An unfinished session must never appear as completed history (plan §7.2).
        sessionRepository.startEmptyWorkout("Unfinished", System.currentTimeMillis())

        val history = sessionRepository.observeCompletedHistory().first()
        assertEquals(listOf(newer.sessionId, older.sessionId), history.map { it.sessionId })
        assertEquals(4_000L, history[0].completedAt)
        assertEquals(2_000L, history[1].completedAt)
    }

    @Test
    fun equalCompletionTimestampsAreOrderedDeterministically() = runBlocking {
        val exercise = saveExercise("History Tie")
        val first = startCompleted("Tie one", exercise.exerciseId, startedAt = 1_000L, completedAt = 5_000L)
        val second = startCompleted("Tie two", exercise.exerciseId, startedAt = 2_000L, completedAt = 5_000L)
        val third = startCompleted("Tie three", exercise.exerciseId, startedAt = 3_000L, completedAt = 5_000L)

        // Deterministic tie-break: session_id ascending — stable across repeated reads.
        val expected = listOf(first, second, third)
            .sortedBy { it.sessionId }
            .map { it.sessionId }
        repeat(3) {
            assertEquals(expected, sessionRepository.observeCompletedHistory().first().map { it.sessionId })
        }
    }

    @Test
    fun summaryCountsSeparateCompletedFromIncompleteSets() = runBlocking {
        val a = saveExercise("Count A")
        val b = saveExercise("Count B")
        val session = sessionRepository.startEmptyWorkout("Counts", 1_000L)
        val exerciseA = sessionRepository.addExercise(session.sessionId, a.exerciseId)
        val exerciseB = sessionRepository.addExercise(session.sessionId, b.exerciseId)
        val a1 = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        val a2 = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        sessionRepository.appendSet(exerciseA.sessionExerciseId) // stays incomplete
        sessionRepository.appendSet(exerciseB.sessionExerciseId) // stays incomplete
        sessionRepository.saveSet(a1.copy(isCompleted = true, weightKg = 80.0, actualReps = 5))
        sessionRepository.saveSet(a2.copy(isCompleted = true, weightKg = 82.5, actualReps = 5))
        sessionRepository.completeSession(session.sessionId, 2_000L)

        val row = sessionRepository.observeCompletedHistory().first().single()
        assertEquals(2, row.exerciseCount)
        assertEquals(4, row.totalSetCount)
        // Incomplete sets never count as completed work (Task 5 §3.1).
        assertEquals(2, row.completedSetCount)
        assertEquals(1_000L, row.durationMillis ?: error("valid timestamps must yield a duration"))
        // Provenance stays null for a non-routine session.
        assertNull(row.routineNameSnapshot)
    }

    @Test
    fun durationIsNeverNegativeEvenForOddLegacyTimestamps() {
        // The domain guard (Task 4 sessionDurationMillis) applies to history rows too:
        // a stored completed_at earlier than started_at renders as null, never negative.
        val odd = CompletedSessionSummary(
            sessionId = "s",
            sessionName = "Odd",
            startedAt = 5_000L,
            completedAt = 4_000L,
            routineNameSnapshot = null,
            exerciseCount = 0,
            totalSetCount = 0,
            completedSetCount = 0,
        )
        assertNull(odd.durationMillis)
        val normal = odd.copy(startedAt = 1_000L, completedAt = 4_000L)
        assertEquals(3_000L, normal.durationMillis)
    }

    // ---- historical editing ----

    @Test
    fun editingPreservesIdentityTimestampsAndRoutineProvenance() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Push Day", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 2, false, 6, 8, null, null, null)),
        )
        val routineSlotsBefore = routineRepository.getRoutineExercises(routine.routineId)
        val session = startCompletedFromRoutine(routine.routineId, startedAt = 10_000L, completedAt = 16_000L)
        // A second session from the same routine must stay untouched by edits to the first.
        val sibling = startCompletedFromRoutine(routine.routineId, startedAt = 20_000L, completedAt = 26_000L)
        val siblingSetsBefore = setsById(sibling.sessionId)

        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        val set = sessionRepository.getSets(sessionExercise.sessionExerciseId).first()
        // Edit through the same primitives the History editor uses.
        sessionRepository.saveSet(set.copy(actualReps = 9, weightKg = 85.0))
        val renamed = sessionRepository.saveCompletedSession(
            sessionRepository.getSession(session.sessionId)!!.copy(
                sessionName = "Push Day (corrected)",
                notes = "edited from history",
            ),
        )

        // Identity, lifecycle timestamps, and provenance are frozen (Task 5 §3.3).
        assertEquals(session.sessionId, renamed.sessionId)
        assertEquals(10_000L, renamed.startedAt)
        assertEquals(16_000L, renamed.completedAt)
        assertEquals(routine.routineId, renamed.routineId)
        assertEquals("Push Day", renamed.routineNameSnapshot)
        assertEquals("Push Day (corrected)", renamed.sessionName)
        assertEquals("edited from history", renamed.notes)
        // The session stays completed and never becomes the active workout.
        assertNull(sessionRepository.getInProgressSession())
        assertEquals(9, sessionRepository.getSets(sessionExercise.sessionExerciseId).first().actualReps)
        assertEquals(85.0, sessionRepository.getSets(sessionExercise.sessionExerciseId).first().weightKg!!, 0.0)

        // The source routine and the sibling session are untouched.
        assertEquals(routineSlotsBefore, routineRepository.getRoutineExercises(routine.routineId))
        assertEquals(siblingSetsBefore, setsById(sibling.sessionId))
        val siblingAfter = sessionRepository.getSession(sibling.sessionId)!!
        assertEquals(26_000L, siblingAfter.completedAt)
        assertEquals("Push Day", siblingAfter.sessionName)
    }

    @Test
    fun saveCompletedSessionRejectsUnfinishedAndMissingSessions() = runBlocking {
        val unfinished = sessionRepository.startEmptyWorkout("Not finished", 1_000L)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.saveCompletedSession(
                    sessionRepository.getSession(unfinished.sessionId)!!.copy(sessionName = "Nope"),
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.saveCompletedSession(
                    unfinished.copy(sessionId = "missing-id", sessionName = "Nope"),
                )
            }
        }
        // The rejected writes changed nothing.
        assertEquals("Not finished", sessionRepository.getSession(unfinished.sessionId)!!.sessionName)
    }

    @Test
    fun reorderAndRemovalDuringEditingStayScopedAndValidated() = runBlocking {
        val a = saveExercise("Edit A")
        val b = saveExercise("Edit B")
        val other = sessionRepository.startEmptyWorkout("Unrelated", 1_000L)
        val otherExercise = sessionRepository.addExercise(other.sessionId, a.exerciseId)
        sessionRepository.completeSession(other.sessionId, 2_000L)
        val otherSetsBefore = setsById(other.sessionId)

        val session = sessionRepository.startEmptyWorkout("Editing", 3_000L)
        val exerciseA = sessionRepository.addExercise(session.sessionId, a.exerciseId)
        val exerciseB = sessionRepository.addExercise(session.sessionId, b.exerciseId)
        val setA = sessionRepository.appendSet(exerciseA.sessionExerciseId)
        val setB1 = sessionRepository.appendSet(exerciseB.sessionExerciseId)
        val setB2 = sessionRepository.appendSet(exerciseB.sessionExerciseId)
        sessionRepository.saveSet(setA.copy(weightKg = 100.0, actualReps = 5, isCompleted = true))
        sessionRepository.completeSession(session.sessionId, 4_000L)

        // Reorder B above A through the historical editor's path: retained rows keep their
        // ids and their sets survive (Task 4 Finding A guarantee, re-verified in edit context).
        sessionRepository.replaceSessionExercises(
            session.sessionId,
            listOf(
                SessionExercise(exerciseB.sessionExerciseId, session.sessionId, b.exerciseId, 1, null),
                SessionExercise(exerciseA.sessionExerciseId, session.sessionId, a.exerciseId, 2, null),
            ),
        )
        val reordered = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(b.exerciseId, a.exerciseId), reordered.map { it.exerciseId })
        assertEquals(listOf(exerciseB.sessionExerciseId, exerciseA.sessionExerciseId), reordered.map { it.sessionExerciseId })
        assertEquals(
            listOf(setA.setId, setB1.setId, setB2.setId).toSet(),
            setsById(session.sessionId).values.map { it.setId }.toSet(),
        )

        // An invalid multi-row edit (a row id belonging to ANOTHER session) is rejected
        // atomically — nothing changes.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    session.sessionId,
                    listOf(
                        SessionExercise(otherExercise.sessionExerciseId, session.sessionId, a.exerciseId, 1, null),
                    ),
                )
            }
        }
        assertEquals(
            listOf(b.exerciseId, a.exerciseId),
            sessionRepository.getSessionExercises(session.sessionId).map { it.exerciseId },
        )

        // Removing one exercise removes only its owned sets; the unrelated session, the
        // library exercises, and the completion state are untouched.
        sessionRepository.deleteExercise(exerciseA.sessionExerciseId)
        val remaining = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(b.exerciseId), remaining.map { it.exerciseId })
        assertEquals(2, sessionRepository.getSets(exerciseB.sessionExerciseId).size)
        assertEquals(0, sessionRepository.getSets(exerciseA.sessionExerciseId).size)
        assertNotNullExercise(a.exerciseId)
        assertNotNullExercise(b.exerciseId)
        assertEquals(otherSetsBefore, setsById(other.sessionId))
        assertEquals(4_000L, sessionRepository.getSession(session.sessionId)!!.completedAt)
        // Editing history never creates or conflicts with an active workout.
        assertNull(sessionRepository.getInProgressSession())
    }

    @Test
    fun historicalEditsSurviveEncryptedCloseAndReopen() = runBlocking {
        val exercise = saveExercise("Reopen Edit")
        val session = startCompleted("Reopen", exercise.exerciseId, startedAt = 1_000L, completedAt = 2_000L)
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        sessionRepository.saveSet(
            sessionRepository.getSets(sessionExercise.sessionExerciseId).first()
                .copy(weightKg = 90.0, actualReps = 3, isCompleted = true, rir = 1),
        )
        sessionRepository.saveCompletedSession(
            sessionRepository.getSession(session.sessionId)!!.copy(notes = "post-reopen check"),
        )

        database.close()
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())

        val reloaded = sessionRepository.getSession(session.sessionId)!!
        assertEquals(session.sessionId, reloaded.sessionId)
        assertEquals(1_000L, reloaded.startedAt)
        assertEquals(2_000L, reloaded.completedAt)
        assertEquals("post-reopen check", reloaded.notes)
        val set = sessionRepository.getSets(sessionExercise.sessionExerciseId).single()
        assertEquals(90.0, set.weightKg!!, 0.0)
        assertEquals(3, set.actualReps)
        assertTrue(set.isCompleted)
        assertEquals(1, set.rir)
    }

    // ---- deletion ----

    @Test
    fun deletionRemovesOnlyTheSelectedSessionAndItsDescendants() = runBlocking {
        val exercise = saveExercise("Delete Scope")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Shared Routine", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 1, false, null, null, null, null, null)),
        )
        val routineSlotsBefore = routineRepository.getRoutineExercises(routine.routineId)
        val doomed = startCompletedFromRoutine(routine.routineId, startedAt = 1_000L, completedAt = 2_000L)
        val keeper = startCompletedFromRoutine(routine.routineId, startedAt = 3_000L, completedAt = 4_000L)
        val keeperSetsBefore = setsById(keeper.sessionId)
        val measurement = bodyweightRepository.saveMeasurement(
            BodyweightMeasurement("", 5_000L, 80.0, null, null, 0L, 0L),
        )

        sessionRepository.deleteSession(doomed.sessionId)

        // The doomed session and its owned descendants are gone…
        assertNull(sessionRepository.getSession(doomed.sessionId))
        assertTrue(sessionRepository.getSessionExercises(doomed.sessionId).isEmpty())
        assertEquals(0, sessionRepository.getSetsForSession(doomed.sessionId).size)
        // …while the keeper session, its sets, the routine, the library exercise, and the
        // bodyweight record are all untouched.
        assertNotNullSession(keeper.sessionId)
        assertEquals(keeperSetsBefore, setsById(keeper.sessionId))
        assertEquals(routineSlotsBefore, routineRepository.getRoutineExercises(routine.routineId))
        assertNotNullExercise(exercise.exerciseId)
        assertEquals(80.0, bodyweightRepository.getMeasurement(measurement.measurementId)!!.weightKg, 0.0)
        // The history list drops exactly the deleted row.
        val history = sessionRepository.observeCompletedHistory().first()
        assertEquals(listOf(keeper.sessionId), history.map { it.sessionId })
    }

    @Test
    fun deletingAMissingSessionIsSafe() = runBlocking {
        // Already-missing session: no throw, no side effects (Task 5 §3.4).
        sessionRepository.deleteSession("does-not-exist")
        assertEquals(0, sessionRepository.observeCompletedHistory().first().size)
    }

    // ---- helpers ----

    private fun setsById(sessionId: String): Map<String, SetEntry> = runBlocking {
        sessionRepository.getSessionExercises(sessionId)
            .flatMap { sessionRepository.getSets(it.sessionExerciseId) }
            .associateBy { it.setId }
    }

    private fun startCompleted(
        name: String,
        exerciseId: String,
        startedAt: Long,
        completedAt: Long,
    ) = runBlocking {
        val session = sessionRepository.startEmptyWorkout(name, startedAt)
        sessionRepository.addExercise(session.sessionId, exerciseId)
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        // addExercise creates no sets — sets are appended explicitly (Task 4 contract).
        val set = sessionRepository.appendSet(sessionExercise.sessionExerciseId)
        sessionRepository.saveSet(set.copy(weightKg = 70.0, actualReps = 8, isCompleted = true))
        sessionRepository.completeSession(session.sessionId, completedAt)
        sessionRepository.getSession(session.sessionId)!!
    }

    private fun startCompletedFromRoutine(
        routineId: String,
        startedAt: Long,
        completedAt: Long,
    ) = runBlocking {
        val session = sessionRepository.startWorkoutFromRoutine(routineId, startedAt)
        sessionRepository.completeSession(session.sessionId, completedAt)
        sessionRepository.getSession(session.sessionId)!!
    }

    private suspend fun assertNotNullExercise(exerciseId: String) {
        assertTrue("library exercise must survive", exerciseRepository.getExercise(exerciseId) != null)
    }

    private suspend fun assertNotNullSession(sessionId: String) {
        assertTrue("unrelated session must survive", sessionRepository.getSession(sessionId) != null)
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