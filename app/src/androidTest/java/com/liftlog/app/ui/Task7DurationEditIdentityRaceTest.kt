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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level regression coverage for the Task 7 FOLLOW-UP corrective pass: the duration
 * stepper's stale-callback guard must detect NEWER INVALID and EMPTY text edits, not just newer
 * VALID ones.
 *
 * The original guard compared the per-set VALID pending-entry identity ([pendingDurationSeconds]
 * presence), but an empty or invalid text edit REMOVES that entry — so the stepper's callback
 * read "entry absent" as "no newer edit arrived" and overwrote the user's newer (invalid or
 * empty) buffer with its saved value. The fix tracks a per-set TEXT-EDIT identity that advances
 * on EVERY duration text change — valid, invalid, or empty alike — and the stepper only
 * re-renders its buffer when that identity is still exactly what it captured at operation start.
 *
 * Determinism: same model as [Task7DurationStepperRaceTest] — the real ViewModel and the harness
 * database; the test holds the write mutex through the existing `lockWriteMutexForTesting` seam
 * so the stepper operation is fully QUEUED at a controlled suspension point (never sampled with
 * a sleep), and every release phase is observed through bounded polls onto deterministic
 * convergence points. The newer edit's own debounced commit is used as the post-stepper barrier:
 * it serializes behind the stepper on the SAME write mutex, so once its one-shot snackbar event
 * has been delivered, the stepper's `onWritten` has already executed and the buffer can be
 * asserted without any timing assumption. The snackbar EVENT is the barrier signal rather than
 * the inline [com.liftlog.app.ui.workout.WorkoutSetUi.inputError] mark, because any later
 * autosave reload re-keys the set rows and resets the inline mark while the event stream
 * faithfully records that the invalid commit ran.
 */
@RunWith(AndroidJUnit4::class)
class Task7DurationEditIdentityRaceTest {

    private val vmRegistry = ManualViewModelRegistry()
    private val snackbarScopes = mutableListOf<CoroutineScope>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task7_duration_edit_identity")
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

    // ---- Test A. A newer INVALID edit survives the stepper callback ----

    /**
     * Stored 30 s, the user types 45 s, the stepper is queued on the write mutex, and the text
     * is then replaced with INVALID input ("4x") while the write is suspended. The pre-fix
     * guard saw the pending valid entry removed by "4x" and read it as "no newer edit",
     * overwriting "4x" with the stepper's saved value. With the text-edit-identity guard the
     * invalid buffer survives verbatim; the invalid-buffer validation gate still blocks finish
     * and exit; and correcting the input lets the normal finish flush succeed.
     */
    @Test
    fun newerInvalidEditSurvivesStepperCallbackAndStillGatesFinishAndExit() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)
        val messages = ConcurrentLinkedQueue<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        snackbarScopes += scope
        scope.launch { vm.snackbarMessages.collect { messages.add(it) } }

        // Phase 1 — the stepper consumes the valid typed base 45 (its write will save 50).
        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45")
        assertEquals(mapOf(setId to 45), vm.pendingDurationSecondsForTesting())
        vm.adjustDuration(0, 0, 5)
        // Phase 2 — a NEWER, INVALID edit replaces the text while the stepper is suspended.
        vm.onDurationTextChange(0, 0, "4x")
        assertTrue(
            "Invalid text must not create a pending duration edit",
            vm.pendingDurationSecondsForTesting().isEmpty(),
        )
        vm.unlockWriteMutexForTesting()

        // The stepper's own write succeeds (its captured base 45 → 50 in the database)...
        awaitSetDuration(session.sessionId, setId, 50)
        // ...and the newer edit's debounced commit then runs BEHIND the stepper on the same
        // mutex — once it has surfaced its invalid-text error, the stepper callback has
        // certainly run, so the buffer assertion below is deterministic.
        awaitInvalidDurationCommitted(messages)

        // The invalid buffer SURVIVES the stepper callback — never replaced by the saved 50.
        assertEquals(
            "The stepper callback must not overwrite a newer invalid edit",
            "4x",
            bufferText(vm, 0, 0),
        )

        // The invalid buffer still blocks finish and exit with the existing gate.
        vm.finish()
        awaitCondition("Finish must surface the blocked-finish message") {
            messages.any { it.contains("before finishing") }
        }
        assertFalse(
            "Finish must be blocked while the buffer is invalid",
            vm.state.value.showSummary,
        )
        val exited = AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        awaitCondition("Exit must surface the blocked-exit message") {
            messages.any { it.contains("before leaving") }
        }
        assertFalse(
            "Exit must be blocked while the buffer is invalid",
            exited.get(),
        )
        assertNull(
            "The session must NOT be completed while the gate blocks",
            runBlocking { sessionRepository().getSession(session.sessionId) }!!.completedAt,
        )

        // Correcting the input lets the normal flow succeed: finish flushes the corrected 40.
        vm.onDurationTextChange(0, 0, "40")
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }
        awaitSetDuration(session.sessionId, setId, 40)
        assertEquals("40", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
        assertNotNull(
            "The session must be completed after the corrected finish",
            runBlocking { sessionRepository().getSession(session.sessionId) }!!.completedAt,
        )
    }

    /**
     * The exit mirror of [newerInvalidEditSurvivesStepperCallbackAndStillGatesFinishAndExit]:
     * the newer invalid buffer survives the stepper callback, blocks the safe exit, and
     * CLEARING it lets the exit flush complete — the cleared field flushes `null`.
     */
    @Test
    fun clearingNewerInvalidEditLetsExitFlushComplete() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)
        val messages = ConcurrentLinkedQueue<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        snackbarScopes += scope
        scope.launch { vm.snackbarMessages.collect { messages.add(it) } }

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45")
        vm.adjustDuration(0, 0, 5)
        vm.onDurationTextChange(0, 0, "4x") // newer invalid edit while suspended
        vm.unlockWriteMutexForTesting()

        awaitSetDuration(session.sessionId, setId, 50)
        awaitInvalidDurationCommitted(messages)
        assertEquals("4x", bufferText(vm, 0, 0))

        // Exit is blocked by the invalid buffer (the gate marks synchronously before any
        // flush is launched).
        val exited = AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        assertFalse(
            "Exit must be blocked while the buffer is invalid",
            exited.get() || vm.state.value.isExiting,
        )

        // Clearing the buffer is the explicit discard: the exit now flushes and navigates,
        // and the cleared duration is stored as null.
        vm.onDurationTextChange(0, 0, "")
        vm.requestExit { exited.set(true) }
        awaitCondition("Safe exit must complete after the flush") { exited.get() }
        awaitSetDuration(session.sessionId, setId, null)
        assertEquals("", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    // ---- Test B. A newer EMPTY edit survives the stepper callback ----

    /**
     * Stored 30 s, the stepper is queued, and the user CLEARS the duration text while the
     * write is suspended (the pre-fix guard: no pending entry at callback time read as "no
     * newer edit" and the empty buffer was replaced with the stepper's saved value). The
     * empty buffer survives, and the finish flush stores `null` — the intentional clear is
     * never resurrected.
     */
    @Test
    fun newerEmptyEditSurvivesStepperCallbackAndFlushesAsNull() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.onDurationTextChange(0, 0, "45") // pending valid edit the stepper consumes
        vm.adjustDuration(0, 0, 5)
        vm.onDurationTextChange(0, 0, "") // NEWER empty edit while the stepper is suspended
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
        vm.unlockWriteMutexForTesting()

        // The stepper's own write succeeds (45 → 50)...
        awaitSetDuration(session.sessionId, setId, 50)
        // ...then the empty buffer's debounced commit runs behind it and clears the field to
        // null — once that has happened the stepper callback has certainly run.
        awaitSetDuration(session.sessionId, setId, null)

        assertEquals(
            "The stepper callback must not overwrite a newer empty edit",
            "",
            bufferText(vm, 0, 0),
        )

        vm.finish()
        awaitVmCondition(vm) { it.showSummary }
        awaitSetDuration(session.sessionId, setId, null)
        assertEquals("", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
        assertNotNull(
            "The session must be completed",
            runBlocking { sessionRepository().getSession(session.sessionId) }!!.completedAt,
        )
    }

    // ---- Test C. No valid pending entry at stepper start ----

    /**
     * The stepper starts with NO valid pending duration entry (untouched stored buffer) and a
     * NEWER invalid edit arrives while it is suspended. The guard must not depend on a valid
     * entry existing at operation start: the newer invalid text survives the callback, and the
     * stepper's own result (stored 30 → 35) is what the database holds.
     */
    @Test
    fun newerInvalidEditSurvivesWhenNoPendingEntryExistedAtStepperStart() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)
        val messages = ConcurrentLinkedQueue<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        snackbarScopes += scope
        scope.launch { vm.snackbarMessages.collect { messages.add(it) } }

        assertTrue(vm.lockWriteMutexForTesting())
        assertTrue(
            "No pending duration edit may exist at stepper start",
            vm.pendingDurationSecondsForTesting().isEmpty(),
        )
        vm.adjustDuration(0, 0, 5) // queued; captured identity + stored base 30
        vm.onDurationTextChange(0, 0, "7x") // NEWER invalid edit while suspended
        vm.unlockWriteMutexForTesting()

        // The stepper persists its own result (35)...
        awaitSetDuration(session.sessionId, setId, 35)
        // ...and the newer edit's invalid commit is the post-stepper barrier.
        awaitInvalidDurationCommitted(messages)

        assertEquals(
            "The stepper callback must not overwrite a newer invalid edit " +
                "when no pending entry existed at its start",
            "7x",
            bufferText(vm, 0, 0),
        )
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())

        // The invalid buffer still gates the exit until it is corrected.
        val exited = AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        awaitCondition("Exit must surface the blocked-exit message") {
            messages.any { it.contains("before leaving") }
        }
        assertFalse(
            "Exit must be blocked while the buffer is invalid",
            exited.get(),
        )
        vm.onDurationTextChange(0, 0, "35")
        vm.requestExit { exited.set(true) }
        awaitCondition("Safe exit must complete after the flush") { exited.get() }
        awaitSetDuration(session.sessionId, setId, 35)
    }

    /**
     * The empty-buffer mirror of
     * [newerInvalidEditSurvivesWhenNoPendingEntryExistedAtStepperStart]: with no valid pending
     * entry at stepper start, a newer empty edit (the buffer being CLEARED) survives the
     * callback and the exit flush stores `null`.
     */
    @Test
    fun newerEmptyEditSurvivesWhenNoPendingEntryExistedAtStepperStart() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        assertTrue(vm.lockWriteMutexForTesting())
        vm.adjustDuration(0, 0, 5) // queued; no pending entry, captured stored base 30
        vm.onDurationTextChange(0, 0, "") // NEWER empty edit while suspended
        vm.unlockWriteMutexForTesting()

        // The stepper persists 35, then the empty buffer's commit clears it to null behind
        // the stepper on the same mutex — the post-stepper convergence point.
        awaitSetDuration(session.sessionId, setId, 35)
        awaitSetDuration(session.sessionId, setId, null)

        assertEquals(
            "The stepper callback must not overwrite a newer empty edit " +
                "when no pending entry existed at its start",
            "",
            bufferText(vm, 0, 0),
        )

        val exited = AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        awaitCondition("Safe exit must complete after the flush") { exited.get() }
        awaitSetDuration(session.sessionId, setId, null)
        assertEquals("", bufferText(vm, 0, 0))
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun bufferText(vm: ActiveWorkoutViewModel, e: Int, s: Int): String =
        vm.state.value.exercises[e].sets[s].durationText

    /**
     * The post-stepper barrier: the newer INVALID edit's own debounced commit serializes
     * behind the stepper on the write mutex, and its invalid-text error travels as a one-shot
     * snackbar event — a signal no later autosave reload can erase (the inline mark on the
     * buffer is re-keyed away by every reload's state merge).
     */
    private fun awaitInvalidDurationCommitted(messages: ConcurrentLinkedQueue<String>) {
        awaitCondition("The newer invalid edit's commit must surface its error") {
            messages.any { it.contains("Duration must be") }
        }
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
        awaitCondition("ViewModel state condition never met", timeoutMillis) {
            condition(vm.state.value)
        }
    }

    private fun awaitCondition(
        message: String,
        timeoutMillis: Long = 30_000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        throw AssertionError(message)
    }

    private fun awaitSetDuration(
        sessionId: String,
        setId: String,
        expectedSeconds: Int?,
    ) {
        awaitCondition("Set $setId duration never reached $expectedSeconds") {
            runBlocking { sessionRepository().getSet(setId) }?.actualDurationSeconds == expectedSeconds
        }
    }

    /**
     * A DURATION-measurement session with one set whose stored actual duration is
     * [storedSeconds] — the seed every test in this class builds on.
     */
    private fun seededDurationSet(storedSeconds: Int): Pair<WorkoutSession, String> = runBlocking {
        val exercise = saveTimedExercise("T7DurEditId ${uid()}")
        val session = sessionRepository().startEmptyWorkout("T7DurEditId target ${uid()}", 1_000_000L)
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