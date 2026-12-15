package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI regression coverage for the Task 5 FINAL-POLISH issue 2 — the KI-11 snackbar fix.
 * The old design kept one-shot text in state (`message`/`saveErrorMessage`) and the screen
 * consumed it inside a `LaunchedEffect` keyed on it; the consume re-keyed the effect and
 * CANCELLED the suspended `showSnackbar` (material3 removes the snackbar when its caller is
 * cancelled), so save errors, the blocked-exit message, and confirmations were effectively
 * invisible. The fix routes those messages through a buffered one-shot event stream
 * ([ActiveWorkoutViewModel.snackbarMessages]) collected once by the screen, so an event arriving
 * while another snackbar is on screen is queued — never lost and never cancelling the one being
 * shown.
 *
 * These tests verify ACTUAL snackbar presentation (the text node is composed and displayed), not
 * merely event emission. Determinism: failures are injected at the storage boundary (the stored
 * set row is deleted, so the mutation's re-read fails) — the established Task 5 failure injection
 * — and every wait is a bounded deadline poll (`awaitText`, `awaitCondition`). No arbitrary
 * sleeps; no test passes by only inspecting a queue.
 *
 * Host note: every test injects its own ViewModel and composes [ActiveWorkoutScreen] over the
 * rule's [DebugTestHostActivity] — the established Task 5 pattern.
 *
 * Covered here:
 * - a save-error snackbar is presented and survives past the ~1-frame cancellation window;
 * - the blocked-exit message is presented while the user stays in the editor, and the inline
 *   validation error stays visible independently of snackbar delivery (persistent UI state);
 * - the prefill confirmation is presented;
 * - two consecutive events are both presented in order — the first is NOT cancelled by the
 *   second arriving mid-display (the exact KI-11 regression).
 *
 * The existing exit-flush failure/retry behavior is covered by `Task5ExitLockUiTest` (unchanged);
 * the ViewModel callback guards by `Task5ExitLockViewModelTest`.
 */
@RunWith(AndroidJUnit4::class)
class Task5SnackbarUiTest {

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
            harness = TestDatabaseHarness.forContext("ui_task5_snackbar")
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

    // ---- 1. A save-error snackbar is presented and survives the cancellation window ----

    @Test
    fun saveErrorSnackbarIsPresentedAndSurvivesCancellationWindow() {
        val exercise = saveExercise("T5Snack Save ${uid()}")
        val session = seedActiveSession(exercise.exerciseId)
        val set = singleSet(session.sessionId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = session.sessionId,
                onBack = { },
                viewModel = vm,
            )
        }
        awaitEditorLoaded()

        // Storage-level failure injection (the established Task 5 pattern): the row the mutation
        // re-reads is gone, so the write cannot succeed and the error message must reach screen.
        runBlocking { sessionRepository().deleteSet(set.setId) }

        // A mutation whose stored row vanished fails at the repository boundary: the
        // per-set unit switch re-reads the row and emits its error.
        vm.onSetWeightUnitSelected(0, 0, com.liftlog.app.domain.model.WeightUnit.LB)
        val message = "Could not save the unit: Set no longer exists"
        composeRule.awaitText(message)
        composeRule.waitForIdle()
        // Presented — and still there after the frame loop settled, i.e. NOT removed within ~1
        // frame the way the old consume-then-show pattern cancelled the suspended showSnackbar.
        composeRule.onNodeWithText(message).assertIsDisplayed()

        // The snackbar runs its full presentation cycle (dismisses on its own) rather than being
        // cancelled, and the failed mutation left the editor and the session untouched.
        composeRule.awaitCondition { !composeRule.textPresent(message) }
        assertFalse(vm.state.value.isExiting)
        assertEquals(1, vm.state.value.exercises.size)
        assertEquals(1, vm.state.value.exercises[0].sets.size)
        val stored = runBlocking { sessionRepository().getSession(session.sessionId)!! }
        assertNull("The failed save must never complete the session", stored.completedAt)
    }

    // ---- 2. The blocked-exit message is presented; inline validation stays independent ----

    @Test
    fun blockedExitMessageIsPresentedWhileUserRemainsInEditor() {
        val exercise = saveExercise("T5Snack Block ${uid()}")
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
        awaitEditorLoaded()

        // Uncommittable text: the commit path marks the field inline (persistent UI state) AND
        // queues the same message as a one-shot snackbar event.
        composeRule.setFieldText("weight_field_0_0", "abc")
        composeRule.onNodeWithTag("weight_field_0_0").performImeAction()
        // The inline error is the deterministic latch (UI state, independent of any snackbar).
        composeRule.awaitCondition { composeRule.onAllNodes(hasTestTag("set_error_0_0")).fetchSemanticsNodes().isNotEmpty() }

        // Now the exit is blocked: Back is refused, the user stays in the editor, and the
        // blocked-exit message is presented as a snackbar event.
        composeRule.onNodeWithContentDescription("Back").performClick()
        assertFalse("The exit must be blocked", exited.get())
        assertFalse("The exit gate must never enter the flush when a buffer is invalid", vm.state.value.isExiting)

        val blockMessage = "Fix or clear the highlighted input before leaving"
        composeRule.awaitText(blockMessage, timeoutMillis = 60_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(blockMessage).assertIsDisplayed()

        // Inline validation stays visible independently of the snackbar delivery, and the buffer
        // stays on screen until corrected or cleared.
        composeRule.onNodeWithTag("set_error_0_0").assertIsDisplayed()
        assertNotNull(vm.state.value.exercises[0].sets[0].inputError)
        assertEquals("abc", composeRule.fieldText("weight_field_0_0"))
    }

    // ---- 3. The prefill confirmation is presented ----

    @Test
    fun prefillConfirmationSnackbarIsPresented() {
        val exercise = saveExercise("T5Snack Prefill ${uid()}")
        val historyName = "T5Snack history ${uid()}"
        seedCompletedHistory(exercise.exerciseId, historyName)
        val active = seedActiveEmptySet(exercise.exerciseId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = active.sessionId,
                onBack = { },
                viewModel = vm,
            )
        }
        awaitEditorLoaded()
        composeRule.awaitCondition { composeRule.onAllNodes(hasTestTag("exercise_prefill_0")).fetchSemanticsNodes().isNotEmpty() }

        // The opt-in prefill from the previous completed session.
        composeRule.onNodeWithTag("exercise_prefill_0").performClick()
        val message = "Prefilled from $historyName"
        composeRule.awaitText(message)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(message).assertIsDisplayed()

        // The prefill itself landed: the active set now carries the previous load.
        composeRule.awaitCondition { singleSet(active.sessionId).weightKg == 80.0 }
    }

    // ---- 4. Two consecutive events are both presented, in order, without cancelling ----

    @Test
    fun consecutiveSnackbarEventsAreBothPresentedInOrder() {
        val exercise = saveExercise("T5Snack Two ${uid()}")
        val session = seedActiveSession(exercise.exerciseId)
        val set = singleSet(session.sessionId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = session.sessionId,
                onBack = { },
                viewModel = vm,
            )
        }
        awaitEditorLoaded()

        runBlocking { sessionRepository().deleteSet(set.setId) }

        // Event 1: a mutation whose stored row vanished fails.
        vm.onSetWeightUnitSelected(0, 0, com.liftlog.app.domain.model.WeightUnit.LB)
        val first = "Could not save the unit: Set no longer exists"
        composeRule.awaitText(first)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(first).assertIsDisplayed()

        // Event 2 lands while the first snackbar is still on screen — it must be queued, not
        // discarded, and must NOT cancel the first one. Removing the session exercise makes
        // the no-weights switch fail with a DIFFERENT message.
        runBlocking {
            sessionRepository()
                .getSessionExercises(session.sessionId)
                .forEach { sessionRepository().deleteExercise(it.sessionExerciseId) }
        }
        vm.setNoWeights(0, true)
        composeRule.onNodeWithText(first).assertIsDisplayed()

        // The second event is presented once the first completes its cycle.
        val second = "Could not update the weights setting: Session exercise"
        composeRule.awaitTextSubstring(second)
        composeRule.waitForIdle()
        composeRule.onNode(androidx.compose.ui.test.hasText(second, substring = true)).assertIsDisplayed()

        // Neither was silently dropped: the second runs its full course too.
        composeRule.awaitCondition { !composeRule.textPresent(second) }
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** Waits for the editor's first set field to be composed (the load has completed). */
    private fun awaitEditorLoaded() {
        composeRule.awaitCondition { composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.expandSets(0)
    }

    // Snackbar texts may carry a dynamic suffix (the failed row's id); match by substring.
    private fun ComposeTestRule.textPresent(text: String): Boolean =
        onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeTestRule.awaitTextSubstring(text: String, timeoutMillis: Long = 30_000) {
        waitUntil(timeoutMillis = timeoutMillis) { textPresent(text) }
    }

    /** The current text of an input field, verified through its editable-text semantics. */
    private fun ComposeTestRule.fieldText(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text

    /** One exercise + one populated set, left IN PROGRESS (tests 1, 2, 4). */
    private fun seedActiveSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5Snack target ${uid()}", 1_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 70.0, actualReps = 5))
        sessionRepository().getSession(session.sessionId)!!
    }

    /** One exercise + one EMPTY set, left IN PROGRESS (test 3, so prefill's write is unambiguous). */
    private fun seedActiveEmptySet(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5Snack active ${uid()}", 5_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().getSession(session.sessionId)!!
    }

    /** A COMPLETED session with one logged, completed set — the prefill source (test 3). */
    private fun seedCompletedHistory(exerciseId: String, name: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout(name, 4_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 80.0, actualReps = 8, isCompleted = true))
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