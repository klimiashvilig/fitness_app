package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
 * ViewModel-level regression coverage for the Task 6 FINAL corrective pass defect 2 (stepper
 * writes versus newer text edits): [ActiveWorkoutViewModel.adjustWeight] performs suspending
 * repository work before its `onWritten` callback, and the editor stays interactive throughout —
 * so a NEW valid weight text edit can be entered while the stepper write is suspended. The
 * stepper may consume ONLY the pending edit identity that existed when the operation began; a
 * newer edit entered mid-flight must survive the stepper's completion (pending entry, buffer
 * text, and its eventual canonical commit), and a FAILED stepper write must never discard a
 * pending edit. Ordinary stepper behavior (no newer edit) is unchanged.
 *
 * The failure mode these tests pin down: the stepper's `onWritten` used to UNCONDITIONALLY
 * remove `pendingWeightKg[setId]` and overwrite the text buffer with the stepper's persisted
 * value — silently destroying a newer edit typed during the stepper's suspending repository
 * window (the set then ended up storing the stepper's value, not the user's newer typing).
 *
 * Determinism: same model as [Task6PendingWeightLifecycleTest] — the real ViewModel, the real
 * DataStore settings flow, and the harness database; the test holds [writeMutex] through the
 * existing `lockWriteMutexForTesting` seam so the stepper operation is fully QUEUED at a
 * controlled suspension point (never sampled with a sleep), and every release phase is observed
 * through bounded polls onto deterministic convergence points. The finish/exit flush serializes
 * behind the stepper on the SAME mutex, so the post-race ordering (stepper → flush/commit) is
 * deterministic without any timing assumption.
 */
@RunWith(AndroidJUnit4::class)
class Task6StepperRaceTest {

    private val vmRegistry = ManualViewModelRegistry()
    private val snackbarScopes = mutableListOf<CoroutineScope>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task6_stepper_race")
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

    // ---- A. Stepper write versus a newer text edit ----

    /**
     * Race with NO pending entry at stepper start: the stepper is queued on the write mutex, a
     * new valid edit ("80") is entered while it is suspended there, then both run — the stepper
     * persists its stepped value but must NOT retire the newer pending entry or overwrite the
     * newer text. The finish flush (serialized behind the stepper on the same mutex) then
     * commits the newer canonical value, so the database ends on the USER'S value, never the
     * stepper's.
     */
    @Test
    fun stepperWriteWithNoPendingAtStartSurvivesNewerTextEdit() {
        val exercise = saveExercise("T6Race E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        // The stepper is fully queued at its suspension point (the write mutex), and the newer
        // edit lands while it is suspended there — nothing can run until the test releases.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustWeight(0, 0, 2.5)
        vm.onWeightTextChange(0, 0, "80")
        assertEquals(
            "The newer edit's canonical value must be pending while the stepper is suspended",
            mapOf(setId to 80.0),
            vm.pendingWeightKgForTesting(),
        )
        assertEquals("80", bufferText(vm, 0, 0))

        // Release: the stepper resumes FIRST (it queued earliest), persists 102.5 kg, and its
        // onWritten must skip the newer entry (a fresh identity where the capture saw none).
        // The finish flush runs behind it and commits the newer value.
        vm.unlockWriteMutexForTesting()
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetWeight(session.sessionId, setId, 80.0)
        assertEquals(
            "The newer text must survive the stepper's completion", "80", bufferText(vm, 0, 0),
        )
        assertTrue(
            "The flush must leave nothing pending",
            vm.pendingWeightKgForTesting().isEmpty(),
        )
        assertNotNull(
            "The session must be completed",
            runBlocking { sessionRepository().getSession(session.sessionId) }!!.completedAt,
        )
    }

    /**
     * Race where the stepper DID consume a pending entry at start ("80", identity v1) but a
     * NEWER edit ("85", identity v2) replaces it while the stepper is suspended. The stepper's
     * completion must not retire v2 or rewrite the buffer — the finish flush then commits 85.
     */
    @Test
    fun stepperWriteCannotRetireNewerEditThatReplacedItsConsumedPendingEntry() {
        val exercise = saveExercise("T6Race E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onWeightTextChange(0, 0, "80") // pending identity v1 — the stepper will consume it
        vm.adjustWeight(0, 0, 2.5) // captures v1; cancels the "80" debounce job
        vm.onWeightTextChange(0, 0, "85") // NEWER identity v2 while the stepper is suspended
        assertEquals(
            "The newer edit must own the pending slot while the stepper is suspended",
            mapOf(setId to 85.0),
            vm.pendingWeightKgForTesting(),
        )

        vm.unlockWriteMutexForTesting()
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetWeight(session.sessionId, setId, 85.0)
        assertEquals("85", bufferText(vm, 0, 0))
        assertTrue(vm.pendingWeightKgForTesting().isEmpty())
    }

    // ---- B. Unit transition after the interleaving ----

    /**
     * The race from A, then a kg → lb → kg round trip AFTER the stepper write has landed (each
     * unit merge is observed on the VM state — the transition itself serializes behind the
     * stepper on the write mutex, so observing the new unit proves the stepper finished). The
     * newer edit must keep its EXACT canonical kilograms through both transitions, the display
     * text must be correct for each unit, and the database must end on the newer value — never
     * the stepper's 102.5 kg.
     */
    @Test
    fun newerEditSurvivesStepperRaceThroughKgLbKgRoundTrip() {
        val exercise = saveExercise("T6Race E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustWeight(0, 0, 2.5)
        vm.onWeightTextChange(0, 0, "80")
        // The kg → lb preference change queues behind the stepper on the same mutex (the
        // transition suspends before its state merge), so it can never interleave with the
        // stepper write itself.
        setWeightUnit(WeightUnit.LB)

        vm.unlockWriteMutexForTesting()

        // Observing the LB merge proves the stepper write has completed. Whether the "80"
        // debounce fired before or after the transition, the buffer must render the PENDING
        // canonical 80 kg in pounds ("176.37") — never the stepper's 102.5 kg ("225.97").
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitBufferText(vm, 0, 0, "176.37")

        // And back to kilograms: still the newer edit, exact canonical value intact.
        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }
        awaitBufferText(vm, 0, 0, "80")

        // The finish flush writes the newer value through: the database ends on 80 kg, never
        // the stepper's 102.5 (no stale stepper value resurrected anywhere).
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }
        awaitSetWeight(session.sessionId, setId, 80.0)
        assertEquals("80", bufferText(vm, 0, 0))
        assertTrue(vm.pendingWeightKgForTesting().isEmpty())
    }

    // ---- C. No newer edit: ordinary stepper behavior is unchanged ----

    /**
     * The stepper consumes the pending edit it started with and NOTHING newer arrives: the
     * stepped value persists, the consumed pending entry is retired, the buffer is re-rendered
     * from the persisted value, and later unit transitions and the finish flush never restore
     * the older absorbed text.
     */
    @Test
    fun stepperWithoutNewerEditKeepsOrdinaryBehavior() {
        val exercise = saveExercise("T6Race E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onWeightTextChange(0, 0, "80") // pending identity v1
        vm.adjustWeight(0, 0, 2.5) // consumes v1; the "80" debounce job is cancelled here
        vm.unlockWriteMutexForTesting()

        // Ordinary stepper behavior: the stored base (100 kg) is stepped to 102.5, the consumed
        // pending entry is retired after the successful write, and the buffer re-renders from
        // the persisted value. The debounce job was cancelled by the stepper, so 102.5 is the
        // stable converged value — no other writer exists in this test.
        awaitSetWeight(session.sessionId, setId, 102.5)
        awaitPendingEmpty(vm, "The stepper must retire the pending edit it consumed")
        awaitBufferText(vm, 0, 0, "102.5")

        // Unit transitions re-render from the STORED stepper value; nothing older is restored.
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitBufferText(vm, 0, 0, "225.97") // 102.5 kg in pounds
        assertSetWeightUnchanged(session.sessionId, setId, 102.5)

        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }
        awaitBufferText(vm, 0, 0, "102.5")

        // Finish/exit flush must not resurrect the older absorbed text (80).
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }
        assertSetWeightUnchanged(session.sessionId, setId, 102.5)
        awaitPendingEmpty(vm, "The finish flush must leave nothing pending")
    }

    // ---- D. Failed stepper write ----

    /**
     * The stepper's repository read fails mid-flight (the row is deleted while the operation is
     * queued on the write mutex, so its `getSet` returns null and the write throws before
     * `onWritten`). The user's pending edit and buffer must be untouched, and a retry (an IME
     * commit once the row exists again) persists the intended value.
     */
    @Test
    fun failedStepperWriteKeepsPendingEditAndAllowsRetry() {
        val exercise = saveExercise("T6Race E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId
        val messages = ConcurrentLinkedQueue<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        snackbarScopes += scope
        scope.launch { vm.snackbarMessages.collect { messages.add(it) } }

        val original = runBlocking { sessionRepository().getSet(setId) }!!

        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustWeight(0, 0, 2.5) // queued; captures "no pending entry"
        vm.onWeightTextChange(0, 0, "80") // newer edit while the stepper is suspended
        // Fail the stepper's read-modify-write: its row disappears before it resumes.
        runBlocking { sessionRepository().deleteSet(setId) }
        vm.unlockWriteMutexForTesting()

        // The failed write surfaces its error (proving the stepper operation actually resumed
        // and failed at its repository step) — `onWritten` never runs.
        val deadline = System.currentTimeMillis() + 30_000
        while (messages.none { it.contains("Could not save weight") } &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(25)
        }
        assertTrue(
            "The stepper failure must surface a save error",
            messages.any { it.contains("Could not save weight") },
        )

        // The user's pending edit and buffer are intact; nothing was discarded by the failure.
        assertEquals(
            "A failed stepper write must not discard the pending edit",
            mapOf(setId to 80.0),
            vm.pendingWeightKgForTesting(),
        )
        assertEquals("80", bufferText(vm, 0, 0))
        assertNull(
            "The row must still be deleted at this point",
            runBlocking { sessionRepository().getSet(setId) },
        )

        // Retry: the row is restored and the user's edit is committed through the normal path,
        // persisting the intended canonical value and retiring the entry exactly once.
        runBlocking { sessionRepository().saveSet(original) }
        vm.commitWeight(0, 0)
        awaitSetWeight(session.sessionId, setId, 80.0)
        assertTrue(vm.pendingWeightKgForTesting().isEmpty())
        assertEquals("80", bufferText(vm, 0, 0))
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun bufferText(vm: ActiveWorkoutViewModel, e: Int, s: Int): String =
        vm.state.value.exercises[e].sets[s].weightText

    private fun setWeightUnit(unit: WeightUnit) {
        runBlocking { settingsRepository().setWeightUnit(unit) }
    }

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
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last: ActiveWorkoutUiState? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.state.value
            if (condition(last)) return
            Thread.sleep(25)
        }
        throw AssertionError("ViewModel state condition never met (last: $last)")
    }

    private fun awaitBufferText(
        vm: ActiveWorkoutViewModel,
        e: Int,
        s: Int,
        expected: String,
        timeoutMillis: Long = 30_000,
    ) {
        awaitVmCondition(vm, timeoutMillis) {
            runCatching { it.exercises[e].sets[s].weightText == expected }.getOrDefault(false)
        }
    }

    /** Bounded wait for the pending map to drain (no arbitrary sleeps — the wait IS the race). */
    private fun awaitPendingEmpty(vm: ActiveWorkoutViewModel, message: String) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Map<String, Double>? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.pendingWeightKgForTesting()
            if (last.isEmpty()) return
            Thread.sleep(25)
        }
        throw AssertionError("$message (last: $last)")
    }

    private fun awaitSetWeight(sessionId: String, setId: String, expectedKg: Double) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Double? = null
        while (System.currentTimeMillis() < deadline) {
            last = runBlocking { sessionRepository().getSet(setId) }?.weightKg
            if (last != null && Math.abs(last - expectedKg) < 1e-9) return
            Thread.sleep(25)
        }
        throw AssertionError("Set $setId weight never reached $expectedKg (last: $last)")
    }

    private fun assertSetWeightUnchanged(sessionId: String, setId: String, expectedKg: Double) {
        val stored = runBlocking { sessionRepository().getSet(setId) }
        assertNotNull(stored)
        assertEquals(expectedKg, stored!!.weightKg!!, 0.0)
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

    private fun seedSessionWithOneSet(exerciseId: String, weightKg: Double?): WorkoutSession =
        runBlocking {
            val session = sessionRepository().startEmptyWorkout("T6Race target ${uid()}", 1_000_000L)
            val e0 = sessionRepository().addExercise(session.sessionId, exerciseId)
            val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
            sessionRepository().saveSet(s0.copy(weightKg = weightKg, actualReps = 5, isCompleted = true))
            sessionRepository().getSession(session.sessionId)!!
        }
}