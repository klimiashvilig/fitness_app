package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.DebugTestHostActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutScreen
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI regression coverage for the Task 5 corrective FOLLOW-UP
 * (prevent edits during the exit flush — Task 5 scope only, no scope expansion).
 *
 * The race: `requestExit()` cancels the pending debounce jobs and starts an asynchronous
 * flush, but the editor stayed fully editable while that flush ran. An edit accepted during
 * the flush would schedule a NEW debounce job AFTER the cancellation — and navigation clears
 * the ViewModel, cancelling that job too, silently losing the edit. The fix locks the editor
 * read-only while `isExiting` is true: the screen disables every input/mutation control, and
 * every ViewModel input/mutation callback (plus `finish()`) is rejected as the second line of
 * defense for callbacks already queued or invoked elsewhere. A failed flush restores
 * editability with every buffer intact, so the user can correct or retry.
 *
 * Determinism: the in-flight state is held open with the ViewModel's test-only write-mutex
 * seam (`lockWriteMutexForTesting`), so the flush suspends on the mutex instead of racing the
 * real flush — no test relies on arbitrary sleeps to create the race. The ViewModel-callback
 * half of this coverage (no UI involved) lives in `Task5ExitLockViewModelTest`.
 *
 * Host note: both tests inject their own ViewModel (the only way to hold the mutex seam), so
 * they compose [ActiveWorkoutScreen] over the rule's [DebugTestHostActivity] with `setContent`
 * — a debug-build-only activity that never sets content itself ([MainActivity] does, and the
 * rule cannot compose over an activity that already has content) and runs in the app's process
 * (the project deliberately has no `ui-test-manifest` dependency — Task 3 record). The real
 * History navigation into the completed-session editor is covered by `Task5CorrectiveUiTest`.
 *
 * Covered here:
 * - while an exit flush is in flight, every workout text field and mutation control is
 *   disabled, input attempts change nothing, the exit routes (Back) stay active, and the
 *   flush-protected data is untouched (test 1, an in-progress session);
 * - a failed flush restores editability with every entered value preserved, the exit routes
 *   stay reachable, and a successful retry persists the corrected value and exits normally
 *   (test 3, a completed session; the failure is latched on the ViewModel's `isExiting`
 *   transition — the deterministic latch this suite has always used, independent of snackbar
 *   presentation, which `Task5SnackbarUiTest` now covers directly after the KI-11 fix).
 *
 * The exit gate itself (validation, flush, frozen-identity boundary, every route) is covered
 * by `Task5CorrectiveUiTest`; the pure validation rules by `ui/workout/ExitValidationTest`.
 */
@RunWith(AndroidJUnit4::class)
class Task5ExitLockUiTest {

    private val vmRegistry = ManualViewModelRegistry()

    /** Cancels any manually created ViewModel's scope while the harness DB still exists. */
    @After
    fun releaseManuallyCreatedViewModels() {
        vmRegistry.releaseAll()
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<DebugTestHostActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_task5_exit_lock")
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

    // ---- 1. The editor is locked read-only while the exit flush is in flight ----

    @Test
    fun editorIsLockedAndImmutableWhileExitFlushIsInFlight() {
        val exercise = saveExercise("T5Lock Active ${uid()}")
        val session = seedActiveSession(exercise.exerciseId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        val exited = AtomicBoolean(false)
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = session.sessionId,
                onBack = { exited.set(true) },
                viewModel = vm,
            )
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
        val weightBefore = composeRule.fieldText("weight_field_0_0")
        // The reps field is a read-only dropdown now — its current value is read from the
        // ViewModel buffer instead of the field's editable text.
        val repsBefore = vm.state.value.exercises[0].sets[0].repsText

        // Hold the write mutex, then request the exit: the flush suspends on the mutex instead
        // of racing — `isExiting` is set synchronously and the editor is observably locked.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.requestExit { exited.set(true) }
        assertFalse("Navigation must not run while the flush is in flight", exited.get())
        assertTrue(vm.state.value.isExiting)

        // Every text field and mutation control is disabled (first line of defense).
        composeRule.onNodeWithTag("weight_field_0_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("reps_field_0_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("weight_unit_0_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("set_details_0_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("exercise_add_set_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("exercise_notes_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("exercise_remove_0").assertIsNotEnabled()
        // View state is not a mutation: collapse/expand and the exit routes stay active.
        composeRule.onNodeWithTag("exercise_toggle_0").assertIsEnabled()
        composeRule.onNodeWithContentDescription("Back").assertIsEnabled()

        // Input attempts during the locked flush change nothing. A disabled control may
        // reject the gesture outright (the catch swallows that) — the buffer/DB assertions
        // below are the real proof that no data changed.
        try {
            composeRule.onNodeWithTag("weight_field_0_0").performTextInput("999")
        } catch (_: Throwable) {
        }
        try {
            composeRule.onNodeWithTag("weight_unit_0_0").performClick()
        } catch (_: Throwable) {
        }
        try {
            composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        } catch (_: Throwable) {
        }
        assertEquals(weightBefore, composeRule.fieldText("weight_field_0_0"))

        // The buffers themselves are untouched (the callbacks were rejected before any state
        // change or scheduling).
        val lockedState = vm.state.value
        assertEquals(weightBefore, lockedState.exercises[0].sets[0].weightText)
        assertEquals(repsBefore, lockedState.exercises[0].sets[0].repsText)
        assertEquals(1, lockedState.exercises.size)
        assertEquals(1, lockedState.exercises[0].sets.size)

        // Bottom-of-list controls: scroll (the list itself stays scrollable), then assert.
        composeRule.scrollWorkoutListUntilVisible("exercise_add_warmup_0", "workout_list")
        composeRule.onNodeWithTag("exercise_add_warmup_0").assertIsNotEnabled()
        // The adjust icon — the entry point to the set-count / target / no-weights controls —
        // is a mutation control too: locked while the editor is read-only.
        composeRule.onNodeWithTag("exercise_adjust_0").assertIsNotEnabled()
        composeRule.scrollWorkoutListUntilVisible("add_exercise_button", "workout_list")
        composeRule.onNodeWithTag("add_exercise_button").assertIsNotEnabled()
        composeRule.scrollWorkoutListUntilVisible("finish_workout", "workout_list")
        composeRule.onNodeWithTag("finish_workout").assertIsNotEnabled()
        composeRule.onNodeWithTag("session_notes").assertIsNotEnabled()

        // The stored data is untouched so far.
        val duringLock = singleSet(session.sessionId)
        assertEquals(70.0, duringLock.weightKg!!, 0.0)
        assertEquals(5, duringLock.actualReps)
        // The seeded set (weight + reps) is derived as logged; nothing was written yet.
        assertTrue(duringLock.isCompleted)

        // Release the mutex: the suspended flush completes and the exit runs.
        vm.unlockWriteMutexForTesting()
        awaitExitFlag(exited)

        // The flush wrote nothing (buffers were unchanged) and nothing escaped the lock: a
        // bounded observation window proves no late write lands — the session is still in
        // progress and the set is untouched.
        observeNoWrites {
            val after = singleSet(session.sessionId)
            assertEquals(70.0, after.weightKg!!, 0.0)
            assertEquals(5, after.actualReps)
            // Derived as logged from the seeded weight + reps; the exit wrote nothing.
            assertTrue(after.isCompleted)
            assertFalse(after.isWarmup)
            val stored = runBlocking { sessionRepository().getSession(session.sessionId) }!!
            assertNull("The exit must never complete the session", stored.completedAt)
            assertEquals(1_000_000L, stored.startedAt)
            assertEquals(1, runBlocking {
                sessionRepository().getSessionExercises(session.sessionId)
            }.size)
        }
    }

    // ---- 3. A failed flush restores editability; the retry persists the correction ----

    @Test
    fun failedFlushRestoresEditabilityAndRetryPersistsTheCorrectedValue() {
        val exercise = saveExercise("T5Lock Retry ${uid()}")
        val session = seedCompletedSession(exercise.exerciseId)
        val set = singleSet(session.sessionId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        val exited = AtomicBoolean(false)
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = session.sessionId,
                onBack = { exited.set(true) },
                viewModel = vm,
            )
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)

        // Simulate a storage-level failure: the row the flush re-reads is gone, so the write
        // cannot succeed (the established Task 5 corrective failure injection).
        runBlocking { sessionRepository().deleteSet(set.setId) }

        // A valid pending edit, entered through the UI while the editor is still unlocked.
        composeRule.setFieldText("weight_field_0_0", "88")

        // Hold the write mutex, then take the real Done route: the flush suspends on the
        // mutex instead of racing, so the in-flight locked state is observable deterministically.
        acquireWriteMutex(vm)
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()
        assertFalse("Navigation must not run while the flush is in flight", exited.get())
        assertTrue(vm.state.value.isExiting)
        composeRule.onNodeWithTag("weight_field_0_0").assertIsNotEnabled()
        composeRule.onNodeWithTag("exercise_add_set_0").assertIsNotEnabled()

        // Release the mutex: the suspended flush fails on the vanished row and must restore
        // editability — `isExiting` flips back to false, the deterministic failure latch.
        vm.unlockWriteMutexForTesting()
        composeRule.awaitCondition { !vm.state.value.isExiting }

        // Every entered value is preserved and the editor accepts input again; nothing
        // navigated and nothing was written.
        assertFalse("Navigation must not run after a failed flush", exited.get())
        assertEquals("88", composeRule.fieldText("weight_field_0_0"))
        assertEquals("88", vm.state.value.exercises[0].sets[0].weightText)
        composeRule.onNodeWithTag("weight_field_0_0").assertIsEnabled()
        composeRule.onNodeWithTag("reps_field_0_0").assertIsEnabled()
        composeRule.onNodeWithTag("exercise_add_set_0").assertIsEnabled()
        assertNull("The failed flush must write nothing", runBlocking { sessionRepository().getSet(set.setId) })
        val stored = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals(session.startedAt, stored.startedAt)
        assertEquals(session.completedAt, stored.completedAt)

        // KI-11 (Task 5): the failed flush surfaced its error as a buffered one-shot snackbar
        // ("Set <id> no longer exists in this workout" — the debounced "88" commit re-read the
        // vanished row and returned silently, so this is the only error snackbar). A snackbar
        // that is on screen intercepts the test harness's click dispatch (the established Task
        // 4/5 finding), so the retry waits for it to present and then dismiss before clicking.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("no longer exists in this workout", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("no longer exists in this workout", substring = true))
                .fetchSemanticsNodes().isEmpty()
        }

        // Repair the storage and retry: the corrected value is what gets persisted, and the
        // second exit succeeds (the exit route fires only after a successful flush).
        runBlocking { sessionRepository().saveSet(set) }
        composeRule.setFieldText("weight_field_0_0", "91")
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()
        awaitExitFlag(exited)

        val after = runBlocking { sessionRepository().getSet(set.setId) }!!
        assertEquals(91.0, after.weightKg!!, 0.0)
        assertEquals(5, after.actualReps)
        assertTrue(after.isCompleted)
        assertEquals(set.setId, after.setId)
        val finished = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals(session.startedAt, finished.startedAt)
        assertEquals(session.completedAt, finished.completedAt)
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** The current text of an input field, verified through its editable-text semantics. */
    private fun ComposeTestRule.fieldText(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text

    /**
     * Scrolls the workout list until [tag] is displayed; [swipes] retries tolerate the
     * transient node-less window a debounced autosave reload can create (the established
     * Task 5 UI-test pattern).
     */
    private fun ComposeTestRule.scrollWorkoutListUntilVisible(tag: String, containerTag: String) {
        var lastError: Throwable? = null
        repeat(6) {
            runCatching { scrollUntilVisible(tag, containerTag) }
                .onSuccess { return }
                .onFailure { lastError = it }
            waitForIdle()
        }
        throw lastError ?: AssertionError("Could not scroll to '$tag' in '$containerTag'")
    }

    /**
     * Acquires the VM's test-only write-mutex seam, retrying past an in-flight debounced
     * commit (a ms-scale database write) so the acquisition itself is deterministic.
     */
    private fun acquireWriteMutex(vm: ActiveWorkoutViewModel, timeoutMillis: Long = 10_000) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (vm.lockWriteMutexForTesting()) return
            Thread.sleep(25)
        }
        throw AssertionError("The write mutex was never free within ${timeoutMillis} ms")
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
     * milliseconds of the mutex release (the queued coroutines run as soon as it frees), so
     * watching the database for [windowMillis] proves none lands. The window bounds how long
     * the test WATCHES for deviations — it never creates the race.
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

    /** One exercise + one populated set, left IN PROGRESS (test 1's fixture). */
    private fun seedActiveSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5Lock target ${uid()}", 1_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 70.0, actualReps = 5))
        sessionRepository().getSession(session.sessionId)!!
    }

    /** One exercise + one completed, populated set (test 3's fixture). */
    private fun seedCompletedSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5Lock target ${uid()}", 4_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(
            set.copy(weightKg = 70.0, actualReps = 5, isCompleted = true),
        )
        sessionRepository().completeSession(session.sessionId, 4_300_000L)
        sessionRepository().getSession(session.sessionId)!!
    }

    /** The single set of a one-exercise fixture session. */
    private fun singleSet(sessionId: String) = runBlocking {
        val sessionExercise = sessionRepository().getSessionExercises(sessionId).single()
        sessionRepository().getSets(sessionExercise.sessionExerciseId).single()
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