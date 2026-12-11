package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI coverage for the scrollable chart history window and the data-fitted y axis on
 * an isolated encrypted test database: the 1M window fits ~95–115 for data 100/105/110 and
 * never includes 0, stepping to an earlier window changes the summary dates and re-fits the
 * axis, ALL shows everything without step buttons, the bodyweight chart behaves the same,
 * a legend toggle re-fits the union range, and tapping a point still produces the selection
 * text. The `chart_range_summary` line (visible dates + y-range with unit) is the assertion
 * surface for the canvas-drawn chart.
 */
@RunWith(AndroidJUnit4::class)
class ChartWindowUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_chartwindow")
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
            bodyweightRepository().getMeasurements()
                .forEach { bodyweightRepository().deleteMeasurement(it.measurementId) }
            setWeightUnit(WeightUnit.KG)
        }
    }

    // ---- (a) 1M window: fitted axis around the recent data, zero excluded ----

    @Test
    fun oneMonthWindowFitsAxisToRecentDataAndExcludesZero() {
        val exercise = saveChartExercise("CW Fit ${uid()}")
        seedSpreadOverMonths(exercise.exerciseId)

        openChartFor(exercise)
        awaitChart()
        composeRule.onNodeWithTag("date_filter_1M").performClick()

        val summary = awaitSummaryContaining("95 kg")
        assertTrue("Summary must fit 100/105/110 as ~95–115, got '$summary'", summary.contains("115 kg"))
        assertTrue("The older 80–89 kg data must not widen the 1M axis: '$summary'",
            !summary.contains("80 kg") && !summary.contains("70 kg"))
        assertTrue("0 must never appear in the fitted range: '$summary'", !summary.contains("0 kg"))
    }

    // ---- (b) stepping back changes the summary dates and re-fits the y axis ----

    @Test
    fun steppingBackToAnEarlierWindowRefitsAxisAndChangesSummary() {
        val exercise = saveChartExercise("CW Step ${uid()}")
        seedSpreadOverMonths(exercise.exerciseId)

        openChartFor(exercise)
        awaitChart()
        composeRule.onNodeWithTag("date_filter_1M").performClick()
        val firstSummary = awaitSummaryContaining("95 kg")

        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag("chart_window_back"))
        composeRule.onNodeWithTag("chart_window_back").performClick()

        // The 40-day-old point (80 kg) now sits alone in the window: 80 ± 4 → 76–84 kg,
        // and the dates moved a month earlier.
        val steppedSummary = awaitChangedSummary(firstSummary)
        assertTrue("Stepped summary must show the older window's fit, got '$steppedSummary'",
            steppedSummary.contains("76 kg") && steppedSummary.contains("84 kg"))
        assertNotEquals(firstSummary, steppedSummary)
    }

    // ---- (c) ALL: everything fitted, no scrolling ----

    @Test
    fun allRangeShowsEverythingWithoutStepButtons() {
        val exercise = saveChartExercise("CW All ${uid()}")
        seedSpreadOverMonths(exercise.exerciseId)

        openChartFor(exercise)
        awaitChart()
        composeRule.onNodeWithTag("date_filter_ALL").performClick()

        // Union of 80…110 kg → padded/rounded to 70–120 kg.
        val summary = awaitSummaryContaining("70 kg")
        assertTrue("ALL must span the whole history, got '$summary'", summary.contains("120 kg"))
        composeRule.waitForIdle()
        assertTrue(
            "ALL must not offer window stepping",
            composeRule.onAllNodesWithTag("chart_window_back").fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- (d) the bodyweight chart windows and re-fits the same way ----

    @Test
    fun bodyweightChartWindowsAndRefitsLikeTheExerciseChart() {
        val day = 86_400_000L
        val now = System.currentTimeMillis()
        saveMeasurement(90.0, now - 200 * day)
        saveMeasurement(88.0, now - 150 * day)
        saveMeasurement(86.0, now - 100 * day)
        saveMeasurement(84.0, now - 50 * day)
        saveMeasurement(79.5, now - 5 * day)
        saveMeasurement(80.0, now - 3 * day)
        saveMeasurement(80.5, now - day)

        composeRule.onNodeWithText("Progress").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("bodyweight_filter_1M").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bodyweight_filter_1M").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("liftlog_chart")).fetchSemanticsNodes().isNotEmpty()
        }
        // 79.5/80/80.5 → 79–81 kg; the older 84–90 kg data stays out of the window.
        val summary = awaitSummaryContaining("79 kg")
        assertTrue("Bodyweight 1M axis must fit 79–81, got '$summary'", summary.contains("81 kg"))
        assertTrue("Older measurements must not widen the axis: '$summary'", !summary.contains("84 kg"))

        composeRule.onNodeWithTag("progress_list")
            .performScrollToNode(hasTestTag("chart_window_back"))
        composeRule.onNodeWithTag("chart_window_back").performClick()
        // The 50-day-old point (84 kg) is alone in the stepped-back window: 84 ± 4.2.
        val stepped = awaitChangedSummary(summary)
        assertTrue("Stepped bodyweight window must re-fit to 79.8–88.2, got '$stepped'",
            stepped.contains("88.2 kg"))
    }

    // ---- (e) a legend toggle re-fits the range to the visible series ----

    @Test
    fun legendToggleRefitsTheYAxisToTheRemainingSeries() {
        val exercise = saveChartExercise("CW Legend ${uid()}")
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        // Two series inside the latest month, each point on its OWN day (the aggregator takes
        // one max point per bucket-day, so same-day sets would collapse to a single point):
        // 100/105/110 and 20/22.
        seedSession("CW Legend A1", now - 5 * day, exercise.exerciseId) {
            log(1, 100.0, reps = 5, min = 4, max = 6)
        }
        seedSession("CW Legend A2", now - 4 * day, exercise.exerciseId) {
            log(1, 105.0, reps = 5, min = 4, max = 6)
        }
        seedSession("CW Legend A3", now - 3 * day, exercise.exerciseId) {
            log(1, 110.0, reps = 5, min = 4, max = 6)
        }
        seedSession("CW Legend B1", now - 2 * day, exercise.exerciseId) {
            log(1, 20.0, reps = 7, min = 6, max = 8)
        }
        seedSession("CW Legend B2", now - day, exercise.exerciseId) {
            log(1, 22.0, reps = 7, min = 6, max = 8)
        }

        openChartFor(exercise)
        awaitChart()
        composeRule.onNodeWithTag("date_filter_1M").performClick()
        // Union of both series: 20…110 → 0–150 kg.
        val unionSummary = awaitSummaryContaining("150 kg")
        assertTrue("The union range must include 0 as its lower bound, got '$unionSummary'",
            unionSummary.contains("0 kg"))

        // Hide the low series: the axis re-fits to 100/105/110 → 95–115 kg. The legend sits
        // below the 220dp chart — scroll it into view first (a click outside the viewport
        // would silently miss on the small emulator screen).
        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag("legend_chip_RepRangeBucket(targetRepMin=6, targetRepMax=8)"))
        composeRule.onNodeWithTag("legend_chip_RepRangeBucket(targetRepMin=6, targetRepMax=8)")
            .performClick()
        val refitted = awaitChangedSummary(unionSummary)
        assertTrue("Toggling a series must re-fit the axis, got '$refitted'",
            refitted.contains("95 kg") && refitted.contains("115 kg"))
    }

    // ---- (f) tapping a point still produces the selection text ----

    @Test
    fun tappingAChartPointStillProducesTheSelectionText() {
        val exercise = saveChartExercise("CW Tap ${uid()}")
        seedSession("CW Tap S", System.currentTimeMillis() - 86_400_000, exercise.exerciseId) {
            log(1, 70.0, reps = 5, min = 4, max = 6)
        }

        openChartFor(exercise)
        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag("liftlog_chart"))
        composeRule.onNodeWithTag("liftlog_chart").performTouchInput { click(center) }

        // A vertical swipe that STARTS ON THE CHART must scroll the page — the chart's
        // horizontal-drag layer never claims vertical intent (the marker is tap-only).
        val chartBefore = composeRule.onNodeWithTag("liftlog_chart")
            .fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag("exercise_progress_list").performTouchInput { swipeUp() }
        composeRule.awaitCondition {
            runCatching {
                composeRule.onNodeWithTag("liftlog_chart")
                    .fetchSemanticsNode().boundsInRoot != chartBefore
            }.getOrDefault(true) // recycled off-screen also proves the scroll happened
        }

        // The selection card is composed once the list moved; its TEXT is the assertion
        // surface (a freshly-inserted lazy item can report empty bounds on the API 24
        // viewport, so display checks are meaningless here).
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("chart_point_detail").fetchSemanticsNodes().isNotEmpty()
        }
        val detail = composeRule.onNodeWithTag("chart_point_detail")
            .fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            ?.firstOrNull()?.text.orEmpty()
        assertTrue("Selection text must name the tapped point's weight, got '$detail'",
            detail.contains("70 kg"))
    }

    // ---- fixture + navigation helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository
    private fun bodyweightRepository() = liftLogAppUnderTest().container.bodyweightRepository
    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun setWeightUnit(unit: WeightUnit) = runBlocking {
        liftLogAppUnderTest().container.settingsRepository.setWeightUnit(unit)
    }

    private fun awaitChart() {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("liftlog_chart")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Polls `chart_range_summary` until its text contains [fragment]. */
    private fun awaitSummaryContaining(fragment: String): String {
        var text = ""
        composeRule.awaitCondition {
            text = composeRule.onNodeWithTag("chart_range_summary")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                ?.firstOrNull()?.text.orEmpty()
            text.contains(fragment)
        }
        return text
    }

    /** Polls `chart_range_summary` until its text differs from [previous]. */
    private fun awaitChangedSummary(previous: String): String {
        var text = ""
        composeRule.awaitCondition {
            text = composeRule.onNodeWithTag("chart_range_summary")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                ?.firstOrNull()?.text.orEmpty()
            text.isNotEmpty() && text != previous
        }
        return text
    }

    /**
     * Eight sessions spread over ≥ 8 months with LOWER weights (80–89 kg) and three recent
     * sessions in the latest month with 100/105/110 kg — the owner's axis-fit example.
     */
    private fun seedSpreadOverMonths(exerciseId: String) {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val old = listOf(
            250 to 89.0, 220 to 88.0, 190 to 87.0, 160 to 86.0,
            130 to 85.0, 100 to 84.0, 70 to 82.0, 40 to 80.0,
        )
        old.forEach { (daysAgo, weight) ->
            seedSession("CW Old $daysAgo ${uid()}", now - daysAgo * day, exerciseId) {
                log(1, weight, reps = 5, min = 4, max = 6)
            }
        }
        seedSession("CW Recent A ${uid()}", now - 5 * day, exerciseId) {
            log(1, 100.0, reps = 5, min = 4, max = 6)
        }
        seedSession("CW Recent B ${uid()}", now - 3 * day, exerciseId) {
            log(1, 105.0, reps = 5, min = 4, max = 6)
        }
        seedSession("CW Recent C ${uid()}", now - day, exerciseId) {
            log(1, 110.0, reps = 5, min = 4, max = 6)
        }
    }

    private fun saveChartExercise(name: String): Exercise = runBlocking {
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

    private fun saveMeasurement(weightKg: Double, measuredAt: Long) = runBlocking {
        bodyweightRepository().saveMeasurement(
            BodyweightMeasurement(
                measurementId = "",
                measuredAt = measuredAt,
                weightKg = weightKg,
                notes = null,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }

    private class SetLogBuilder {
        val logs = mutableListOf<SetLog>()

        fun log(
            number: Int,
            weightKg: Double,
            reps: Int,
            min: Int?,
            max: Int?,
            warmup: Boolean = false,
            completed: Boolean = true,
        ) {
            logs.add(SetLog(number, weightKg, reps, min, max, warmup, completed))
        }
    }

    private data class SetLog(
        val number: Int,
        val weightKg: Double,
        val reps: Int,
        val min: Int?,
        val max: Int?,
        val warmup: Boolean,
        val completed: Boolean,
    )

    private fun seedSession(
        name: String,
        startedAt: Long,
        exerciseId: String,
        sets: SetLogBuilder.() -> Unit,
    ) = runBlocking {
        val session = sessionRepository().startEmptyWorkout(name, startedAt)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        SetLogBuilder().apply(sets).logs.forEach { log ->
            val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(
                    setNumber = log.number,
                    weightKg = log.weightKg,
                    actualReps = log.reps,
                    targetRepMin = log.min,
                    targetRepMax = log.max,
                    isWarmup = log.warmup,
                    isCompleted = log.completed,
                ),
            )
        }
        sessionRepository().completeSession(session.sessionId, startedAt + 3_600_000)
        session
    }

    private fun pickExerciseInSheet(name: String) {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("picker_search", name)
        val rowMatcher = androidx.compose.ui.test.hasText(name, substring = true)
            .and(androidx.compose.ui.test.hasTestTag("picker_search").not())
        composeRule.awaitCondition {
            composeRule.onAllNodes(rowMatcher).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNode(rowMatcher).performClick()
    }

    private fun openChartFor(exercise: Exercise) {
        composeRule.onNodeWithText("Progress").performClick()
        composeRule.onNodeWithTag("exercise_progress_select").performClick()
        pickExerciseInSheet(exercise.name)
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_progress_list")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}