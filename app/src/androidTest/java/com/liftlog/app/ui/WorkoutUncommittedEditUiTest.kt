package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.DebugTestHostActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.ui.workout.ActiveWorkoutScreen
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The two structural mutations that race the debounced weight commit: adding an exercise while
 * a typed weight is still uncommitted, and aborting the workout in the same state. The write
 * mutex seam ([ActiveWorkoutViewModel.lockWriteMutexForTesting]) holds the debounced commit off,
 * so the add/abort provably runs on the genuinely uncommitted edit: the typed value survives the
 * add (committed after the debounce window, shown on the field, focus on the new card's first
 * input), and the abort leaves no session, exercise, or set rows behind once the debounce delay
 * has passed — even when the commit job has already left the cancellable job map and is blocked
 * on the mutex at abort time.
 *
 * Runs against the real screen over [DebugTestHostActivity] (the established host pattern for
 * injected ViewModels) on the isolated harness database.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutUncommittedEditUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<DebugTestHostActivity>()

    private val vmRegistry = ManualViewModelRegistry()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("workout_uncommitted_edit")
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
        vmRegistry.releaseAll()
        runBlocking { settingsRepository().setWeightUnit(WeightUnit.KG) }
    }

    @Test
    fun addingAnExerciseWhileAWeightEditIsUncommittedSavesItAndMovesFocus() {
        val first = saveWeightedExercise("Uncommitted First ${uid()}")
        val second = saveWeightedExercise("Uncommitted Second ${uid()}")
        val sessionId = seedLiveSessionWithOneSet(first.exerciseId)
        val setId = runBlocking { sessionRepository().getSetsForSession(sessionId).single().setId }
        val vm = loadedViewModel(sessionId)
        showScreen(vm, sessionId)

        // Type the weight through the real field: the buffer is pending and the 450 ms
        // debounced commit is scheduled — it has NOT landed yet.
        composeRule.setFieldText("exercise_weight_all_0", "80")

        // Hold the write mutex so the debounced commit cannot land while the add is set up:
        // the add mutation queues on the mutex first, so the exercise is added while the
        // edit is genuinely uncommitted, and the release lets the two writes run in FIFO
        // order — add first, commit second.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.addExerciseWithSetup(second, oneSetPlan())
        Thread.sleep(100) // let the add coroutine queue on the mutex (well inside the window)
        vm.unlockWriteMutexForTesting()

        // The add landed: two exercises, and the new card's FIRST input holds the focus.
        awaitVmCondition(vm) { !it.isLoading && it.exercises.size == 2 }
        composeRule.awaitCondition { isNodeFocused("exercise_weight_all_1") }

        // After the debounce window the typed weight is committed...
        awaitSetWeight(sessionId, setId, 80.0)
        // ...and shown on the first card's field.
        awaitCondition { fieldText("exercise_weight_all_0") == "80" }
    }

    @Test
    fun abortingWhileAWeightEditIsUncommittedLeavesNoRowsBehind() {
        val exercise = saveWeightedExercise("Uncommitted Abort ${uid()}")
        val sessionId = seedLiveSessionWithOneSet(exercise.exerciseId)
        val setIds = runBlocking { sessionRepository().getSetsForSession(sessionId).map { it.setId } }
        val vm = loadedViewModel(sessionId)
        showScreen(vm, sessionId)

        composeRule.setFieldText("exercise_weight_all_0", "80")

        // Hold the mutex PAST the debounce window: the commit job fires, leaves the
        // cancellable job map, and suspends on the mutex — the exact state an abort must
        // survive (a cancelled job map no longer contains it). The typed weight is still
        // uncommitted here: nothing has been written.
        assertTrue(vm.lockWriteMutexForTesting())
        Thread.sleep(600) // the debounce is 450 ms — the job has fired and is blocked

        val aborted = AtomicBoolean(false)
        vm.abortWorkout { aborted.set(true) }
        vm.unlockWriteMutexForTesting()

        // The blocked commit lands first (it queued first), then the abort deletes the
        // session — its exercises and sets CASCADE. Wait past the debounce window and make
        // sure nothing wrote the discarded workout back.
        composeRule.awaitCondition { aborted.get() }
        Thread.sleep(600)

        assertNull(runBlocking { sessionRepository().getSession(sessionId) })
        assertTrue(runBlocking { sessionRepository().getSessionExercises(sessionId) }.isEmpty())
        setIds.forEach { setId ->
            assertNull(
                "Set $setId must not survive the abort",
                runBlocking { sessionRepository().getSet(setId) },
            )
        }
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun oneSetPlan() = ExerciseSetupPlan(
        setCount = 1,
        targetRepMin = null,
        targetRepMax = null,
        targetDurationMinSeconds = null,
        targetDurationMaxSeconds = null,
    )

    private fun loadedViewModel(sessionId: String): ActiveWorkoutViewModel {
        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        vm.load(sessionId)
        awaitVmCondition(vm) {
            !it.isLoading &&
                it.sessionId == sessionId &&
                it.exercises.isNotEmpty() &&
                it.exercises.all { exercise -> exercise.sets.isNotEmpty() }
        }
        return vm
    }

    /** The single uniform set keeps the card in its SUMMARY view — no expansion needed. */
    private fun showScreen(vm: ActiveWorkoutViewModel, sessionId: String) {
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = sessionId,
                onBack = { },
                viewModel = vm,
            )
        }
        awaitCondition {
            composeRule.onAllNodesWithTag("exercise_row_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun saveWeightedExercise(name: String): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = LoadMode.EXTERNAL_WEIGHT.legacyExerciseTypeAlias,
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

    /** A live (unfinished) workout with one exercise and one empty set. */
    private fun seedLiveSessionWithOneSet(exerciseId: String): String = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Uncommitted ${uid()}", 1_000_000L)
        sessionRepository().addExerciseWithSets(session.sessionId, exerciseId, oneSetPlan())
        session.sessionId
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text

    /** Whether the tagged node currently reports focused semantics (false when not composed). */
    private fun isNodeFocused(tag: String): Boolean = runCatching {
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.Focused] == true
    }.getOrDefault(false)

    private fun awaitCondition(timeoutMillis: Long = 30_000, condition: () -> Boolean) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) { condition() }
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

    private fun awaitSetWeight(sessionId: String, setId: String, expectedKg: Double) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Double? = null
        while (System.currentTimeMillis() < deadline) {
            last = runBlocking { sessionRepository().getSet(setId) }?.weightKg
            if (last != null && Math.abs(last - expectedKg) < 1e-6) return
            Thread.sleep(25)
        }
        throw AssertionError("Set $setId weight never reached $expectedKg (last: $last)")
    }
}