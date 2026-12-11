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
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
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
 * Compose UI coverage for Task 6 (plan §24; authorization §3/§5/§7) on an isolated encrypted
 * test database: the real exercise-progression experience (selection, per-range series legend,
 * warm-up/incomplete exclusion in the presented values, date filters, records/estimates),
 * the bodyweight chart (filters, period change, latest/previous staying on the full dataset),
 * and the kg/lb preference across the Progress and Settings surfaces with canonical storage
 * proven unchanged.
 *
 * Note on tooltips: the Vico chart is canvas-drawn, so a tapped point's tooltip cannot be
 * asserted through Compose semantics. The tooltip TEXT is produced by the pure
 * `tooltipForPoint` function, which is unit-tested on JVM (ExerciseProgressTooltipTest)
 * including the kg/lb display conversion and the tied-set note; these UI tests validate the
 * surrounding presentation (legend, records, states) and the actual chart rendering path.
 */
@RunWith(AndroidJUnit4::class)
class Task6UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_task6")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** Wipes sessions and measurements between tests (unique-name exercises may persist). */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
            bodyweightRepository().getMeasurements()
                .forEach { bodyweightRepository().deleteMeasurement(it.measurementId) }
            setWeightUnit(WeightUnit.KG)
        }
    }

    // ---- 1. Exercise progression: selection → chart, series legend, honest exclusions ----

    @Test
    fun exerciseProgressionShowsPerRangeSeriesLegendAndRecords() {
        val exercise = saveChartExercise("T6 Bench ${uid()}")
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        seedSession("T6 S1", now - 2 * day, exercise.exerciseId) {
            log(1, 70.0, reps = 6, min = 4, max = 6)
            log(2, 75.0, reps = 5, min = 4, max = 6)
            // Excluded from every chart/record surface:
            log(3, 200.0, reps = 5, min = 4, max = 6, warmup = true)
            log(4, 500.0, reps = 5, min = 4, max = 6, completed = false)
        }
        seedSession("T6 S2", now - day, exercise.exerciseId) {
            log(1, 65.0, reps = 8, min = 6, max = 8)
            log(2, 60.0, reps = 10, min = null, max = null)
        }

        openProgress()
        composeRule.onNodeWithTag("exercise_progress_select").performClick()
        pickExerciseInSheet(exercise.name)

        // The chart destination renders with the stable legend (text — never color alone).
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("chart_legend")).fetchSemanticsNodes().isNotEmpty()
        }
        // Legend labels are plain TEXT (never color alone). Presence waits, not display
        // assertions: LazyColumn rows below the fold are not composed on the API 24 viewport.
        listOf("4–6 reps", "6–8 reps", "Unspecified").forEach { label ->
            composeRule.awaitCondition {
                composeRule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
        }

        // Records: the 4–6 best is 75 kg (max per date-range bucket); warm-up 200 kg and
        // incomplete 500 kg never surface anywhere.
        composeRule.scrollUntilVisible("record_4–6 reps", "exercise_progress_list")
        assertTrue(nodeText("record_4–6 reps").contains("75 kg"))
        composeRule.scrollUntilVisible("estimate_1rm_4–6 reps", "exercise_progress_list")
        // The estimate is clearly labelled as an estimate (never an actual lift).
        assertTrue(nodeText("estimate_1rm_4–6 reps").contains("≈"))
        composeRule.waitForIdle()
        assertTrue(
            "Warm-up/incomplete weights must never appear",
            composeRule.onAllNodesWithText("200 kg").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText("500 kg").fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- 2. Date-range filters change the chart's visible window (scrollable history) ----

    @Test
    fun dateFiltersChangeThePlottedWindow() {
        val exercise = saveChartExercise("T6 Filter ${uid()}")
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        seedSession("T6 Recent", now - day, exercise.exerciseId) {
            log(1, 70.0, reps = 5, min = 4, max = 6)
        }
        // 40 days back: outside the 1M window but reachable with ONE step back.
        seedSession("T6 Old", now - 40 * day, exercise.exerciseId) {
            log(1, 100.0, reps = 5, min = 8, max = 10)
        }

        openChartFor(exercise)
        // ALL: both series are in the legend and the summary spans the whole history.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("8–10 reps").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("date_filter_1M")).fetchSemanticsNodes().isNotEmpty()
        }
        // 1M: the window pins to the newest data — the chart-range summary fits the recent
        // 70 kg point alone (70 ± 3.5 → 66.5–73.5) and the older session is out of view.
        composeRule.onNodeWithTag("date_filter_1M").performClick()
        var summary = ""
        composeRule.awaitCondition {
            summary = composeRule.onNodeWithTag("chart_range_summary")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                ?.firstOrNull()?.text.orEmpty()
            summary.contains("66.5 kg")
        }
        // The window keeps ALL data reachable: the old series' legend chip stays tappable.
        composeRule.onNodeWithText("8–10 reps").assertExists()
        // One step back brings the 40-day-old session into the window: 100 ± 5 → 95–105 kg.
        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag("chart_window_back"))
        composeRule.onNodeWithTag("chart_window_back").performClick()
        composeRule.awaitCondition {
            val stepped = composeRule.onNodeWithTag("chart_range_summary")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                ?.firstOrNull()?.text.orEmpty()
            stepped.contains("95 kg") && stepped != summary
        }
        // Back to ALL: both series are plotted over the full history again.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("date_filter_ALL")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("date_filter_ALL").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("8–10 reps").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("4–6 reps").assertExists()
    }

    // ---- 3. Legend series-visibility toggles ----

    @Test
    fun legendChipTogglesSeriesVisibility() {
        val exercise = saveChartExercise("T6 Legend ${uid()}")
        seedSession("T6 Legend S", System.currentTimeMillis() - 3_600_000, exercise.exerciseId) {
            log(1, 70.0, reps = 5, min = 4, max = 6)
            log(2, 60.0, reps = 8, min = null, max = null)
        }
        openChartFor(exercise)
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("liftlog_chart")).fetchSemanticsNodes().isNotEmpty()
        }
        val chipTag = "legend_chip_${com.liftlog.app.domain.analytics.RepRangeBucket(null, null)}"
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag(chipTag)).fetchSemanticsNodes().isNotEmpty()
        }
        // Hide the ONLY-remaining visible path: hiding BOTH series shows the honest
        // all-hidden state (the legend stays visible so the series can be brought back).
        // The legend sits below the chart — scroll each chip into view before tapping it
        // (a tap outside the viewport silently misses on the small emulator screen).
        val chip46 = "legend_chip_RepRangeBucket(targetRepMin=4, targetRepMax=6)"
        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag(chip46))
        composeRule.onNodeWithTag(chip46).performClick()
        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag(chipTag))
        composeRule.onNodeWithTag(chipTag).performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText(
                "All series are hidden — tap a legend chip to show one.",
            ).fetchSemanticsNodes().isNotEmpty()
        }
        // The legend chips remain present while everything is hidden.
        composeRule.onNodeWithTag(chipTag).assertExists()
        // Bringing one back re-renders the chart.
        composeRule.onNodeWithTag("exercise_progress_list")
            .performScrollToNode(hasTestTag(chipTag))
        composeRule.onNodeWithTag(chipTag).performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("liftlog_chart")).fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText(
                    "All series are hidden — tap a legend chip to show one.",
                ).fetchSemanticsNodes().isEmpty()
        }
    }

    // ---- 4. Bodyweight chart: filters, period change, summary stays on the full dataset ----

    @Test
    fun bodyweightChartFiltersAndPeriodChangeKeepTheFullDatasetSummary() {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        saveMeasurement(80.0, now - 40 * day)
        saveMeasurement(82.0, now - 10 * day)
        saveMeasurement(81.5, now - day)

        openProgress()
        // Latest/previous summary comes from the FULL chronological dataset.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_latest")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("81.5 kg", nodeText("bodyweight_latest"))
        assertTrue(nodeText("bodyweight_delta").contains("-0.5 kg"))

        // Period change over ALL: last − first = 81.5 − 80.0 = +1.5 kg.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Change over selected period: +1.5 kg")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // 1M window: only the last two measurements remain → change −0.5 kg; the latest
        // summary is untouched by the chart filter.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_filter_1M")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bodyweight_filter_1M").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Change over selected period: -0.5 kg")
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("81.5 kg", nodeText("bodyweight_latest"))
    }

    @Test
    fun bodyweightChartOneMonthWindowAnchorsToTheNewestMeasurement() {
        // The chart no longer hides data outside the selected period: the 1M window is one
        // calendar month long with the NEWEST measurement at the right edge, so a lone
        // 100-day-old measurement is still charted (its own tight axis: 80 ± 4 → 76–84).
        saveMeasurement(80.0, System.currentTimeMillis() - 100 * 86_400_000L)
        openProgress()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_filter_1M")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bodyweight_filter_1M").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("liftlog_chart")).fetchSemanticsNodes().isNotEmpty()
        }
        var summary = ""
        composeRule.awaitCondition {
            summary = composeRule.onNodeWithTag("chart_range_summary")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                ?.firstOrNull()?.text.orEmpty()
            summary.contains("76 kg")
        }
        assertTrue(summary.contains("84 kg"))
    }

    // ---- 5. kg/lb preference: display conversion everywhere, storage untouched (KI-8) ----

    @Test
    fun unitSwitchConvertsBodyweightDisplayWithoutRewritingStorage() {
        val measurement = saveMeasurement(82.5, System.currentTimeMillis() - 3_600_000)
        openProgress()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_latest")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("82.5 kg", nodeText("bodyweight_latest"))

        // Settings: switch to pounds.
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Pounds (lb)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Pounds (lb)").performClick()
        composeRule.waitForIdle()

        openProgress()
        // 82.5 kg = 181.88... lb → "181.9 lb" at the display rounding (plan §5.5).
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("181.9 lb").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("181.9 lb", nodeText("bodyweight_latest"))

        // Canonical storage is UNCHANGED by the unit switch (§5.1).
        val stored = runBlocking { bodyweightRepository().getMeasurement(measurement.measurementId) }
        assertEquals(82.5, stored!!.weightKg, 0.0)

        // And switching back restores the kilogram display.
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Kilograms (kg)").performClick()
        composeRule.waitForIdle()
        openProgress()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("82.5 kg").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun workoutWeightEntryInPoundsPersistsCanonicalKilograms() {
        // Display preference: pounds.
        setWeightUnit(WeightUnit.LB)
        val exercise = saveChartExercise("T6 Units ${uid()}")

        // Train → start an empty workout → add the exercise → add a set.
        composeRule.onNodeWithText("Train").performClick()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("workout_list")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        pickExerciseInSheet(exercise.name)
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_add_set_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("exercise_add_set_0").performClick()

        // Type 155 lb into the weight field — the field is in the display unit now.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("weight_field_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("weight_field_0_0", "155")
        // The debounced commit (450 ms) persists 155 lb as canonical kilograms; poll the
        // database until the write lands instead of racing the debounce.
        composeRule.awaitCondition(timeoutMillis = 15_000) {
            runBlocking {
                val session = sessionRepository().getInProgressSession()
                val row = session?.let { s ->
                    sessionRepository().getSessionExercises(s.sessionId)
                        .singleOrNull()
                        ?.let { se -> sessionRepository().getSets(se.sessionExerciseId).singleOrNull() }
                }
                row?.weightKg != null
            }
        }
        val storedWeight = runBlocking {
            val session = sessionRepository().getInProgressSession()!!
            val sessionExercise = sessionRepository().getSessionExercises(session.sessionId).single()
            sessionRepository().getSets(sessionExercise.sessionExerciseId).single().weightKg
        }
        assertTrue(
            "155 lb must persist as ≈70.3067 kg, got $storedWeight",
            storedWeight != null && Math.abs(storedWeight - 155.0 / 2.2046226218) < 0.001,
        )
        // The field itself keeps showing the entered DISPLAY value (pounds) — the stored
        // canonical kilograms are never surfaced as raw numbers in the UI.
        composeRule.waitForIdle()
        assertEquals("155", fieldText("weight_field_0_0"))
    }

    // ---- fixture + navigation helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository
    private fun bodyweightRepository() = liftLogAppUnderTest().container.bodyweightRepository
    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun setWeightUnit(unit: WeightUnit) = runBlocking {
        liftLogAppUnderTest().container.settingsRepository.setWeightUnit(unit)
    }

    private fun openProgress() {
        composeRule.onNodeWithText("Progress").performClick()
    }

    private fun nodeText(tag: String): String {
        var text = ""
        composeRule.awaitCondition {
            text = composeRule.onNodeWithTag(tag)
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                ?.firstOrNull()?.text.orEmpty()
            text.isNotEmpty()
        }
        return text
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

    private fun saveMeasurement(weightKg: Double, measuredAt: Long): BodyweightMeasurement = runBlocking {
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
        val warmup: Boolean = false,
        val completed: Boolean = true,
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

    /**
     * Narrows the shared exercise-picker sheet to [name] via its search field and taps the
     * row. Search keeps the tap unambiguous even when other tests' exercises accumulated
     * in the isolated database, and matches the picker's own search-first UX. The row is
     * matched excluding the search field — after typing, the field's own editable text also
     * contains the name and would make the click ambiguous.
     */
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

    /** Opens the exercise-progression screen for [exercise] through the Progress picker. */
    private fun openChartFor(exercise: Exercise) {
        openProgress()
        composeRule.onNodeWithTag("exercise_progress_select").performClick()
        pickExerciseInSheet(exercise.name)
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_progress_list")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
}
