package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.DebugTestHostActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.POUNDS_PER_KILOGRAM
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.ui.workout.ActiveWorkoutScreen
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumentation coverage for the per-input entry controls: typed weight with an in-field
 * kg/lb selector, the reps dropdown, typed duration — and the absence of the old ± stepper
 * controls. Runs against the real screen over [DebugTestHostActivity] (the established host
 * pattern for injected ViewModels) on the isolated harness database; both the live workout
 * and the completed-session edit route share the same screen and are both covered here.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutSetEntryControlsTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<DebugTestHostActivity>()

    private val vmRegistry = ManualViewModelRegistry()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("workout_set_entry_controls")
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

    // ---- Weight: typed entry + in-field unit selector ----

    @Test
    fun typingPoundsWithTheUnitSelectorPersistsCanonicalKilograms() {
        val exercise = saveExercise("Entry Squat ${uid()}", MeasurementMode.REPS)
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        setWeightUnit(WeightUnit.LB)
        val vm = loadedViewModel(session.sessionId)
        showScreen(vm, session.sessionId)

        val setId = vm.state.value.exercises[0].sets[0].setId
        composeRule.setFieldText("weight_field_0_0", "135")
        composeRule.onNodeWithTag("weight_field_0_0").performImeAction()

        // 135 lb stored as canonical kilograms, unrounded.
        val expectedKg = 135.0 / POUNDS_PER_KILOGRAM
        awaitSetWeight(session.sessionId, setId, expectedKg)
        val stored = runBlocking { sessionRepository().getSet(setId) }!!.weightKg!!
        assertEquals("Canonical kilograms must be the exact converted value", expectedKg, stored, 1e-6)
        // The field keeps showing what was typed — no re-render while the unit is unchanged.
        assertEquals("135", fieldText("weight_field_0_0"))
    }

    @Test
    fun unitSelectorSwitchDeclaresTheTypedUnitAndNeverTouchesTheGlobalPreference() {
        val exercise = saveExercise("Entry Bench ${uid()}", MeasurementMode.REPS)
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 60.0)
        val vm = loadedViewModel(session.sessionId)
        showScreen(vm, session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId
        // Legacy NULL-unit row: the digits render in the global preference (KG).
        assertEquals("60", fieldText("weight_field_0_0"))

        // The in-field selector DECLARES the typed number's unit — it never converts the
        // digits and never writes the app-wide preference: "60" stays "60", now meaning lb
        // (canonical 27.2 kg), while the global preference remains KG.
        composeRule.onNodeWithTag("weight_unit_0_0").performClick()
        composeRule.onNodeWithTag("weight_unit_0_0_option_lb").performClick()
        awaitCondition {
            runCatching {
                runBlocking { sessionRepository().getSet(setId)?.weightUnit == WeightUnit.LB }
            }.getOrDefault(false)
        }
        assertEquals("60", fieldText("weight_field_0_0"))
        val stored = runBlocking { sessionRepository().getSet(setId) }!!
        assertEquals(60.0 / POUNDS_PER_KILOGRAM, stored.weightKg!!, 0.001)
        assertEquals(WeightUnit.KG, runBlocking { settingsRepository().weightUnit.first() })
    }

    @Test
    fun unitSwitchWhileAValidTypedEditIsPendingKeepsTheExactCanonicalValue() {
        val exercise = saveExercise("Entry Lunge ${uid()}", MeasurementMode.REPS)
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        setWeightUnit(WeightUnit.LB)
        val vm = loadedViewModel(session.sessionId)
        showScreen(vm, session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        // "135" lb typed (debounce still pending), then the unit flips to KG mid-flight:
        // the pending edit is re-rendered from its EXACT canonical kilogram value and the
        // commit persists that value — nothing is lost or reinterpreted.
        vm.onWeightTextChange(0, 0, "135")
        val expectedKg = 135.0 / POUNDS_PER_KILOGRAM
        setWeightUnit(WeightUnit.KG)

        awaitSetWeight(session.sessionId, setId, expectedKg)
        awaitBufferText(vm, 0, 0, "61.23")
        awaitPendingEmpty(vm)
        assertSetWeightUnchanged(session.sessionId, setId, expectedKg)
    }

    // ---- Reps dropdown ----

    @Test
    fun repsDropdownSelectsClearsAndOffersAStoredValueOutsideTheRange() {
        val exercise = saveExercise("Entry Press ${uid()}", MeasurementMode.REPS)
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 40.0, reps = 120)
        val vm = loadedViewModel(session.sessionId)
        showScreen(vm, session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId
        awaitCondition { dropdownShows("reps_field_0_0", "120") }

        // The stored 120 is beyond the 0..100 list — it must still be offered (scroll to it).
        composeRule.selectDropdownOption("reps_field_0_0", "120")
        assertEquals(120, runBlocking { sessionRepository().getSet(setId) }!!.actualReps)

        // "—" clears the stored repetitions.
        composeRule.selectDropdownOption("reps_field_0_0", "none")
        awaitCondition { runBlocking { sessionRepository().getSet(setId) }?.actualReps == null }
        awaitCondition { dropdownShows("reps_field_0_0", "—") }

        // A plain in-range selection writes through the existing commit path.
        composeRule.selectDropdownOption("reps_field_0_0", "8")
        awaitCondition { runBlocking { sessionRepository().getSet(setId) }?.actualReps == 8 }
        awaitCondition { dropdownShows("reps_field_0_0", "8") }
    }

    // ---- The old stepper controls are gone; the fields themselves exist ----

    @Test
    fun setRowOffersTheNewControlsAndNoIncreaseDecreaseButtons() {
        val exercise = saveExercise("Entry Complex ${uid()}", MeasurementMode.REPS_AND_DURATION)
        // Not completed: a COMPLETED reps-and-duration set must record reps, duration, or both.
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 20.0, completed = false)
        val vm = loadedViewModel(session.sessionId)
        showScreen(vm, session.sessionId)

        composeRule.onNodeWithTag("weight_field_0_0").assertIsDisplayed()
        composeRule.onNodeWithTag("reps_field_0_0").assertIsDisplayed()
        composeRule.onNodeWithTag("duration_field_0_0").assertIsDisplayed()
        composeRule.onNodeWithTag("weight_unit_0_0").assertIsDisplayed()
        for (tag in listOf(
            "weight_inc_0_0", "weight_dec_0_0",
            "reps_inc_0_0", "reps_dec_0_0",
            "duration_inc_0_0", "duration_dec_0_0",
        )) {
            composeRule.onNodeWithTag(tag).assertDoesNotExist()
        }
    }

    // ---- The completed-session edit route behaves identically ----

    @Test
    fun editingACompletedSessionAcceptsTypedWeightAndDropdownReps() {
        val exercise = saveExercise("Entry History ${uid()}", MeasurementMode.REPS)
        val session = seedCompletedSessionWithOneSet(exercise.exerciseId, weightKg = 80.0, reps = 5)
        val vm = loadedViewModel(session.sessionId)
        showScreen(vm, session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        composeRule.setFieldText("weight_field_0_0", "88")
        composeRule.onNodeWithTag("weight_field_0_0").performImeAction()
        awaitSetWeight(session.sessionId, setId, 88.0)
        composeRule.selectDropdownOption("reps_field_0_0", "9")
        awaitCondition { runBlocking { sessionRepository().getSet(setId) }?.actualReps == 9 }

        val after = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals("The historical-edit boundary stays frozen", session.completedAt, after.completedAt)
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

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

    private fun showScreen(vm: ActiveWorkoutViewModel, sessionId: String) {
        composeRule.setContent {
            ActiveWorkoutScreen(
                sessionId = sessionId,
                onBack = { },
                viewModel = vm,
            )
        }
        awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text

    /** Read-only dropdowns still expose their selected value through editable-text semantics. */
    private fun dropdownShows(tag: String, expected: String): Boolean =
        runCatching {
            composeRule.onNodeWithTag(tag).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == expected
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

    private fun awaitBufferText(vm: ActiveWorkoutViewModel, e: Int, s: Int, expected: String) {
        awaitVmCondition(vm) {
            runCatching { it.exercises[e].sets[s].weightText == expected }.getOrDefault(false)
        }
    }

    private fun awaitPendingEmpty(vm: ActiveWorkoutViewModel) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Map<String, Double>? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.pendingWeightKgForTesting()
            if (last.isEmpty()) return
            Thread.sleep(25)
        }
        throw AssertionError("Pending canonical weights were never retired (last: $last)")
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

    private fun assertSetWeightUnchanged(sessionId: String, setId: String, expectedKg: Double) {
        val stored = runBlocking { sessionRepository().getSet(setId) }
        assertTrue("Stored weight must be untouched", stored != null)
        assertEquals(expectedKg, stored!!.weightKg!!, 0.0)
    }

    private fun saveExercise(name: String, mode: MeasurementMode): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = LoadMode.EXTERNAL_WEIGHT.legacyExerciseTypeAlias,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = mode,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = null,
                defaultRepMax = null,
                defaultDurationMinSeconds = if (mode == MeasurementMode.REPS) null else 30,
                defaultDurationMaxSeconds = if (mode == MeasurementMode.REPS) null else 45,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }

    private fun seedSessionWithOneSet(
        exerciseId: String,
        weightKg: Double?,
        reps: Int? = null,
        completed: Boolean = true,
    ): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Entry target ${uid()}", 1_000_000L)
        val e0 = sessionRepository().addExercise(session.sessionId, exerciseId)
        val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(
            s0.copy(weightKg = weightKg, actualReps = reps, isCompleted = completed),
        )
        sessionRepository().getSession(session.sessionId)!!
    }

    private fun seedCompletedSessionWithOneSet(
        exerciseId: String,
        weightKg: Double?,
        reps: Int? = 5,
    ): WorkoutSession = runBlocking {
        val session = seedSessionWithOneSet(exerciseId, weightKg, reps = reps)
        sessionRepository().completeSession(session.sessionId, 2_000_000L)
        sessionRepository().getSession(session.sessionId)!!
    }
}