package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 3 routine/template behaviors (plan §6.3) against isolated encrypted version-1
 * databases: create/edit/rename/delete, transactional duplicate with independent identity,
 * persistent ordering, slot defaults surviving close/reopen, validation rejections that
 * leave prior state intact, and transactional rollback of a partially invalid create.
 */
@RunWith(AndroidJUnit4::class)
class RoutineTask3Test {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("routine3")
        database = harness.factory().create()
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun createEditRenameDeleteRoutine() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val created = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Push Day", "Heavy pressing", 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 3, false, 6, 8, null, null, 90)),
        )
        assertTrue(created.routineId.isNotBlank())
        assertEquals(1, routineRepository.getRoutines().size)
        assertEquals(1, routineRepository.getRoutineExercises(created.routineId).size)

        // Rename (metadata-only save keeps created_at).
        val createdAt = routineRepository.getRoutine(created.routineId)!!.createdAt
        routineRepository.saveRoutine(created.copy(name = "Push Day v2"))
        val renamed = routineRepository.getRoutine(created.routineId)!!
        assertEquals("Push Day v2", renamed.name)
        assertEquals(createdAt, renamed.createdAt)

        // Atomic slot replacement through the editor-save primitive.
        routineRepository.saveRoutineWithExercises(
            renamed.copy(description = null),
            listOf(RoutineExercise("", created.routineId, exercise.exerciseId, 1, 5, false, null, null, null, null, null)),
        )
        val slots = routineRepository.getRoutineExercises(created.routineId)
        assertEquals(1, slots.size)
        assertEquals(5, slots[0].targetSets)

        // Delete cascades the slots; nothing else is touched.
        routineRepository.deleteRoutine(created.routineId)
        assertTrue(routineRepository.getRoutines().isEmpty())
        assertEquals(0, routineRepository.getRoutineExercises(created.routineId).size)
    }

    @Test
    fun duplicateCreatesIndependentRoutineWithNewIdentities() = runBlocking {
        val exerciseA = saveExercise("Exercise A")
        val exerciseB = saveExercise("Exercise B")
        val original = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Push Day", "desc", 0L, 0L),
            listOf(
                RoutineExercise("", "", exerciseA.exerciseId, 1, 3, false, 6, 8, null, null, 90),
                RoutineExercise("", "", exerciseB.exerciseId, 2, 5, false, 3, 5, null, null, null),
            ),
        )

        val copy = routineRepository.duplicateRoutine(original.routineId)
        assertNotEquals(original.routineId, copy.routineId)
        assertEquals("Push Day (copy)", copy.name)

        val originalSlots = routineRepository.getRoutineExercises(original.routineId)
        val copySlots = routineRepository.getRoutineExercises(copy.routineId)
        assertEquals(2, copySlots.size)
        // Order, membership, and defaults are copied verbatim…
        assertEquals(originalSlots.map { it.exerciseOrder }, copySlots.map { it.exerciseOrder })
        assertEquals(originalSlots.map { it.exerciseId }, copySlots.map { it.exerciseId })
        assertEquals(originalSlots.map { it.targetSets }, copySlots.map { it.targetSets })
        assertEquals(
            originalSlots.map { it.defaultRepMin to it.defaultRepMax },
            copySlots.map { it.defaultRepMin to it.defaultRepMax },
        )
        assertEquals(
            originalSlots.map { it.defaultRestSeconds },
            copySlots.map { it.defaultRestSeconds },
        )
        // …but every row has a genuinely new identity.
        assertTrue(copySlots.all { it.routineExerciseId.isNotBlank() })
        assertEquals(
            emptySet<String>(),
            copySlots.map { it.routineExerciseId }.toSet()
                .intersect(originalSlots.map { it.routineExerciseId }.toSet()),
        )

        // Independence: editing the copy never mutates the original.
        routineRepository.replaceRoutineExercises(
            copy.routineId,
            listOf(RoutineExercise("", copy.routineId, exerciseA.exerciseId, 1, 1, false, null, null, null, null, null)),
        )
        assertEquals(2, routineRepository.getRoutineExercises(original.routineId).size)
        assertEquals(1, routineRepository.getRoutineExercises(copy.routineId).size)
        assertEquals("Push Day", routineRepository.getRoutine(original.routineId)!!.name)
    }

    @Test
    fun duplicateOfMissingRoutineFailsAndCreatesNothing() = runBlocking {
        val error = runCatching { routineRepository.duplicateRoutine("missing-id") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(routineRepository.getRoutines().isEmpty())
    }

    @Test
    fun reorderPersistsNormalizedOrders() = runBlocking {
        val exerciseA = saveExercise("A")
        val exerciseB = saveExercise("B")
        val exerciseC = saveExercise("C")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "R", null, 0L, 0L),
            listOf(
                RoutineExercise("", "", exerciseA.exerciseId, 1, 3, false, null, null, null, null, null),
                RoutineExercise("", "", exerciseB.exerciseId, 2, 3, false, null, null, null, null, null),
                RoutineExercise("", "", exerciseC.exerciseId, 3, 3, false, null, null, null, null, null),
            ),
        )

        // Move C to the front, then renumber 1..n and replace (transactional primitive).
        val slots = routineRepository.getRoutineExercises(routine.routineId)
        val reordered = listOf(slots[2], slots[0], slots[1])
            .mapIndexed { index, slot -> slot.copy(exerciseOrder = index + 1) }
        routineRepository.replaceRoutineExercises(routine.routineId, reordered)

        val readBack = routineRepository.getRoutineExercises(routine.routineId)
        assertEquals(
            listOf(exerciseC.exerciseId, exerciseA.exerciseId, exerciseB.exerciseId),
            readBack.map { it.exerciseId },
        )
        assertEquals(listOf(1, 2, 3), readBack.map { it.exerciseOrder })
    }

    @Test
    fun slotDefaultsSurviveCloseAndReopen() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Persist Day", "notes", 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 4, false, 6, 8, null, null, 120)),
        )

        database.close()
        // Re-open the same encrypted database (fresh factory, same wrapped-key file).
        database = harness.factory().create()
        val reopened = RoomRoutineRepository(database, database.routineDao())

        val loaded = reopened.getRoutine(routine.routineId)
        assertNotNull(loaded)
        assertEquals("Persist Day", loaded!!.name)
        assertEquals("notes", loaded.description)
        val slots = reopened.getRoutineExercises(routine.routineId)
        assertEquals(1, slots.size)
        assertEquals(4, slots[0].targetSets)
        assertEquals(6, slots[0].defaultRepMin)
        assertEquals(8, slots[0].defaultRepMax)
        assertEquals(120, slots[0].defaultRestSeconds)
    }

    @Test
    fun invalidSlotDefaultsAreRejectedAndLeavePriorSlotsIntact() = runBlocking {
        val exercise = saveExercise("Bench Press")
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "R", null, 0L, 0L),
            listOf(RoutineExercise("", "", exercise.exerciseId, 1, 3, false, 5, 8, null, null, 60)),
        )
        val before = routineRepository.getRoutineExercises(routine.routineId)

        // Invalid set count.
        assertValidationFails {
            routineRepository.replaceRoutineExercises(
                routine.routineId,
                listOf(before[0].copy(targetSets = 0)),
            )
        }
        // Inverted rep range.
        assertValidationFails {
            routineRepository.replaceRoutineExercises(
                routine.routineId,
                listOf(before[0].copy(defaultRepMin = 9, defaultRepMax = 2)),
            )
        }
        // Half-specified rep range.
        assertValidationFails {
            routineRepository.replaceRoutineExercises(
                routine.routineId,
                listOf(before[0].copy(defaultRepMin = 5, defaultRepMax = null)),
            )
        }
        // Negative rest interval.
        assertValidationFails {
            routineRepository.replaceRoutineExercises(
                routine.routineId,
                listOf(before[0].copy(defaultRestSeconds = -5)),
            )
        }

        // Every rejection left the prior slot set untouched (validation precedes the write).
        val after = routineRepository.getRoutineExercises(routine.routineId)
        assertEquals(before.map { it.routineExerciseId }, after.map { it.routineExerciseId })
        assertEquals(3, after[0].targetSets)
        assertEquals(5, after[0].defaultRepMin)
        assertEquals(8, after[0].defaultRepMax)
        assertEquals(60, after[0].defaultRestSeconds)
    }

    @Test
    fun createWithUnknownExerciseRollsBackEntirely() = runBlocking {
        // An invalid exercise FK must roll back the whole transactional create — no
        // partially-created routine may survive (plan §13 transactional multi-record ops).
        val error = runCatching {
            routineRepository.createRoutineWithExercises(
                WorkoutRoutine("", "Ghost", null, 0L, 0L),
                listOf(RoutineExercise("", "", "no-such-exercise-id", 1, 3, false, null, null, null, null, null)),
            )
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(routineRepository.getRoutines().isEmpty())
    }

    @Test
    fun saveRoutineWithExercisesOnMissingRoutineFails() = runBlocking {
        val error = runCatching {
            routineRepository.saveRoutineWithExercises(
                WorkoutRoutine("missing", "X", null, 0L, 0L),
                emptyList(),
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    private suspend fun assertValidationFails(block: suspend () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected IllegalArgumentException, got: $error", error is IllegalArgumentException)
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