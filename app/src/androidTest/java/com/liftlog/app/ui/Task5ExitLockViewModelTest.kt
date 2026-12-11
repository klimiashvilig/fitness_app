package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level regression coverage for the Task 5 corrective FOLLOW-UP (prevent edits
 * during the exit flush — Task 5 scope only): while `isExiting` is true, EVERY direct
 * ViewModel input/mutation callback — text buffers, IME commits, steppers, toggles, set and
 * exercise structure, prefill, and `finish()` — must be rejected before touching state. The
 * UI half (disabled controls) is covered by `Task5ExitLockUiTest`.
 *
 * No Compose rule is needed: the test drives the ViewModel's public state and the database
 * directly, matching the project's instrumentation pattern for ViewModel behavior (there is
 * no JVM seam for AndroidViewModels — no Robolectric — ARCHITECTURE.md §7.8).
 *
 * Determinism: the in-flight state is held open with the test-only write-mutex seam
 * (`lockWriteMutexForTesting`) — the exit flush suspends on the mutex instead of racing the
 * real flush, so no arbitrary sleep creates the race. The guard sits at the top of every
 * callback, BEFORE the state update and before any scheduling: unchanged buffers therefore
 * prove nothing was queued. The only bounded wait is an observation window AFTER the mutex is
 * released — a coroutine that escaped the guard would execute within milliseconds of the
 * release, so watching the database for two seconds proves none lands (the window bounds how
 * long the test WATCHES for deviations; it never creates the race).
 *
 * The fixture is an IN-PROGRESS session with two exercises of two sets each and per-exercise
 * notes — enough structure that a leaked reorder, removal, addition, toggle, or `finish()`
 * is visible in the database snapshot (a leaked `finish()` would set `completed_at`, which
 * this session must never get).
 */
@RunWith(AndroidJUnit4::class)
class Task5ExitLockViewModelTest {

    private val vmRegistry = ManualViewModelRegistry()

    /** Cancels any manually created ViewModel's scope while the harness DB still exists. */
    @After
    fun releaseManuallyCreatedViewModels() {
        vmRegistry.releaseAll()
    }

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task5_exit_lock_vm")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** Wipes sessions between tests (isolated fixtures only). */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
        }
    }

    @Test
    fun directCallbacksCannotMutateBuffersOrScheduleWritesWhileExiting() {
        val exerciseOne = saveExercise("T5LockVm E1 ${uid()}")
        val exerciseTwo = saveExercise("T5LockVm E2 ${uid()}")
        val exerciseThree = saveExercise("T5LockVm E3 ${uid()}")
        val session = seedActiveTwoByTwo(exerciseOne.exerciseId, exerciseTwo.exerciseId)
        val before = dbSnapshot(session.sessionId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        val exited = AtomicBoolean(false)
        vm.load(session.sessionId)
        awaitVmCondition(vm) { state ->
            !state.isLoading &&
                state.sessionId == session.sessionId &&
                state.exercises.size == 2 &&
                state.exercises.all { it.sets.size == 2 }
        }
        val notesBefore = vm.state.value.sessionNotesText
        val setZeroZero = vm.state.value.exercises[0].sets[0]

        // Hold the write mutex, then request the exit: the flush suspends on the mutex instead
        // of racing — `isExiting` is set synchronously and the editor is observably locked.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.requestExit { exited.set(true) }
        assertTrue(vm.state.value.isExiting)
        assertFalse(exited.get())

        // Every input/mutation callback — text buffers, commits, the unit selector, toggles,
        // set and exercise structure, prefill, and finish — invoked directly on the ViewModel
        // while the exit flush is in flight. An unguarded callback would synchronously change
        // a buffer (text/notes) or queue a write that escapes the lock (structure/toggles/
        // finish); every one of them must be rejected before touching state.
        vm.onWeightTextChange(0, 0, "999")
        vm.commitWeight(0, 0)
        vm.onRepsTextChange(0, 0, "99")
        vm.commitReps(0, 0)
        vm.onTargetTextChange(0, 0, "3", "4")
        vm.commitTarget(0, 0)
        vm.onRirTextChange(0, 0, "9")
        vm.commitRir(0, 0)
        vm.onSessionNotesChange("hijacked")
        vm.commitSessionNotes()
        vm.onExerciseNotesChange(0, "hijacked")
        vm.commitExerciseNotes(0)
        vm.onSetWeightUnitSelected(0, 0, WeightUnit.LB)
        vm.onDurationTextChange(0, 0, "77")
        vm.addSet(0)
        vm.addWarmUpSet(0)
        vm.setNoWeights(0, true)
        vm.removeSet(0, 0)
        vm.addExercise(exerciseThree)
        vm.removeExercise(1)
        vm.moveExercise(0, 1)
        vm.prefillFromPrevious(0)
        vm.finish()

        // Synchronous proof: not one buffer, note, flag, or structure changed. The guard sits
        // at the top of every callback — before the state update AND before any scheduling — so
        // unchanged buffers mean nothing was queued, and no mutation was ever attempted: the
        // error paths (and their snackbar events) sit behind failed repository writes, so the
        // database snapshot below and the bounded no-write window prove no error path was
        // entered. (The former `hasPendingSnackbarEvent` seam died with the Task 5 final
        // corrective pass's Channel→SharedFlow switch: a replay-less SharedFlow keeps no
        // inspectable buffer, and with no collector there is nothing to inspect anyway.)
        val locked = vm.state.value
        assertTrue(locked.isExiting)
        assertFalse(locked.isFinishing)
        assertNull("The session must stay in progress", locked.completedAt)
        assertEquals(notesBefore, locked.sessionNotesText)
        assertEquals("ex note 0", locked.exercises[0].notesText)
        assertEquals("ex note 1", locked.exercises[1].notesText)
        assertEquals(2, locked.exercises.size)
        assertEquals(2, locked.exercises[0].sets.size)
        assertEquals(2, locked.exercises[1].sets.size)
        assertEquals(setZeroZero.weightText, locked.exercises[0].sets[0].weightText)
        assertEquals(setZeroZero.repsText, locked.exercises[0].sets[0].repsText)
        assertEquals(setZeroZero.targetMinText, locked.exercises[0].sets[0].targetMinText)
        assertEquals(setZeroZero.targetMaxText, locked.exercises[0].sets[0].targetMaxText)
        assertEquals(setZeroZero.rirText, locked.exercises[0].sets[0].rirText)
        assertEquals(SetOutcome.COMPLETED, locked.exercises[0].sets[0].outcome)
        assertFalse(locked.exercises[0].sets[0].isWarmup)
        assertEquals(
            before.exercises.map { it.sessionExerciseId },
            locked.exercises.map { it.sessionExerciseId },
        )

        // Release the mutex: the suspended flush completes (writing nothing — every buffer
        // still matches the stored rows) and the exit runs.
        vm.unlockWriteMutexForTesting()
        awaitExitFlag(exited)

        // The database matches the seeded snapshot exactly — no leak, no reorder, no added or
        // removed row, no completion, no timestamp moved.
        assertEquals(before, dbSnapshot(session.sessionId))
        // Bounded observation window: coroutines that escaped the guard would execute within
        // milliseconds of the release; none may ever land.
        observeNoWrites { assertEquals(before, dbSnapshot(session.sessionId)) }
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** Polls the ViewModel's public state until [condition] holds (deterministic, bounded). */
    private fun awaitVmCondition(
        vm: ActiveWorkoutViewModel,
        timeoutMillis: Long = 30_000,
        condition: (ActiveWorkoutUiState) -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last: ActiveWorkoutUiState? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.state.value
            if (condition(last)) return
            Thread.sleep(25)
        }
        throw AssertionError("ViewModel state condition never met (last: $last)")
    }

    /** Polls the exit flag until the flush completed and navigation ran (bounded). */
    private fun awaitExitFlag(flag: AtomicBoolean, timeoutMillis: Long = 30_000) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (flag.get()) return
            Thread.sleep(25)
        }
        throw AssertionError("The exit never completed within ${timeoutMillis} ms")
    }

    /**
     * Bounded observation window: a write that escaped the exit-flush lock would land within
     * milliseconds of the mutex release, so watching for [windowMillis] proves none lands.
     */
    private fun observeNoWrites(
        windowMillis: Long = 2_000,
        check: () -> Unit,
    ) {
        val deadline = System.currentTimeMillis() + windowMillis
        do {
            check()
            Thread.sleep(100)
        } while (System.currentTimeMillis() < deadline)
    }

    /**
     * An IN-PROGRESS session with TWO exercises of TWO sets each and per-exercise notes.
     * Set (0,0) carries the target range 6–8. Left unfinished so a leaked `finish()` would
     * have to set `completed_at` — which the snapshot must never show.
     */
    private fun seedActiveTwoByTwo(exerciseOneId: String, exerciseTwoId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5LockVm target ${uid()}", 1_000_000L)
        val e0 = sessionRepository().addExercise(session.sessionId, exerciseOneId)
        val e1 = sessionRepository().addExercise(session.sessionId, exerciseTwoId)
        sessionRepository().saveSessionExercise(e0.copy(notes = "ex note 0"))
        sessionRepository().saveSessionExercise(e1.copy(notes = "ex note 1"))
        val s00 = sessionRepository().appendSet(e0.sessionExerciseId)
        // Target met by the logged reps — the derived outcome is COMPLETED (a logged value
        // below the target minimum would derive FAILED).
        sessionRepository().saveSet(
            s00.copy(weightKg = 70.0, actualReps = 5, targetRepMin = 5, targetRepMax = 8, isCompleted = true),
        )
        val s01 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(
            s01.copy(weightKg = 80.0, actualReps = 6, targetRepMin = null, targetRepMax = null, isCompleted = true),
        )
        val s10 = sessionRepository().appendSet(e1.sessionExerciseId)
        sessionRepository().saveSet(
            s10.copy(weightKg = 90.0, actualReps = 7, targetRepMin = null, targetRepMax = null, isCompleted = true),
        )
        val s11 = sessionRepository().appendSet(e1.sessionExerciseId)
        sessionRepository().saveSet(
            s11.copy(weightKg = 100.0, actualReps = 8, targetRepMin = null, targetRepMax = null, isCompleted = true),
        )
        sessionRepository().getSession(session.sessionId)!!
    }

    /** Everything the exit flush (or a leaked write) must never change, as data classes. */
    private data class DbSnapshot(
        val session: WorkoutSession,
        val exercises: List<SessionExercise>,
        val sets: List<SetEntry>,
    )

    private fun dbSnapshot(sessionId: String): DbSnapshot = runBlocking {
        val session = sessionRepository().getSession(sessionId)!!
        val exercises = sessionRepository().getSessionExercises(sessionId).sortedBy { it.exerciseOrder }
        val sets = exercises.flatMap { sessionRepository().getSets(it.sessionExerciseId) }
            .sortedBy { it.setId }
        DbSnapshot(session, exercises, sets)
    }

    private fun saveExercise(name: String): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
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
}