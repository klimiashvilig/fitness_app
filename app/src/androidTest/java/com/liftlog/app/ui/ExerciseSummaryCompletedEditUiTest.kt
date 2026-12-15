package com.liftlog.app.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import com.liftlog.app.domain.model.tracksWeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The exercise-level summary row on the edit-completed-session path: a uniform completed
 * session opens collapsed (nothing is hidden), a mixed one opens expanded so stored data is
 * never hidden behind the summary row.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseSummaryCompletedEditUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_summary_completed")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Test
    fun uniformCompletedSessionOpensCollapsedForEditing() {
        val exercise = saveExercise("Summary Done ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val sessionId = seedCompletedSession(exercise, weights = listOf(40.0, 40.0))
        openEditorFor(sessionId)

        assertTrue(
            "A uniform completed session must open collapsed",
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun mixedCompletedSessionOpensExpandedForEditing() {
        val exercise = saveExercise("Summary DoneMixed ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val sessionId = seedCompletedSession(exercise, weights = listOf(40.0, 60.0))
        openEditorFor(sessionId)

        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("set_row_0_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- helpers ----

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    /** A COMPLETED session with the given working-set weights (all logged with 8 reps). */
    private fun seedCompletedSession(exercise: Exercise, weights: List<Double>): String = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Summary done ${uid()}", 1_000_000L)
        sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        val sessionExercise = sessionRepository().getSessionExercises(session.sessionId).single()
        weights.forEachIndexed { index, weightKg ->
            val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(setNumber = index + 1, weightKg = weightKg, weightUnit = com.liftlog.app.domain.model.WeightUnit.KG, actualReps = 8),
            )
        }
        sessionRepository().completeSession(session.sessionId, 1_600_000L)
        session.sessionId
    }

    /** History → the session's row → its editor; waits until the exercise card is composed. */
    private fun openEditorFor(sessionId: String) {
        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("history_row_$sessionId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("history_row_$sessionId").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("detail_edit").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("detail_edit").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_row_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun saveExercise(name: String, loadMode: LoadMode): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = loadMode,
                measurementMode = MeasurementMode.REPS,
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