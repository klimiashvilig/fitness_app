package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.DebugTestHostActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutScreen
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The adjust entry point under the read-only editor: while the exit flush is in flight
 * (`isExiting`) every mutation control is disabled — the card's adjust icon is one of them,
 * and a tap must never open the Adjust sheet. (Completed sessions are edited through the
 * resume-editing path and stay editable; the editor's only read-only state is this flush
 * lock, so that is what "not editable" means for the icon.)
 *
 * Host note: the test injects its own ViewModel — the only way to hold the write-mutex seam
 * — so it composes over the debug-only host activity, exactly like Task5ExitLockUiTest.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseAdjustLockUiTest {

    private val vmRegistry = ManualViewModelRegistry()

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
            harness = TestDatabaseHarness.forContext("ui_adjust_lock")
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
        }
    }

    @Test
    fun adjustIconIsUnavailableWhileTheEditorIsLockedReadOnly() {
        val exercise = saveExercise("Adjust Lock ${uid()}")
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
        composeRule.onNodeWithTag("exercise_adjust_0").assertIsEnabled()

        // Hold the write mutex, then request the exit: the flush suspends on the mutex and
        // `isExiting` is set synchronously — the editor is observably read-only.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.requestExit { exited.set(true) }
        assertTrue(vm.state.value.isExiting)

        // The adjust icon is disabled and a tap must not open the sheet.
        composeRule.onNodeWithTag("exercise_adjust_0").assertIsNotEnabled()
        try {
            composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        } catch (_: Throwable) {
        }
        composeRule.waitForIdle()
        assertTrue(
            "A locked editor must not open the adjust sheet",
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty(),
        )

        // Release the mutex: the flush completes against intact data and the exit proceeds.
        vm.unlockWriteMutexForTesting()
        composeRule.awaitCondition { exited.get() }
    }

    // ---- helpers ----

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun seedActiveSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Adjust lock ${uid()}", 1_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 70.0, actualReps = 5))
        sessionRepository().getSession(session.sessionId)!!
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
