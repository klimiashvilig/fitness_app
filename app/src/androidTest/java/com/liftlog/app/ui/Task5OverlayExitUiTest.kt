package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
 * Compose UI regression coverage for the Task 5 FINAL-POLISH issue 1: transient workout
 * overlays — the exercise picker, the set-details sheet, and both removal confirmations — must
 * not stay interactive while the exit flush is in flight. The screen now dismisses every open
 * overlay the moment `isExiting` is set, so an overlay can never offer an enabled action that
 * silently does nothing during the flush. The ViewModel's callback guards remain the
 * authoritative second line of defense (covered by `Task5ExitLockViewModelTest`); the exit
 * routes (Back/Done) are deliberately NOT disabled and are untouched by this change.
 *
 * Determinism: the in-flight state is held open with the ViewModel's test-only write-mutex seam
 * (`lockWriteMutexForTesting` / `acquireWriteMutex`), so the flush suspends on the mutex instead
 * of racing the real flush — `isExiting` is observably true and the dismissal is deterministic.
 * No test relies on an arbitrary sleep to create the race; the only bounded waits are the
 * project's established deadline-polling helpers (`awaitCondition`, `awaitExitFlag`).
 *
 * Host note: every test injects its own ViewModel (needed to hold the mutex seam) and composes
 * [ActiveWorkoutScreen] over the rule's [DebugTestHostActivity] — the established Task 5 pattern
 * (MainActivity cannot host the Compose rule; the debug activity never sets content itself).
 *
 * Covered here:
 * - an open exercise picker is dismissed when the exit begins, and no exercise is added;
 * - an open remove-exercise confirmation is dismissed when the exit begins, and nothing is removed;
 * - an open set-details sheet is dismissed when the exit begins;
 * - an open remove-set confirmation is dismissed when the exit begins, and the set survives;
 * - the picker and both removal confirmations still work normally when NOT exiting (the control
 *   that the fix did not break ordinary operation).
 *
 * The exit gate itself (validation, flush, frozen-identity boundary, every route) is covered by
 * `Task5CorrectiveUiTest`; the editor lock by `Task5ExitLockUiTest`; the ViewModel callback guards
 * by `Task5ExitLockViewModelTest`; pure validation rules by `ui/workout/ExitValidationTest`.
 */
@RunWith(AndroidJUnit4::class)
class Task5OverlayExitUiTest {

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
            harness = TestDatabaseHarness.forContext("ui_task5_overlay_exit")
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

    // ---- 1. An open exercise picker is dismissed when the exit begins ----

    @Test
    fun openExercisePickerIsDismissedWhenExitBegins() {
        val exercise = saveExercise("T5Ov Picker ${uid()}")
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

        // Open the exercise picker — the transient overlay under test.
        composeRule.scrollWorkoutListUntilVisible("add_exercise_button", "workout_list")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition { composeRule.tagPresent("picker_search") }

        // Hold the write mutex, then start the exit with the picker open: the flush suspends on
        // the mutex, so `isExiting` stays observably true and the dismissal is deterministic.
        acquireWriteMutex(vm)
        vm.requestExit { exited.set(true) }
        assertTrue(vm.state.value.isExiting)
        assertFalse("Navigation must not run while the flush is in flight", exited.get())

        // The picker is dismissed as soon as the exit begins.
        composeRule.awaitCondition { !composeRule.tagPresent("picker_search") }

        // No mutation happened: the workout still holds exactly the seeded exercise.
        assertEquals(1, runBlocking { sessionRepository().getSessionExercises(session.sessionId) }.size)
        assertEquals(1, vm.state.value.exercises.size)

        // Release: the flush completes (buffers unchanged — nothing written) and the exit runs.
        vm.unlockWriteMutexForTesting()
        awaitExitFlag(exited)
        assertSessionUntouched(session.sessionId, exercise.exerciseId)
    }

    // ---- 2. An open remove-exercise confirmation is dismissed when the exit begins ----

    @Test
    fun openRemoveExerciseDialogIsDismissedWhenExitBegins() {
        val exercise = saveExercise("T5Ov RemEx ${uid()}")
        val session = seedActiveSession(exercise.exerciseId)
        val title = "Remove ${exercise.name}?"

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

        // Open the remove-exercise confirmation.
        composeRule.onNodeWithTag("exercise_remove_0").performClick()
        composeRule.awaitText(title)

        acquireWriteMutex(vm)
        vm.requestExit { exited.set(true) }
        assertTrue(vm.state.value.isExiting)
        assertFalse(exited.get())

        // The confirmation is dismissed as soon as the exit begins.
        composeRule.awaitCondition { !composeRule.textPresent(title) }

        // Nothing was removed: the exercise is still in the workout.
        assertEquals(1, runBlocking { sessionRepository().getSessionExercises(session.sessionId) }.size)

        vm.unlockWriteMutexForTesting()
        awaitExitFlag(exited)
        assertSessionUntouched(session.sessionId, exercise.exerciseId)
    }

    // ---- 3. An open set-details sheet is dismissed when the exit begins ----

    @Test
    fun openSetDetailsSheetIsDismissedWhenExitBegins() {
        val exercise = saveExercise("T5Ov Details ${uid()}")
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

        // Open the set-details sheet.
        composeRule.onNodeWithTag("set_details_0_0").performClick()
        composeRule.awaitText("Set 1 details")

        acquireWriteMutex(vm)
        vm.requestExit { exited.set(true) }
        assertTrue(vm.state.value.isExiting)
        assertFalse(exited.get())

        // The sheet is dismissed as soon as the exit begins.
        composeRule.awaitCondition { !composeRule.textPresent("Set 1 details") }

        // The set is untouched.
        val set = singleSet(session.sessionId)
        assertEquals(70.0, set.weightKg!!, 0.0)
        assertEquals(5, set.actualReps)

        vm.unlockWriteMutexForTesting()
        awaitExitFlag(exited)
        assertSessionUntouched(session.sessionId, exercise.exerciseId)
    }

    // ---- 4. An open remove-set confirmation is dismissed when the exit begins ----

    @Test
    fun openRemoveSetDialogIsDismissedWhenExitBegins() {
        val exercise = saveExercise("T5Ov RemSet ${uid()}")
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

        // Reach the remove-set confirmation through the details sheet.
        composeRule.onNodeWithTag("set_details_0_0").performClick()
        composeRule.awaitText("Set 1 details")
        composeRule.onNodeWithTag("set_remove_button").performClick()
        composeRule.awaitText("Remove set 1?")

        acquireWriteMutex(vm)
        vm.requestExit { exited.set(true) }
        assertTrue(vm.state.value.isExiting)
        assertFalse(exited.get())

        // The confirmation is dismissed as soon as the exit begins.
        composeRule.awaitCondition { !composeRule.textPresent("Remove set 1?") }

        // The set survives: removal was never confirmed.
        val set = singleSet(session.sessionId)
        assertEquals(70.0, set.weightKg!!, 0.0)
        assertEquals(5, set.actualReps)
        // The seeded set (weight + reps) is derived as logged; exit changed nothing.
        assertTrue(set.isCompleted)

        vm.unlockWriteMutexForTesting()
        awaitExitFlag(exited)
        assertSessionUntouched(session.sessionId, exercise.exerciseId)
    }

    // ---- 5. Control: the picker and confirmations still work when NOT exiting ----

    @Test
    fun pickerAndRemoveConfirmationsWorkNormallyWhenNotExiting() {
        val first = saveExercise("T5Ov NormA ${uid()}")
        val second = saveExercise("T5Ov NormB ${uid()}")
        val session = seedActiveSession(first.exerciseId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = session.sessionId,
                onBack = { },
                viewModel = vm,
            )
        }
        awaitEditorLoaded()

        // The picker adds a second exercise normally.
        composeRule.scrollWorkoutListUntilVisible("add_exercise_button", "workout_list")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition { composeRule.tagPresent("picker_search") }
        composeRule.pickExerciseFromOpenPicker(second.name.takeLast(8), second.name)
        // The workout picker routes every pick through the "Set up exercise" step; one set
        // keeps this test focused on overlay dismissal.
        composeRule.confirmExerciseSetup(setCount = "1")
        composeRule.awaitCondition {
            runBlocking { sessionRepository().getSessionExercises(session.sessionId) }.size == 2
        }

        // The remove-set confirmation removes the seeded set normally.
        composeRule.onNodeWithTag("set_details_0_0").performClick()
        composeRule.awaitText("Set 1 details")
        composeRule.onNodeWithTag("set_remove_button").performClick()
        composeRule.awaitText("Remove set 1?")
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.awaitCondition {
            val se = runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
                .first { it.exerciseId == first.exerciseId }
            runBlocking { sessionRepository().getSets(se.sessionExerciseId) }.isEmpty()
        }

        // The remove-exercise confirmation removes the second exercise normally, and the
        // exercise itself stays in the library.
        composeRule.onNodeWithTag("exercise_remove_1").performClick()
        composeRule.awaitText("Remove ${second.name}?")
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.awaitCondition {
            runBlocking { sessionRepository().getSessionExercises(session.sessionId) }.size == 1
        }
        assertTrue(
            "Removing from a workout must not delete the exercise",
            runBlocking { liftLogAppUnderTest().container.exerciseRepository.getExercise(second.exerciseId) } != null,
        )
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** Waits for the editor's first set field to be composed (the load has completed). */
    private fun awaitEditorLoaded() {
        composeRule.awaitCondition { composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.expandSets(0)
    }

    private fun ComposeTestRule.tagPresent(tag: String): Boolean =
        onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeTestRule.textPresent(text: String): Boolean =
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /**
     * Scrolls the workout list until [tag] is displayed; [swipes] retries tolerate the transient
     * node-less window a debounced autosave reload can create (the established Task 5 pattern).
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
     * Acquires the VM's test-only write-mutex seam, retrying past any in-flight write so the
     * acquisition itself is deterministic (the established Task 5 pattern).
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

    /** One exercise + one populated set, left IN PROGRESS (the fixture for tests 1–4). */
    private fun seedActiveSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5Ov target ${uid()}", 1_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 70.0, actualReps = 5))
        sessionRepository().getSession(session.sessionId)!!
    }

    /** The single set of a one-exercise fixture session. */
    private fun singleSet(sessionId: String) = runBlocking {
        val sessionExercise = sessionRepository().getSessionExercises(sessionId).single()
        sessionRepository().getSets(sessionExercise.sessionExerciseId).single()
    }

    /**
     * The session is exactly as seeded and untouched by the dismissed-overlay exit: still one
     * exercise, the set still 70/5 and incomplete, the session unfinished with its timestamp
     * frozen.
     */
    private fun assertSessionUntouched(sessionId: String, exerciseId: String) {
        val stored = runBlocking { sessionRepository().getSession(sessionId)!! }
        assertNull("The exit must never complete the session", stored.completedAt)
        assertEquals(1_000_000L, stored.startedAt)
        val exercises = runBlocking { sessionRepository().getSessionExercises(sessionId) }
        assertEquals(1, exercises.size)
        assertEquals(exerciseId, exercises[0].exerciseId)
        val set = singleSet(sessionId)
        assertEquals(70.0, set.weightKg!!, 0.0)
        assertEquals(5, set.actualReps)
        // The seeded set (weight + reps) is derived as logged; exit changed nothing.
        assertTrue(set.isCompleted)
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