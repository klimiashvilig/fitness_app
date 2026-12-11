package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import android.database.SQLException
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Relationship/constraint/transaction behavior tests (Task 2 acceptance criteria
 * "Foreign-key and transaction behavior is tested" and "Historical data design is
 * independent of mutable routines").
 *
 * Behavioral coverage of the ARCHITECTURE.md §5.2/§5.3 contract:
 * - session deletion CASCADEs to session exercises and their sets,
 * - routine deletion CASCADEs to routine exercises but NEVER touches sessions,
 * - deleting a referenced exercise is RESTRICTed (and exercises have no delete path at all),
 * - inserting a child row with a dangling foreign key fails,
 * - transactional slot replacement rolls back completely on failure,
 * - repository validation rejects §5.3 invariant violations before they reach the database.
 */
@RunWith(AndroidJUnit4::class)
class RoomRelationshipsTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var sessionRepository: RoomSessionRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("rels")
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
    fun deletingSessionCascadesToExercisesAndSets() = runBlocking {
        val fixture = createSessionWithSet()

        sessionRepository.deleteSession(fixture.sessionId)

        assertNull(sessionRepository.getSession(fixture.sessionId))
        assertTrue(sessionRepository.getSessionExercises(fixture.sessionId).isEmpty())
        assertNull(sessionRepository.getSet(fixture.setId))
        assertEquals(0, database.sessionDao().countSets())
    }

    @Test
    fun deletingRoutineCascadesSlotsButNeverTouchesSessions() = runBlocking {
        // A routine with one slot, and a session that started "from" it (provenance reference).
        val routine = routineRepository.saveRoutine(
            WorkoutRoutine("", "Push Day", null, 0L, 0L),
        )
        val exercise = exerciseRepository.saveExercise(sampleExercise("Bench Press"))
        routineRepository.replaceRoutineExercises(
            routine.routineId,
            listOf(
                RoutineExercise("", routine.routineId, exercise.exerciseId, 1, 3, false, null, null, null, null, null),
            ),
        )
        val session = sessionRepository.saveSession(
            WorkoutSession(
                sessionId = "",
                routineId = routine.routineId,
                routineNameSnapshot = routine.name,
                sessionName = "From routine",
                startedAt = 1_000L,
                completedAt = null,
                notes = null,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )

        routineRepository.deleteRoutine(routine.routineId)

        // Routine + its slots are gone...
        assertNull(routineRepository.getRoutine(routine.routineId))
        assertEquals(0, database.routineDao().countRoutineExercises())
        // ...but the session and its provenance snapshot survive completely (plan §6.3/§10).
        val surviving = sessionRepository.getSession(session.sessionId)
        assertNotNull("Session must survive routine deletion", surviving)
        assertEquals(routine.routineId, surviving!!.routineId)
        assertEquals("Push Day", surviving.routineNameSnapshot)
    }

    @Test
    fun deletingReferencedExerciseIsRestricted() = runBlocking {
        val exercise = exerciseRepository.saveExercise(sampleExercise("Squat"))
        createSessionWithSet(exerciseId = exercise.exerciseId)

        // Exercises have no repository delete path (archive-only, §5.2); even a raw delete
        // must be refused by the RESTRICT foreign keys.
        assertThrows(SQLException::class.java) {
            database.openHelper.writableDatabase.execSQL(
                "DELETE FROM exercises WHERE exercise_id = ?",
                arrayOf(exercise.exerciseId),
            )
        }
        // The exercise and its history remain intact.
        assertNotNull(exerciseRepository.getExercise(exercise.exerciseId))
        assertEquals(1, database.sessionDao().countSets())
    }

    @Test
    fun insertingChildWithDanglingForeignKeyFails() = runBlocking {
        val session = sessionRepository.saveSession(
            WorkoutSession("", null, null, "Empty", 1_000L, null, null, 0L, 0L),
        )
        // The FK contract is proven at the DATABASE level with a raw insert (Task 7 note: the
        // repository's saveSessionExercise now resolves the exercise first to snapshot its
        // configuration, so an unknown exercise is refused earlier with an IllegalArgumentException
        // — the schema-level RESTRICT guarantee is what this test asserts).
        assertNotNull(
            captureFailure<SQLException> {
                database.openHelper.writableDatabase.execSQL(
                    "INSERT INTO session_exercises (session_exercise_id, session_id, exercise_id, " +
                        "exercise_order, notes, measurement_mode, load_mode, weight_convention) " +
                        "VALUES (?, ?, 'does-not-exist', 1, NULL, 'REPS', 'NO_EXTERNAL_LOAD', 'NONE')",
                    arrayOf<Any?>("se-dangling", session.sessionId),
                )
            },
        )
    }

    @Test
    fun transactionalSlotReplacementRollsBackCompletelyOnFailure() = runBlocking {
        val routine = routineRepository.saveRoutine(
            WorkoutRoutine("", "Leg Day", null, 0L, 0L),
        )
        val squat = exerciseRepository.saveExercise(sampleExercise("Squat"))
        val press = exerciseRepository.saveExercise(sampleExercise("Shoulder Press"))
        routineRepository.replaceRoutineExercises(
            routine.routineId,
            listOf(
                RoutineExercise("", routine.routineId, squat.exerciseId, 1, 5, false, null, null, null, null, null),
            ),
        )

        // A replacement whose second slot references a missing exercise must fail the whole
        // transaction — the original slot set has to survive untouched.
        val broken = listOf(
            RoutineExercise("", routine.routineId, press.exerciseId, 1, 3, false, null, null, null, null, null),
            RoutineExercise("", routine.routineId, "missing-exercise", 2, 3, false, null, null, null, null, null),
        )
        assertNotNull(captureFailure<SQLException> {
            routineRepository.replaceRoutineExercises(routine.routineId, broken)
        })

        val surviving = routineRepository.getRoutineExercises(routine.routineId)
        assertEquals(1, surviving.size)
        assertEquals(squat.exerciseId, surviving[0].exerciseId)
    }

    @Test
    fun repositoryValidationRejectsInvariantViolations() = runBlocking {
        val fixture = createSessionWithSet()

        // §5.3 invariants (Room cannot express CHECK constraints — repository layer enforces).
        assertNotNull(captureFailure<IllegalArgumentException> {
            sessionRepository.saveSet(setEntry(fixture.sessionExerciseId, weightKg = -1.0))
        })
        assertNotNull(captureFailure<IllegalArgumentException> {
            sessionRepository.saveSet(setEntry(fixture.sessionExerciseId, actualReps = -3))
        })
        assertNotNull(captureFailure<IllegalArgumentException> {
            sessionRepository.saveSet(setEntry(fixture.sessionExerciseId, rir = 11))
        })
        assertNotNull(captureFailure<IllegalArgumentException> {
            sessionRepository.saveSet(setEntry(fixture.sessionExerciseId, targetRepMin = 8, targetRepMax = 4))
        })
        assertNotNull(captureFailure<IllegalArgumentException> {
            sessionRepository.saveSet(setEntry(fixture.sessionExerciseId, targetRepMin = 4, targetRepMax = null))
        })
        // Valid writes still work.
        sessionRepository.saveSet(
            setEntry(fixture.sessionExerciseId, weightKg = 102.5, targetRepMin = 4, targetRepMax = 6),
        )
        assertEquals(2, sessionRepository.getSets(fixture.sessionExerciseId).size)

        // Session completion ordering invariant (§11.4 sanity).
        assertNotNull(captureFailure<IllegalArgumentException> {
            sessionRepository.completeSession(fixture.sessionId, 500L)
        })
        // A valid completion works.
        sessionRepository.completeSession(fixture.sessionId, 2_000L)
        assertNotNull(sessionRepository.getSession(fixture.sessionId)?.completedAt)
    }

    // ---- helpers ----

    /**
     * Runs [block] and returns the thrown exception if it matches [T], else null. Inline so
     * suspend repository calls are allowed inside the lambda from the runBlocking test body
     * (JUnit's assertThrows takes a non-suspend lambda).
     */
    private inline fun <reified T : Throwable> captureFailure(block: () -> Unit): Throwable? =
        runCatching { block() }.exceptionOrNull()?.takeIf { it is T }

    private data class SessionFixture(
        val sessionId: String,
        val sessionExerciseId: String,
        val setId: String,
    )

    private fun createSessionWithSet(exerciseId: String? = null): SessionFixture = runBlocking {
        val exercise = exerciseId?.let { requireNotNull(exerciseRepository.getExercise(it)) }
            ?: exerciseRepository.saveExercise(sampleExercise("Bench Press"))
        val session = sessionRepository.saveSession(
            WorkoutSession("", null, null, "Session", 1_000L, null, null, 0L, 0L),
        )
        val sessionExercise = sessionRepository.saveSessionExercise(
            SessionExercise("", session.sessionId, exercise.exerciseId, 1, null),
        )
        val set = sessionRepository.saveSet(setEntry(sessionExercise.sessionExerciseId))
        SessionFixture(session.sessionId, sessionExercise.sessionExerciseId, set.setId)
    }

    private fun setEntry(
        sessionExerciseId: String,
        weightKg: Double? = 60.0,
        actualReps: Int? = 8,
        targetRepMin: Int? = null,
        targetRepMax: Int? = null,
        rir: Int? = null,
    ) = SetEntry(
        setId = "",
        sessionExerciseId = sessionExerciseId,
        setNumber = 1,
        weightKg = weightKg,
        actualReps = actualReps,
        targetRepMin = targetRepMin,
        targetRepMax = targetRepMax,
        isWarmup = false,
        isCompleted = false,
        rir = rir,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private fun sampleExercise(name: String) = Exercise(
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
    )
}