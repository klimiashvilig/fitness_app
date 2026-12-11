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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 4 workout-execution behaviors against isolated encrypted version-1 databases
 * (plan §7, ARCHITECTURE.md §7): the three start flows, in-session exercise/set management,
 * per-set independence, the previous-performance history rule, opt-in prefill, finishing,
 * post-completion editing, routine-independence, and transactional rollback.
 *
 * Every assertion reads the database back through the repository — the database is the only
 * source of truth, which is what makes process-death recovery possible (§7.3).
 */
@RunWith(AndroidJUnit4::class)
class WorkoutTask4Test {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("workout4")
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

    @Test
    fun startFromRoutineCopiesProvenanceOrderSetCountAndTargets() = runBlocking {
        val bench = saveExercise("Bench Press", defaultMin = null, defaultMax = null)
        val squat = saveExercise("Squat", defaultMin = 5, defaultMax = 7)
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Push Day", null, 0L, 0L),
            listOf(
                RoutineExercise("", "", bench.exerciseId, 1, 3, false, 6, 8, null, null, 90),
                RoutineExercise("", "", squat.exerciseId, 2, 2, false, null, null, null, null, null),
            ),
        )
        val routineSlotsBefore = routineRepository.getRoutineExercises(routine.routineId)

        val startedAt = System.currentTimeMillis()
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, startedAt)

        // Provenance + name snapshot use the approved architecture (no FK, frozen name).
        assertEquals(routine.routineId, session.routineId)
        assertEquals("Push Day", session.routineNameSnapshot)
        assertEquals("Push Day", session.sessionName)
        assertNull(session.completedAt)
        assertEquals(startedAt, session.startedAt)
        assertNotEquals(session.sessionId, routine.routineId)

        val exercises = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(bench.exerciseId, squat.exerciseId), exercises.map { it.exerciseId })
        assertEquals(listOf(1, 2), exercises.map { it.exerciseOrder })
        assertTrue(exercises.all { it.sessionExerciseId.isNotBlank() })

        val benchSets = sessionRepository.getSets(exercises[0].sessionExerciseId)
        val squatSets = sessionRepository.getSets(exercises[1].sessionExerciseId)
        assertEquals(3, benchSets.size)
        assertEquals(2, squatSets.size)
        assertEquals(listOf(1, 2, 3), benchSets.map { it.setNumber })
        // The routine's target range is copied into every set; the exercise default fills the gap.
        assertTrue(benchSets.all { it.targetRepMin == 6 && it.targetRepMax == 8 })
        assertTrue(squatSets.all { it.targetRepMin == 5 && it.targetRepMax == 7 })
        // Initial sets are incomplete, non-warm-up, and carry no invented weight/reps/RIR.
        assertTrue(benchSets.all { !it.isCompleted && !it.isWarmup })
        assertTrue(benchSets.all { it.weightKg == null && it.actualReps == null && it.rir == null })
        // Fresh identities everywhere.
        val allIds = (benchSets + squatSets).map { it.setId }
        assertEquals(allIds.size, allIds.toSet().size)

        // The source routine is only read: slots, order, and defaults are untouched.
        assertEquals(routineSlotsBefore, routineRepository.getRoutineExercises(routine.routineId))
    }

    @Test
    fun emptyWorkoutStartsEmptyAndAcceptsAddedExercisesAndSets() = runBlocking {
        val session = sessionRepository.startEmptyWorkout("Empty workout", System.currentTimeMillis())
        assertTrue(sessionRepository.getSessionExercises(session.sessionId).isEmpty())
        assertNotNull(sessionRepository.getInProgressSession())

        val exercise = saveExercise("Leg Press")
        val added = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
        assertEquals(1, sessionRepository.getSessionExercises(session.sessionId).size)
        assertEquals(exercise.exerciseId, added.exerciseId)

        val first = sessionRepository.appendSet(added.sessionExerciseId)
        val second = sessionRepository.appendSet(added.sessionExerciseId)
        assertEquals(1, first.setNumber)
        assertEquals(2, second.setNumber)
        assertFalse(second.isCompleted)
        // Removing the exercise removes its sets by cascade but keeps the library exercise.
        sessionRepository.deleteExercise(added.sessionExerciseId)
        assertTrue(sessionRepository.getSessionExercises(session.sessionId).isEmpty())
        assertEquals(0, sessionRepository.getSetsForSession(session.sessionId).size)
        assertNotNull(exerciseRepository.getExercise(exercise.exerciseId))
    }

    @Test
    fun startFromPreviousSessionCopiesStructureNotResults() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val source = sessionRepository.startWorkoutFromRoutine(
            createRoutineWith(exercise.exerciseId, targetSets = 2, min = 6, max = 8).routineId,
            System.currentTimeMillis() - 7_200_000L,
        )
        val sourceExercise = sessionRepository.getSessionExercises(source.sessionId).single()
        val sourceSets = sessionRepository.getSets(sourceExercise.sessionExerciseId)
        // Log the source session: distinct weights, one warm-up, one completed set.
        sessionRepository.saveSet(sourceSets[0].copy(weightKg = 60.0, actualReps = 8, isWarmup = true))
        sessionRepository.saveSet(sourceSets[1].copy(weightKg = 80.0, actualReps = 6, isCompleted = true))
        sessionRepository.completeSession(source.sessionId, System.currentTimeMillis() - 6_000_000L)

        val sourceSetsBefore = sessionRepository.getSets(sourceExercise.sessionExerciseId)
        val copy = sessionRepository.startWorkoutFromPreviousSession(source.sessionId, System.currentTimeMillis())

        // Independent identities, no routine provenance (a previous session is not a routine).
        assertNotEquals(source.sessionId, copy.sessionId)
        assertNull(copy.routineId)
        assertNull(copy.routineNameSnapshot)
        assertNull(copy.completedAt)

        val copiedExercise = sessionRepository.getSessionExercises(copy.sessionId).single()
        assertNotEquals(sourceExercise.sessionExerciseId, copiedExercise.sessionExerciseId)
        val copiedSets = sessionRepository.getSets(copiedExercise.sessionExerciseId)
        assertEquals(sourceSets.map { it.setNumber }, copiedSets.map { it.setNumber })
        // Load and plan carry over as editable suggestions…
        assertEquals(60.0, copiedSets[0].weightKg!!, 0.0)
        assertEquals(80.0, copiedSets[1].weightKg!!, 0.0)
        assertTrue(copiedSets.all { it.targetRepMin == 6 && it.targetRepMax == 8 })
        assertTrue(copiedSets[0].isWarmup) // structure
        // …but results never do: no reps, no RIR, nothing completed.
        assertTrue(copiedSets.all { it.actualReps == null && it.rir == null && !it.isCompleted })
        // Fresh row identities: the copy never shares a set row with the source.
        assertEquals(
            emptySet<String>(),
            sourceSets.map { it.setId }.toSet().intersect(copiedSets.map { it.setId }.toSet()),
        )
        assertEquals(sourceSets.map { it.setId }, sourceSetsBefore.map { it.setId })

        // The source session is unchanged, including its completion timestamp.
        val reloadedSource = sessionRepository.getSession(source.sessionId)!!
        assertNotNull(reloadedSource.completedAt)
        val reloadedSourceSets = sessionRepository.getSets(sourceExercise.sessionExerciseId)
        assertEquals(60.0, reloadedSourceSets[0].weightKg!!, 0.0)
        assertTrue(reloadedSourceSets[1].isCompleted)
        assertEquals(8, reloadedSourceSets[0].actualReps)
    }

    @Test
    fun unfinishedSessionIsResumableAndNeverReplacedSilently() = runBlocking {
        val first = sessionRepository.startEmptyWorkout("First", System.currentTimeMillis())
        val exercise = saveExercise("Squat")
        sessionRepository.addExercise(first.sessionId, exercise.exerciseId)

        // Resume = re-read the same row; nothing is created or discarded.
        val inProgress = sessionRepository.getInProgressSession()
        assertEquals(first.sessionId, inProgress?.sessionId)
        val again = sessionRepository.getInProgressSession()
        assertEquals(first.sessionId, again?.sessionId)
        assertEquals(1, sessionRepository.getSessions().size)

        // Finishing it clears the in-progress slot so a new workout can start.
        sessionRepository.completeSession(first.sessionId, System.currentTimeMillis())
        assertNull(sessionRepository.getInProgressSession())
        val next = sessionRepository.startEmptyWorkout("Second", System.currentTimeMillis())
        assertNotEquals(first.sessionId, next.sessionId)
        assertEquals(2, sessionRepository.getSessions().size)
    }

    @Test
    fun exerciseAndSetReorderSurviveCloseAndReopen() = runBlocking {
        val a = saveExercise("A exercise")
        val b = saveExercise("B exercise")
        val session = sessionRepository.startEmptyWorkout("Reorder", System.currentTimeMillis())
        sessionRepository.addExercise(session.sessionId, a.exerciseId)
        sessionRepository.addExercise(session.sessionId, b.exerciseId)

        val exercises = sessionRepository.getSessionExercises(session.sessionId)
        // Reorder B above A, keeping the existing session-exercise rows (sets survive).
        sessionRepository.replaceSessionExercises(
            session.sessionId,
            listOf(
                SessionExercise(exercises[1].sessionExerciseId, session.sessionId, b.exerciseId, 1, null),
                SessionExercise(exercises[0].sessionExerciseId, session.sessionId, a.exerciseId, 2, null),
            ),
        )
        val target = sessionRepository.getSessionExercises(session.sessionId).last()
        sessionRepository.appendSet(target.sessionExerciseId)
        sessionRepository.appendSet(target.sessionExerciseId)
        val sets = sessionRepository.getSets(target.sessionExerciseId)
        // Move set 2 above set 1 and persist through the transactional replacement.
        sessionRepository.replaceSets(
            target.sessionExerciseId,
            listOf(sets[1].copy(setNumber = 1), sets[0].copy(setNumber = 2)),
        )

        database.close()
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())

        val reloaded = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(b.exerciseId, a.exerciseId), reloaded.map { it.exerciseId })
        assertEquals(listOf(1, 2), reloaded.map { it.exerciseOrder })
        assertEquals(listOf(1, 2), sessionRepository.getSets(reloaded.last().sessionExerciseId).map { it.setNumber })
    }

    @Test
    fun perSetValuesAreIndependentAndSurviveReopen() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val session = sessionRepository.startEmptyWorkout("Independent", System.currentTimeMillis())
        val sessionExercise = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
        val first = sessionRepository.appendSet(sessionExercise.sessionExerciseId)
        val second = sessionRepository.appendSet(sessionExercise.sessionExerciseId)

        sessionRepository.saveSet(
            first.copy(
                weightKg = 100.0,
                actualReps = 5,
                targetRepMin = 4,
                targetRepMax = 6,
                isWarmup = false,
                isCompleted = true,
                rir = 2,
            ),
        )
        sessionRepository.saveSet(
            second.copy(
                weightKg = 60.0,
                actualReps = 12,
                targetRepMin = 10,
                targetRepMax = 12,
                isWarmup = true,
                isCompleted = false,
                rir = null,
            ),
        )
        sessionRepository.saveSessionExercise(
            sessionRepository.getSessionExercises(session.sessionId).single().copy(notes = "felt strong"),
        )
        sessionRepository.saveSession(sessionRepository.getSession(session.sessionId)!!.copy(notes = "session note"))

        database.close()
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())

        val sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(100.0, sets[0].weightKg!!, 0.0)
        assertEquals(5, sets[0].actualReps)
        assertEquals(4, sets[0].targetRepMin)
        assertEquals(6, sets[0].targetRepMax)
        assertTrue(sets[0].isCompleted)
        assertEquals(2, sets[0].rir)
        assertEquals(60.0, sets[1].weightKg!!, 0.0)
        assertEquals(12, sets[1].actualReps)
        assertEquals(10, sets[1].targetRepMin)
        assertEquals(12, sets[1].targetRepMax)
        assertTrue(sets[1].isWarmup)
        // Completion is derived per set: weight + reps log the set even as a warm-up, and
        // set 2's logged state is independent of set 1's.
        assertTrue(sets[1].isCompleted)
        assertNull(sets[1].rir)
        assertEquals("felt strong", sessionRepository.getSessionExercises(session.sessionId).single().notes)
        assertEquals("session note", sessionRepository.getSession(session.sessionId)!!.notes)
    }

    @Test
    fun enteringValuesDerivesCompletionPerSetAndClearingUnLogsIt() = runBlocking {
        val exercise = saveExercise("Squat")
        val session = sessionRepository.startEmptyWorkout("Completion", System.currentTimeMillis())
        val sessionExercise = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
        val first = sessionRepository.appendSet(sessionExercise.sessionExerciseId)
        val second = sessionRepository.appendSet(sessionExercise.sessionExerciseId)

        // Weight + reps log the set immediately — no manual completion control exists.
        sessionRepository.saveSet(first.copy(weightKg = 120.0, actualReps = 5))
        assertTrue(sessionRepository.getSet(first.setId)!!.isCompleted)

        // The other set is untouched: still not logged.
        assertFalse(sessionRepository.getSet(second.setId)!!.isCompleted)

        // Clearing a required channel un-logs the set.
        sessionRepository.saveSet(
            sessionRepository.getSet(first.setId)!!.copy(actualReps = null),
        )
        assertFalse(sessionRepository.getSet(first.setId)!!.isCompleted)

        // A caller-supplied completion flag is overwritten at the write boundary: weight only
        // is not logged, whatever the flag says.
        sessionRepository.saveSet(
            sessionRepository.getSet(first.setId)!!.copy(isCompleted = true),
        )
        assertFalse(sessionRepository.getSet(first.setId)!!.isCompleted)

        // Removing a set renumbers the rest 1..n.
        sessionRepository.removeSet(sessionExercise.sessionExerciseId, second.setId)
        val remaining = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(1, remaining.size)
        assertEquals(1, remaining[0].setNumber)
    }

    @Test
    fun previousPerformanceUsesTheNewestCompletedSessionOnly() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 1, min = 6, max = 8)

        val older = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        logCompletedSet(older, weightKg = 70.0, reps = 6, completedAt = 2_000L)
        val newer = sessionRepository.startWorkoutFromRoutine(routine.routineId, 3_000L)
        logCompletedSet(newer, weightKg = 90.0, reps = 8, completedAt = 4_000L)
        // A newer, unfinished session must never count as previous performance.
        val active = sessionRepository.startWorkoutFromRoutine(routine.routineId, 5_000L)
        logCompletedSet(active, weightKg = 999.0, reps = 99, completedAt = null)

        val fromActive = sessionRepository.getPreviousPerformance(exercise.exerciseId, active.sessionId)
        assertNotNull(fromActive)
        assertEquals(newer.sessionId, fromActive!!.sessionId)
        assertEquals(90.0, fromActive.sets.single().weightKg!!, 0.0)
        assertEquals(8, fromActive.sets.single().actualReps)

        // Excluding the newest completed session falls back to the older one.
        val excludingNewest = sessionRepository.getPreviousPerformance(exercise.exerciseId, newer.sessionId)
        assertEquals(older.sessionId, excludingNewest!!.sessionId)
        assertEquals(70.0, excludingNewest.sets.single().weightKg!!, 0.0)

        // An exercise with no completed history has no previous performance.
        val other = saveExercise("Leg Press")
        assertNull(sessionRepository.getPreviousPerformance(other.exerciseId, active.sessionId))
    }

    @Test
    fun prefillIsOptInFillsOnlyBlanksAndNeverCopiesCompletion() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 1, min = 6, max = 8)
        val previous = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        logCompletedSet(previous, weightKg = 80.0, reps = 8, completedAt = 2_000L)

        val current = sessionRepository.startWorkoutFromRoutine(routine.routineId, 3_000L)
        val currentExercise = sessionRepository.getSessionExercises(current.sessionId).single()
        val first = sessionRepository.getSets(currentExercise.sessionExerciseId).single()
        // The user already entered a weight on set 1 — prefill must not overwrite it.
        sessionRepository.saveSet(first.copy(weightKg = 40.0))

        val history = sessionRepository.getPreviousPerformance(exercise.exerciseId, current.sessionId)!!
        val result = sessionRepository.prefillFromPrevious(currentExercise.sessionExerciseId, history.sets)

        assertEquals(1, result.size)
        assertEquals(40.0, result[0].weightKg!!, 0.0) // untouched
        assertEquals(6, result[0].targetRepMin) // target already present, unchanged
        assertFalse(result[0].isCompleted)
        assertNull(result[0].actualReps)

        // A second exercise with empty sets receives the previous load as a suggestion.
        val added = sessionRepository.addExercise(current.sessionId, exercise.exerciseId)
        sessionRepository.appendSet(added.sessionExerciseId)
        val prefilled = sessionRepository.prefillFromPrevious(added.sessionExerciseId, history.sets)
        assertEquals(1, prefilled.size)
        assertEquals(80.0, prefilled[0].weightKg!!, 0.0)
        assertFalse(prefilled[0].isCompleted)
        assertNull(prefilled[0].actualReps)
        assertNotEquals(history.sets[0].setId, prefilled[0].setId)
    }

    @Test
    fun finishStoresTimestampsAndDerivesCompletionPerSet() = runBlocking {
        val exercise = saveExercise("Squat")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 2, min = 5, max = 5)
        val startedAt = System.currentTimeMillis() - 2_700_000L
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, startedAt)
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        val sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        // Completion is DERIVED at the write boundary: weight + reps log the set; no flag is
        // passed (a caller-supplied flag would be overwritten anyway).
        sessionRepository.saveSet(sets[0].copy(weightKg = 100.0, actualReps = 5))

        val finishedAt = startedAt + 2_700_000L
        sessionRepository.completeSession(session.sessionId, finishedAt)

        val finished = sessionRepository.getSession(session.sessionId)!!
        assertEquals(finishedAt, finished.completedAt)
        assertTrue(finished.updatedAt >= finishedAt)
        // The logged set is completed (derived); the empty set stays not logged; data is preserved.
        val reloaded = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertTrue(reloaded[0].isCompleted)
        assertFalse(reloaded[1].isCompleted)
        assertEquals(100.0, reloaded[0].weightKg!!, 0.0)
        assertEquals(5, reloaded[0].actualReps)
        val counts = com.liftlog.app.domain.model.SetCounts.of(
            sessionRepository.getSetsForSession(session.sessionId),
            listOf(sessionExercise).associateBy { it.sessionExerciseId },
        )
        assertEquals(2, counts.total)
        assertEquals(1, counts.completed)
        assertEquals(1, counts.notLogged)
    }

    @Test
    fun completingBeforeTheStartIsRejectedAtTheBoundary() = runBlocking {
        val exercise = saveExercise("Squat")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 1, min = null, max = null)
        val startedAt = System.currentTimeMillis() - 60_000L
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, startedAt)

        // A negative duration can never be stored (plan §7.4 duration rule).
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.completeSession(session.sessionId, startedAt - 1) }
        }
        assertNull(sessionRepository.getSession(session.sessionId)!!.completedAt)
    }

    @Test
    fun editingACompletedSessionKeepsIdentityAndCompletionTimestamp() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = createRoutineWith(exercise.exerciseId, targetSets = 2, min = 6, max = 8)
        val startedAt = System.currentTimeMillis() - 1_800_000L
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, startedAt)
        sessionRepository.completeSession(session.sessionId, startedAt + 1_800_000L)
        val routineName = routine.name
        val completedAt = sessionRepository.getSession(session.sessionId)!!.completedAt

        // Post-completion edit: fix a set's reps and add an exercise (plan §7.4).
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        val set = sessionRepository.getSets(sessionExercise.sessionExerciseId).first()
        sessionRepository.saveSet(set.copy(actualReps = 9))
        sessionRepository.saveSession(sessionRepository.getSession(session.sessionId)!!.copy(notes = "revised"))
        sessionRepository.addExercise(session.sessionId, exercise.exerciseId)

        val edited = sessionRepository.getSession(session.sessionId)!!
        assertEquals(session.sessionId, edited.sessionId) // identity preserved
        assertEquals(completedAt, edited.completedAt) // never reopened
        assertEquals(routine.routineId, edited.routineId)
        assertEquals(routineName, edited.routineNameSnapshot)
        assertEquals(9, sessionRepository.getSets(sessionExercise.sessionExerciseId).first().actualReps)
        assertEquals(2, sessionRepository.getSessionExercises(session.sessionId).size)
        assertNull(sessionRepository.getInProgressSession())
    }

    @Test
    fun routineEditsAndDeletionAfterStartNeverRewriteTheSession() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Push Day", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 3, false, 6, 8, null, null, null)),
        )
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, 1_000L)
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        sessionRepository.saveSet(
            sessionRepository.getSets(sessionExercise.sessionExerciseId).first()
                .copy(weightKg = 80.0, actualReps = 6, isCompleted = true),
        )
        sessionRepository.completeSession(session.sessionId, 2_000L)

        // Rename + restructure the routine, then delete it entirely.
        routineRepository.saveRoutine(routine.copy(name = "Push Day v2"))
        routineRepository.replaceRoutineExercises(
            routine.routineId,
            listOf(RoutineExercise("", routine.routineId, exercise.exerciseId, 1, 5, false, 1, 2, null, null, null)),
        )
        routineRepository.deleteRoutine(routine.routineId)

        val untouched = sessionRepository.getSession(session.sessionId)!!
        assertEquals("Push Day", untouched.routineNameSnapshot) // frozen snapshot
        assertEquals(routine.routineId, untouched.routineId) // provenance stays valid without an FK
        val sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
        assertEquals(3, sets.size) // configured set count is not rewritten
        assertTrue(sets.all { it.targetRepMin == 6 && it.targetRepMax == 8 })
        assertEquals(80.0, sets.first().weightKg!!, 0.0)
    }

    @Test
    fun transactionalFailuresLeaveNoPartialSessionOrReorder() = runBlocking {
        val a = saveExercise("A exercise")
        val b = saveExercise("B exercise")
        val session = sessionRepository.startEmptyWorkout("Rollback", System.currentTimeMillis())
        sessionRepository.addExercise(session.sessionId, a.exerciseId)
        sessionRepository.addExercise(session.sessionId, b.exerciseId)
        val exercises = sessionRepository.getSessionExercises(session.sessionId)

        // A reorder that references an unknown exercise must roll back completely. The RESTRICT
        // foreign key surfaces it as a SQLite constraint violation inside the transaction.
        assertThrows(Exception::class.java) {
            runBlocking {
                sessionRepository.replaceSessionExercises(
                    session.sessionId,
                    listOf(
                        SessionExercise(exercises[0].sessionExerciseId, session.sessionId, "nope", 1, null),
                    ),
                )
            }
        }
        val afterFailedReorder = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(listOf(a.exerciseId, b.exerciseId), afterFailedReorder.map { it.exerciseId })

        // An invalid set inside a multi-set replacement leaves the previous sets intact.
        val target = exercises[0].sessionExerciseId
        sessionRepository.appendSet(target)
        sessionRepository.appendSet(target)
        val before = sessionRepository.getSets(target)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                sessionRepository.replaceSets(
                    target,
                    listOf(
                        before[0].copy(setNumber = 1),
                        before[1].copy(setNumber = 2, weightKg = -5.0),
                    ),
                )
            }
        }
        assertEquals(before.map { it.setId }, sessionRepository.getSets(target).map { it.setId })

        // Starting from a routine that does not exist throws before writing anything.
        val sessionsBefore = sessionRepository.getSessions().size
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.startWorkoutFromRoutine("no-such-routine", 5_000L) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.addExercise(session.sessionId, "no-such-exercise") }
        }
        assertEquals(sessionsBefore, sessionRepository.getSessions().size)
        assertEquals(2, sessionRepository.getSessionExercises(session.sessionId).size)
    }

    @Test
    fun repositoryBoundaryRejectsInvalidSetAndSessionWrites() = runBlocking {
        val exercise = saveExercise("Squat")
        val session = sessionRepository.startEmptyWorkout("Validation", System.currentTimeMillis())
        val sessionExercise = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
        val set = sessionRepository.appendSet(sessionExercise.sessionExerciseId)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSet(set.copy(weightKg = -1.0)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSet(set.copy(actualReps = -1)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSet(set.copy(targetRepMin = 8)) } // half-specified range
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSet(set.copy(targetRepMin = 9, targetRepMax = 2)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSet(set.copy(rir = 11)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSet(set.copy(setNumber = 0)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { sessionRepository.saveSession(session.copy(sessionName = "  ")) }
        }
        // The rejected writes changed nothing.
        val unchanged = sessionRepository.getSet(set.setId)!!
        assertEquals(set.weightKg, unchanged.weightKg)
        assertEquals(set.setNumber, unchanged.setNumber)
    }

    // ---- helpers ----

    private suspend fun saveExercise(
        name: String,
        defaultMin: Int? = null,
        defaultMax: Int? = null,
    ): Exercise = exerciseRepository.saveExercise(
        Exercise(
            exerciseId = "",
            name = name,
            category = ExerciseCategory.CHEST,
            equipment = null,
            exerciseType = ExerciseType.WEIGHTED,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            measurementMode = MeasurementMode.REPS,
            weightConvention = WeightConvention.COMBINED_TOTAL,
            defaultRepMin = defaultMin,
            defaultRepMax = defaultMax,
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
        WorkoutRoutine("", "Routine for $exerciseId", null, 0L, 0L),
        listOf(RoutineExercise("", "", exerciseId, 1, targetSets, false, min, max, null, null, null)),
    )

    /** Logs one completed set in a started session and optionally finishes that session. */
    private suspend fun logCompletedSet(
        session: WorkoutSession,
        weightKg: Double,
        reps: Int,
        completedAt: Long?,
    ) {
        val sessionExercise = sessionRepository.getSessionExercises(session.sessionId).single()
        val set = sessionRepository.getSets(sessionExercise.sessionExerciseId).single()
        sessionRepository.saveSet(set.copy(weightKg = weightKg, actualReps = reps, isCompleted = true))
        if (completedAt != null) {
            sessionRepository.completeSession(session.sessionId, completedAt)
        }
    }
}