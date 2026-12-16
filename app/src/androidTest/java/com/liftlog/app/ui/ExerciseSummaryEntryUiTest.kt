package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.tracksWeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The exercise-level ("All N sets") entry row: uniform sessions open collapsed and one typed
 * value lands on EVERY working set through the per-set handlers (derived completion applies);
 * mixed sessions open expanded and their summary fields show a non-editable "Mixed" that
 * opens the rows on tap; the toggle survives rotation; the Adjust sheet's set-count change
 * appends working sets carrying the common values; warm-ups stay out of the summary row and
 * out of exercise-level entry; the channels follow the exercise (no weight field without
 * weights, duration field for timed exercises).
 */
@RunWith(AndroidJUnit4::class)
class ExerciseSummaryEntryUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_summary_entry")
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
            val sessions = liftLogAppUnderTest().container.sessionRepository
            sessions.getSessions().forEach { sessions.deleteSession(it.sessionId) }
            liftLogAppUnderTest().container.settingsRepository.setWeightUnit(WeightUnit.KG)
        }
    }

    @Test
    fun summaryEntryAppliesOneTypedValueToEveryWorkingSetAndLogsThem() {
        val exercise = saveExercise("Summary Entry ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(session.sessionId, sessionExerciseId, List(3) { Triple(false, null, null) })
        openWorkout(session.sessionId)

        // A uniform (empty) session opens collapsed: no individual rows yet.
        assertTrue(
            "A uniform session must open collapsed",
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isEmpty(),
        )
        // Declare the unit first, then type: the digits are read in the declared unit.
        selectWeightUnit("exercise_weight_unit_all_0", "lb")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("lb ▾").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("exercise_weight_all_0", "40")
        composeRule.selectDropdownOption("exercise_reps_all_0", "8")

        val sets = awaitSets(sessionExerciseId) { list ->
            list.size == 3 && list.all { it.weightKg != null && it.actualReps == 8 }
        }
        sets.forEach {
            assertEquals(
                "rows=${sets.map { r -> r.setNumber to Triple(r.weightKg, r.weightUnit, r.actualReps) }}",
                40.0 / 2.2046226218, it.weightKg!!, 0.001,
            )
            assertEquals(WeightUnit.LB, it.weightUnit)
        }
        composeRule.awaitCondition { statusText(0) == "3 of 3 sets logged" }
    }

    @Test
    fun summaryEntryBelowTheCommonTargetShowsTheFailedCount() {
        val exercise = saveExercise("Summary Fail ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            session.sessionId,
            sessionExerciseId,
            List(3) { Triple(false, null, null) },
            targetMin = 8,
            targetMax = 12,
        )
        openWorkout(session.sessionId)

        composeRule.setFieldText("exercise_weight_all_0", "40")
        composeRule.selectDropdownOption("exercise_reps_all_0", "5")

        composeRule.awaitCondition { statusText(0).contains("3 of 3 sets logged") }
        assertTrue(
            "Failed sets must be counted in the status line",
            statusText(0).contains("3 below target"),
        )
    }

    @Test
    fun mixedSessionsOpenExpandedAndTheirMixedFieldOpensTheRowsOnTap() {
        val exercise = saveExercise("Summary Mixed ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(Triple(false, 40.0, null), Triple(false, 60.0, null)),
        )
        openWorkout(session.sessionId)

        // Mixed weights open expanded: the individual rows are composed immediately.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }

        // Collapsing shows the non-editable "Mixed" placeholder.
        composeRule.scrollUntilVisible("exercise_toggle_sets_0", "workout_list")
        composeRule.onNodeWithTag("exercise_toggle_sets_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Mixed").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "Mixed",
            composeRule.onNodeWithTag("exercise_weight_all_0")
                .fetchSemanticsNode()
                .config[SemanticsProperties.EditableText].text,
        )

        // Tapping the mixed field opens the individual rows again (a disabled field has no
        // click action; the transparent overlay above it receives the gesture).
        composeRule.onNodeWithTag("exercise_weight_all_0").performTouchInput { click() }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun theToggleStateSurvivesActivityRecreation() {
        val exercise = saveExercise("Summary Rotate ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        seedSets(session.sessionId, sessionExerciseId(session), List(2) { Triple(false, null, null) })
        openWorkout(session.sessionId)

        // Collapsed by default; expanding and recreating keeps the rows open.
        composeRule.setFieldText("exercise_weight_all_0", "40")
        composeRule.selectDropdownOption("exercise_reps_all_0", "8")
        composeRule.scrollUntilVisible("exercise_toggle_sets_0", "workout_list")
        composeRule.onNodeWithTag("exercise_toggle_sets_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }
        recreate()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }

        // Collapsing and recreating keeps the summary view.
        scrollBackToTop()
        composeRule.scrollUntilVisible("exercise_toggle_sets_0", "workout_list")
        composeRule.onNodeWithTag("exercise_toggle_sets_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isEmpty()
        }
        scrollBackToTop()
        recreate()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        scrollBackToTop()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_toggle_sets_0").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isEmpty()
        }
    }

    /** swipeDown past the fold: the list can restore a mid-list scroll position. */
    private fun scrollBackToTop() {
        repeat(4) {
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
        }
    }

    /** The kg/lb selector's menu is untagged; its options carry the option tags. */
    private fun selectWeightUnit(triggerTag: String, option: String) {
        composeRule.onNodeWithTag(triggerTag).performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("${triggerTag}_option_$option").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("${triggerTag}_option_$option").performClick()
    }

    private fun recreate() {
        composeRule.runOnUiThread { composeRule.activity.recreate() }
    }

    @Test
    fun addSetFromTheAdjustSheetCopiesTheCommonValuesAndLogsTheNewSet() {
        val exercise = saveExercise("Summary Add ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(Triple(false, 40.0, 8), Triple(false, 40.0, 8)),
        )
        openWorkout(session.sessionId)

        // The summary card's "Add set" is gone: the Adjust sheet's set-count change appends
        // working sets carrying the common values.
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.selectDropdownOption("adjust_sets", "3")
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty()
        }

        val sets = awaitSets(sessionExerciseId) { list -> list.size == 3 }
        val appended = sets.last()
        assertEquals(40.0, appended.weightKg!!, 0.001)
        assertEquals(WeightUnit.KG, appended.weightUnit)
        assertEquals(8, appended.actualReps)
    }

    @Test
    fun addSetWithMixedValuesFromTheAdjustSheetFallsBackToThePrefilledUnloggedSet() {
        val exercise = saveExercise("Summary MixedAdd ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            session.sessionId,
            sessionExerciseId,
            // Empty first, then 100: the channels are mixed, and the appended set's prefill
            // source (the previous WORKING set) holds 100.
            listOf(Triple(false, null, null), Triple(false, 100.0, null)),
        )
        openWorkout(session.sessionId)
        // Mixed weights open expanded; collapse to exercise the SUMMARY-mode fallback.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.scrollUntilVisible("exercise_toggle_sets_0", "workout_list")
        composeRule.onNodeWithTag("exercise_toggle_sets_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isEmpty()
        }

        // The mixed channels have no common values: the sheet's appended set falls back to
        // the plain append rule — weight prefilled from the previous working set, unlogged.
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.selectDropdownOption("adjust_sets", "3")
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty()
        }

        val sets = awaitSets(sessionExerciseId) { list -> list.size == 3 }
        val appended = sets.last()
        // The append rule: the weight is prefilled from the previous working set, reps are
        // not — the new set stays unlogged.
        assertEquals(100.0, appended.weightKg!!, 0.001)
        assertEquals(null, appended.actualReps)
    }

    @Test
    fun warmUpSetsStayOutOfTheSummaryRowAndExerciseLevelEntry() {
        val exercise = saveExercise("Summary Warm ${uid()}", LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(Triple(true, null, null), Triple(false, null, null), Triple(false, null, null)),
        )
        openWorkout(session.sessionId)

        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("1 warm-up set").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("exercise_weight_all_0", "40")
        composeRule.selectDropdownOption("exercise_reps_all_0", "8")
        val sets = awaitSets(sessionExerciseId) { list ->
            list.size == 3 && list.filter { !it.isWarmup }.all { it.actualReps == 8 }
        }
        assertEquals(
            "Exercise-level entry must never touch warm-ups",
            null,
            sets.first { it.isWarmup }.weightKg,
        )

        // Tapping the warm-up line opens the individual rows.
        composeRule.scrollUntilVisible("exercise_warmup_line_0", "workout_list")
        composeRule.onNodeWithTag("exercise_warmup_line_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun noWeightsExercisesOfferNoWeightFieldInSummaryMode() {
        val exercise = saveExercise("Summary NoWeight ${uid()}", LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(session.sessionId, sessionExerciseId, List(2) { Triple(false, null, null) })
        openWorkout(session.sessionId)

        assertTrue(
            "A no-weights exercise must not show a summary weight field",
            composeRule.onAllNodesWithTag("exercise_weight_all_0").fetchSemanticsNodes().isEmpty(),
        )
        composeRule.selectDropdownOption("exercise_reps_all_0", "8")
        composeRule.awaitCondition { statusText(0) == "2 of 2 sets logged" }
    }

    @Test
    fun timedExercisesUseTheDurationChannelInSummaryMode() {
        val exercise = saveExercise("Summary Timed ${uid()}", LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.DURATION)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(session.sessionId, sessionExerciseId, List(2) { Triple(false, null, null) })
        openWorkout(session.sessionId)

        assertTrue(
            composeRule.onAllNodesWithTag("exercise_weight_all_0").fetchSemanticsNodes().isEmpty(),
        )
        composeRule.setFieldText("exercise_duration_all_0", "40")
        val sets = awaitSets(sessionExerciseId) { list -> list.all { it.actualDurationSeconds == 40 } }
        assertEquals(2, sets.size)
        composeRule.awaitCondition { statusText(0) == "2 of 2 sets logged" }
    }

    // ---- helpers ----

    private fun statusText(exerciseIndex: Int): String =
        composeRule.onNodeWithTag("exercise_status_$exerciseIndex")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .firstOrNull()?.text.orEmpty()

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun awaitSets(
        sessionExerciseId: String,
        predicate: (List<com.liftlog.app.domain.model.SetEntry>) -> Boolean,
    ): List<com.liftlog.app.domain.model.SetEntry> {
        var result: List<com.liftlog.app.domain.model.SetEntry> = emptyList()
        composeRule.awaitCondition {
            result = runBlocking { sessionRepository().getSets(sessionExerciseId) }
            predicate(result)
        }
        return result
    }

    private fun startWorkoutWithExercise(exercise: Exercise) = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Summary workout ${uid()}", System.currentTimeMillis())
        sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        session
    }

    private fun sessionExerciseId(session: WorkoutSession) = runBlocking {
        sessionRepository().getSessionExercises(session.sessionId).single().sessionExerciseId
    }

    /** Seeds sets: (isWarmup, stored weightKg, entered reps); [unit] is the entered unit. */
    private fun seedSets(
        sessionId: String,
        sessionExerciseId: String,
        sets: List<Triple<Boolean, Double?, Int?>>,
        unit: WeightUnit = WeightUnit.KG,
        targetMin: Int? = null,
        targetMax: Int? = null,
    ) = runBlocking {
        sets.forEachIndexed { index, (warmup, weightKg, reps) ->
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(
                    setNumber = index + 1,
                    isWarmup = warmup,
                    weightKg = weightKg,
                    weightUnit = weightKg?.let { unit },
                    actualReps = reps,
                    targetRepMin = targetMin,
                    targetRepMax = targetMax,
                ),
            )
        }
    }

    private fun openWorkout(sessionId: String) {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_row_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun saveExercise(
        name: String,
        loadMode: LoadMode,
        measurementMode: MeasurementMode,
    ): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = loadMode,
                measurementMode = measurementMode,
                weightConvention = if (loadMode.tracksWeightConvention) {
                    WeightConvention.COMBINED_TOTAL
                } else {
                    WeightConvention.NONE
                },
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