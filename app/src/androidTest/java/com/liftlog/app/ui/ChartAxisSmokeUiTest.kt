package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performClick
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
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Smoke coverage for the axis fix: a chart with data renders (the chart host and the
 * range-summary line are present), and the summary keeps its established "dates · y-range
 * with unit" text — the axis change moved labels onto the canvas only.
 */
@RunWith(AndroidJUnit4::class)
class ChartAxisSmokeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_chart_axis")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Test
    fun weightChartRendersWithSummaryUnchanged() {
        val exercise = saveExercise("UI Axis ${UUID.randomUUID().toString().take(8)}")
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        runBlocking {
            for (i in 0 until 6) {
                val startedAt = now - (6 - i) * day
                val session = sessionRepository().startEmptyWorkout("UI Axis S$i", startedAt)
                val sessionExercise = sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
                val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
                sessionRepository().saveSet(
                    set.copy(
                        weightKg = 100.0 + i,
                        actualReps = 8,
                        targetRepMin = 8,
                        targetRepMax = 10,
                    ),
                )
                sessionRepository().completeSession(session.sessionId, startedAt + 3_600_000)
            }
        }

        composeRule.onNodeWithText("Progress").performClick()
        composeRule.onNodeWithTag("exercise_progress_select").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("picker_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_list").performScrollToNode(
            androidx.compose.ui.test.hasText(exercise.name),
        )
        composeRule.onNodeWithText(exercise.name).performClick()

        // The chart renders with data...
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("liftlog_chart").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("liftlog_chart").assertIsDisplayed()
        // ...and the summary line keeps its established text shape (dates · "min kg – max kg").
        composeRule.awaitCondition {
            val text = composeRule.onNodeWithTag("chart_range_summary")
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .first()
                .text
            text.contains(" kg") && text.contains("–")
        }
        val summary = composeRule.onNodeWithTag("chart_range_summary")
            .fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            .first()
            .text
        assertTrue("Summary must state the range once with the unit: $summary", summary.endsWith("kg"))
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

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