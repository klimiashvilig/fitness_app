package com.liftlog.app.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level regression coverage for the Task 7 CORRECTIVE pass (duration stepper data
 * loss). Two defects are pinned down:
 *
 * 1. The duration stepper used to prioritize the PERSISTED value over the user's pending typed
 *    buffer, so stepping "45" typed over a stored 30 saved 35 instead of 50. The stepper's base
 *    is now the valid typed buffer first, then the stored value, then the zero fallback — with
 *    the existing 1..86 400 s bounds and no silent acceptance of invalid typed input.
 * 2. The stepper's success callback used to UNCONDITIONALLY overwrite `durationText` with the
 *    value it saved (the Task 6 defect-2 class): a newer duration edit typed while the stepper
 *    write was suspended was overwritten by the stale callback, and the subsequent debounce
 *    could then persist the stale value. The stepper now consumes only the pending-edit identity
 *    it captured at operation start; a newer edit survives untouched and is committed by its
 *    own debounce job or the finish/exit flush.
 *
 * Determinism: same model as [Task6StepperRaceTest] — the real ViewModel and the harness
 * database; the test holds the write mutex through the existing `lockWriteMutexForTesting` seam
 * so the stepper operation is fully QUEUED at a controlled suspension point (never sampled with
 * a sleep), and every release phase is observed through bounded polls onto deterministic
 * convergence points. The finish/exit flush serializes behind the stepper on the SAME mutex, so
 * the post-race ordering (stepper → flush) is deterministic without any timing assumption.
 */
@RunWith(AndroidJUnit4::class)
class Task7DurationStepperRaceTest {

    private val vmRegistry = ManualViewModelRegistry()
    private val snackbarScopes = mutableListOf<CoroutineScope>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task7_duration_stepper_race")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
            settingsRepository().setWeightUnit(WeightUnit.KG)
        }
    }

    @After
    fun releaseViewModelsAndResetUnit() {
        snackbarScopes.forEach { it.cancel() }
        snackbarScopes.clear()
        vmRegistry.releaseAll()
        runBlocking { settingsRepository().setWeightUnit(WeightUnit.KG) }
    }

    // ---- Test A. The stepper uses the pending typed input as its base ----

    /**
     * Stored 30 s, the user types 45 s, and `+5` is triggered before the debounce commits: the
     * stepper's base is the TYPED 45, not the stored 30 — the result is 50 in both the buffer
     * and the database (the pre-fix behavior saved 35). The consumed pending edit is retired and
     * the buffer is re-rendered from the persisted value.
     */
    @Test
    fun stepperUsesPendingTypedInputAsItsBaseOnIncrement() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        // The "45" debounce job can never run while the mutex is held by the test, and the
        // stepper cancels it anyway — the typed edit is fully pending when the stepper starts.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45")
        assertEquals(mapOf(setId to 45), vm.pendingDurationSecondsForTesting())
        vm.adjustDuration(0, 0, 5)
        vm.unlockWriteMutexForTesting()

        awaitSetDuration(session.sessionId, setId, 50)
        awaitBufferText(vm, 0, 0, "50")
        awaitPendingDurationEmpty(vm, "The stepper must retire the pending edit it consumed")
    }

    /**
     * The decrement mirror of [stepperUsesPendingTypedInputAsItsBaseOnIncrement]: typed 45 over
     * a stored 30, then `-5` — the result is 40 (the pre-fix behavior would have saved 25).
     */
    @Test
    fun stepperUsesPendingTypedInputAsItsBaseOnDecrement() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45")
        vm.adjustDuration(0, 0, -5)
        vm.unlockWriteMutexForTesting()

        awaitSetDuration(session.sessionId, setId, 40)
        awaitBufferText(vm, 0, 0, "40")
        awaitPendingDurationEmpty(vm)
    }

    /**
     * Invalid typed input is never silently accepted as a valid duration base: a typed buffer
     * that cannot be persisted falls back to the STORED value for the stepper (the same buffer-
     * rendering semantics the Task 6 weight stepper has for an invalid buffer). The stepper's
     * persisted result must derive from 30, never from the unparsable text.
     */
    @Test
    fun stepperFallsBackToStoredValueWhenTypedBufferIsInvalid() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "4x")
        assertTrue(
            "Invalid typed text must not create a pending duration edit",
            vm.pendingDurationSecondsForTesting().isEmpty(),
        )
        vm.adjustDuration(0, 0, 5)
        vm.unlockWriteMutexForTesting()

        // Base = stored 30 → 35; the invalid text is never used as a base and never persisted.
        awaitSetDuration(session.sessionId, setId, 35)
        awaitBufferText(vm, 0, 0, "35")
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    // ---- Test B. A newer edit survives an in-flight stepper write ----

    /**
     * Race with NO pending entry at stepper start (stored 30, untouched buffer): the stepper is
     * queued on the write mutex, a NEW valid edit ("60") is entered while it is suspended there,
     * then both run — the stepper persists its stepped value (35, its captured base) but must
     * NOT retire the newer pending entry or overwrite the newer text. The finish flush
     * (serialized behind the stepper on the same mutex) then commits the newer value, so the
     * database ends on the USER'S 60, never the stepper's 35.
     */
    @Test
    fun newerEditTypedDuringStepperWriteSurvivesAndIsEventuallyPersisted() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustDuration(0, 0, 5) // queued; captures "no pending edit", typed base 30
        vm.onDurationTextChange(0, 0, "60") // NEWER edit while the stepper is suspended
        assertEquals(
            "The newer edit must be pending while the stepper is suspended",
            mapOf(setId to 60),
            vm.pendingDurationSecondsForTesting(),
        )
        assertEquals("60", bufferText(vm, 0, 0))

        // Release: the stepper resumes FIRST (it queued earliest), persists 35, and its
        // onWritten must skip the newer entry (a fresh identity where the capture saw none).
        // The finish flush runs behind it and commits the newer value.
        vm.unlockWriteMutexForTesting()
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetDuration(session.sessionId, setId, 60)
        assertEquals(
            "The newer text must survive the stepper's completion", "60", bufferText(vm, 0, 0),
        )
        assertTrue(
            "The flush must leave nothing pending",
            vm.pendingDurationSecondsForTesting().isEmpty(),
        )
        assertNotNull(
            "The session must be completed",
            runBlocking { sessionRepository().getSession(session.sessionId) }!!.completedAt,
        )
    }

    /**
     * Race where the stepper DID consume a pending entry at start (typed "45", identity v1) but
     * a NEWER edit ("60", identity v2) replaces it while the stepper is suspended. The stepper's
     * completion must not retire v2, must not rewrite the buffer with its own stepped 50, and
     * must not cancel the newer edit's debounce job — the finish flush then commits 60.
     */
    @Test
    fun stepperWriteCannotRetireNewerEditThatReplacedItsConsumedPendingEntry() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45") // pending identity v1 — the stepper will consume it
        vm.adjustDuration(0, 0, 5) // captures v1 and the typed base 45; cancels the "45" debounce
        vm.onDurationTextChange(0, 0, "60") // NEWER identity v2 while the stepper is suspended
        assertEquals(
            "The newer edit must own the pending slot while the stepper is suspended",
            mapOf(setId to 60),
            vm.pendingDurationSecondsForTesting(),
        )

        vm.unlockWriteMutexForTesting()
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetDuration(session.sessionId, setId, 60)
        assertEquals("60", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    // ---- Test C. A failed stepper write preserves the user's input ----

    /**
     * The stepper's repository read fails mid-flight (the row is deleted while the operation is
     * queued on the write mutex, so its `getSet` returns null and the write throws before
     * `onWritten`). The user's pending duration edit and buffer must be untouched, and a retry
     * (an IME commit once the row exists again) persists the intended value.
     */
    @Test
    fun failedStepperWriteKeepsPendingEditAndAllowsRetry() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)
        val messages = ConcurrentLinkedQueue<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        snackbarScopes += scope
        scope.launch { vm.snackbarMessages.collect { messages.add(it) } }

        val original = runBlocking { sessionRepository().getSet(setId) }!!

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45") // pending identity v1 — the stepper consumes it
        vm.adjustDuration(0, 0, 5) // queued; would save 50
        // Fail the stepper's read-modify-write: its row disappears before it resumes.
        runBlocking { sessionRepository().deleteSet(setId) }
        vm.unlockWriteMutexForTesting()

        // The failed write surfaces its error (proving the stepper operation actually resumed
        // and failed at its repository step) — `onWritten` never runs.
        awaitCondition("The stepper failure must surface a save error") {
            messages.any { it.contains("Could not save duration") }
        }

        // The user's pending edit and buffer are intact; nothing was discarded by the failure.
        assertEquals(
            "A failed stepper write must not discard the pending edit",
            mapOf(setId to 45),
            vm.pendingDurationSecondsForTesting(),
        )
        assertEquals("45", bufferText(vm, 0, 0))
        assertNull(
            "The row must still be deleted at this point",
            runBlocking { sessionRepository().getSet(setId) },
        )

        // Retry: the row is restored and the user's edit is committed through the normal path,
        // persisting the intended value and retiring the entry exactly once.
        runBlocking { sessionRepository().saveSet(original) }
        vm.commitDuration(0, 0)
        awaitSetDuration(session.sessionId, setId, 45)
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
        assertEquals("45", bufferText(vm, 0, 0))
    }

    // ---- Test D. Finish/exit flushes the latest edit ----

    /**
     * A plain pending duration edit ("45", debounce still pending) with an immediate finish: the
     * finish flush must persist the LATEST typed value — the cancelled debounce can never drop
     * it — and nothing may remain pending afterwards.
     */
    @Test
    fun finishFlushesTheLatestPendingDurationEdit() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        vm.onDurationTextChange(0, 0, "45")
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetDuration(session.sessionId, setId, 45)
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    /**
     * An older in-flight stepper write versus a newer edit, resolved through FINISH: the flush
     * serializes behind the stepper on the write mutex, so the newer edit ("60") is committed
     * AFTER the stepper's older write (35) and a late stepper callback can never replace it —
     * the database ends on 60, the buffer on "60", and nothing remains pending.
     */
    @Test
    fun finishFlushesNewerEditEvenWhenAnOlderStepperWriteIsInFlight() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustDuration(0, 0, 5) // queued; captured base 30 → will save 35
        vm.onDurationTextChange(0, 0, "60") // newer edit while the stepper is suspended

        vm.unlockWriteMutexForTesting()
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetDuration(session.sessionId, setId, 60)
        assertEquals("60", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    /**
     * The safe-exit mirror: exiting with a pending duration edit ("45") flushes it before
     * navigation and the historical-edit identity/timestamps stay frozen on a completed
     * session's exit path is untouched — here on an in-progress session, exit must persist the
     * latest typed value and then run the navigation callback.
     */
    @Test
    fun exitFlushesTheLatestPendingDurationEdit() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        vm.onDurationTextChange(0, 0, "45")
        val exited = java.util.concurrent.atomic.AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        awaitCondition("Safe exit must complete after the flush") { exited.get() }

        awaitSetDuration(session.sessionId, setId, 45)
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    /**
     * The safe-exit mirror of [finishFlushesNewerEditEvenWhenAnOlderStepperWriteIsInFlight]:
     * the older in-flight stepper write completes first, then the exit flush commits the newer
     * edit ("60") before navigation — the late stepper callback cannot replace it.
     */
    @Test
    fun exitFlushesNewerEditEvenWhenAnOlderStepperWriteIsInFlight() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustDuration(0, 0, 5) // queued; captured base 30 → will save 35
        vm.onDurationTextChange(0, 0, "60") // newer edit while the stepper is suspended

        vm.unlockWriteMutexForTesting()
        val exited = java.util.concurrent.atomic.AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        awaitCondition("Safe exit must complete after the flush") { exited.get() }

        awaitSetDuration(session.sessionId, setId, 60)
        assertEquals("60", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun bufferText(vm: ActiveWorkoutViewModel, e: Int, s: Int): String =
        vm.state.value.exercises[e].sets[s].durationText

    private fun loadedViewModel(sessionId: String): ActiveWorkoutViewModel {
        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        vm.load(sessionId)
        awaitVmCondition(vm) { state ->
            !state.isLoading &&
                state.sessionId == sessionId &&
                state.exercises.isNotEmpty() &&
                state.exercises.all { it.sets.isNotEmpty() }
        }
        return vm
    }

    private fun awaitVmCondition(
        vm: ActiveWorkoutViewModel,
        timeoutMillis: Long = 30_000,
        condition: (ActiveWorkoutUiState) -> Boolean,
    ) {
        awaitCondition("ViewModel state condition never met", timeoutMillis) {
            condition(vm.state.value)
        }
    }

    private fun awaitCondition(
        message: String,
        timeoutMillis: Long = 30_000,
        condition: () -> Boolean,
    ) {
        var last: String? = null
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            last = "not yet"
            Thread.sleep(25)
        }
        throw AssertionError("$message ($last)")
    }

    private fun awaitBufferText(
        vm: ActiveWorkoutViewModel,
        e: Int,
        s: Int,
        expected: String,
        timeoutMillis: Long = 30_000,
    ) {
        awaitVmCondition(vm, timeoutMillis) {
            runCatching { it.exercises[e].sets[s].durationText == expected }.getOrDefault(false)
        }
    }

    /** Bounded wait for the pending duration map to drain (no arbitrary sleeps — the wait IS the race). */
    private fun awaitPendingDurationEmpty(
        vm: ActiveWorkoutViewModel,
        message: String = "Pending duration edits were never retired",
    ) {
        awaitCondition(message) { vm.pendingDurationSecondsForTesting().isEmpty() }
    }

    private fun awaitSetDuration(sessionId: String, setId: String, expectedSeconds: Int) {
        awaitCondition("Set $setId duration never reached $expectedSeconds") {
            runBlocking { sessionRepository().getSet(setId) }?.actualDurationSeconds == expectedSeconds
        }
    }

    /**
     * A DURATION-measurement session with one set whose stored actual duration is
     * [storedSeconds] — the seed every test in this class builds on.
     */
    private fun seededDurationSet(storedSeconds: Int): Pair<WorkoutSession, String> = runBlocking {
        val exercise = saveTimedExercise("T7DurStepper ${uid()}")
        val session = sessionRepository().startEmptyWorkout("T7DurStepper target ${uid()}", 1_000_000L)
        val e0 = sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(s0.copy(actualDurationSeconds = storedSeconds, isCompleted = true))
        val reloaded = sessionRepository().getSession(session.sessionId)!!
        reloaded to sessionRepository().getSets(e0.sessionExerciseId).first().setId
    }

    private fun saveTimedExercise(name: String): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.OTHER,
                equipment = null,
                exerciseType = LoadMode.EXTERNAL_WEIGHT.legacyExerciseTypeAlias,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.DURATION,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = null,
                defaultRepMax = null,
                defaultDurationMinSeconds = 30,
                defaultDurationMaxSeconds = 45,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }
}