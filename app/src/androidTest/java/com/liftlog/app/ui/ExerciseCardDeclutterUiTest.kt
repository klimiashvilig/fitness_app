package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import com.liftlog.app.domain.model.tracksWeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The decluttered exercise card: ONE aggregate line (the status line) in BOTH card modes,
 * the adjust icon as the only per-exercise control entry point, and the old card controls
 * gone — no header aggregate line, no summary-mode "Add set"/"Add warm-up set", no
 * "No weights" switch row. The status line keeps the failed count.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseCardDeclutterUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_card_declutter")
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
    fun summaryModeShowsTheStatusLineAndAdjustIconWithoutTheOldCardControls() {
        val exercise = saveExercise("Declutter Summary ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise, workingSets = 2)
        openWorkout(session.sessionId)

        // The card keeps: title, "All N sets" row, the ONE status line, the adjust icon and
        // the individual-sets toggle.
        composeRule.onNodeWithTag("exercise_name_0").assertIsDisplayed()
        composeRule.onNodeWithTag("exercise_all_sets_0").assertTextContains("All 2 sets")
        composeRule.onNodeWithTag("exercise_adjust_0").assertIsDisplayed()
        composeRule.onNodeWithTag("exercise_adjust_0")
            .assertContentDescriptionContains("Adjust exercise")
        assertEquals("0 of 2 sets logged", statusText(0))
        composeRule.onNodeWithText("Show individual sets").assertIsDisplayed()

        // The old card controls are gone: the header aggregate line, the summary-mode set
        // buttons and the no-weights switch row (asserted on the removed tags).
        composeRule.onNodeWithTag("exercise_summary_0").assertDoesNotExist()
        composeRule.onNodeWithTag("exercise_add_set_0").assertDoesNotExist()
        composeRule.onNodeWithTag("exercise_add_warmup_0").assertDoesNotExist()
        composeRule.onNodeWithTag("exercise_no_weights_0").assertDoesNotExist()
        composeRule.onNodeWithTag("exercise_no_weights_row_0").assertDoesNotExist()
    }

    @Test
    fun individualModeKeepsTheSetControlsTheSingleStatusLineAndTheAdjustIcon() {
        val exercise = saveExercise("Declutter Individual ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise, workingSets = 2)
        openWorkout(session.sessionId)
        composeRule.expandSets(0)

        composeRule.onNodeWithText("Hide individual sets").assertIsDisplayed()
        // Asserted BEFORE any list scrolling: on short screens the scroll to "Add set"
        // would push the card's top rows out of the viewport.
        composeRule.onNodeWithTag("exercise_adjust_0").assertIsDisplayed()
        composeRule.onNodeWithTag("set_row_0_0").assertIsDisplayed()
        composeRule.onNodeWithTag("set_row_0_1").assertIsDisplayed()
        composeRule.onNodeWithTag("exercise_add_warmup_0").assertIsDisplayed()
        composeRule.scrollUntilVisible("exercise_add_set_0", "workout_list")
        composeRule.onNodeWithTag("exercise_add_set_0").assertIsDisplayed()
        // The ONE status line — in both modes, and exactly one per exercise.
        assertEquals(1, composeRule.onAllNodesWithTag("exercise_status_0").fetchSemanticsNodes().size)
        assertEquals("0 of 2 sets logged", statusText(0))
        // The header aggregate line stays gone in the expanded view too.
        composeRule.onNodeWithTag("exercise_summary_0").assertDoesNotExist()
    }

    @Test
    fun statusLineKeepsTheFailedCount() {
        val exercise = saveExercise("Declutter Failed ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise, workingSets = 0)
        val sessionExerciseId = sessionExerciseId(session)
        // Two logged sets BELOW their 8–12 target: both failed, both logged.
        seedWorkingSets(sessionExerciseId, weightKg = 40.0, reps = 5, targetMin = 8, targetMax = 12, count = 2)
        openWorkout(session.sessionId)

        composeRule.awaitCondition { statusText(0) == "2 of 2 sets logged · 2 below target" }
    }

    // ---- helpers ----

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun statusText(exerciseIndex: Int): String {
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_status_$exerciseIndex")
                .fetchSemanticsNodes().isNotEmpty()
        }
        return composeRule.onNodeWithTag("exercise_status_$exerciseIndex")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .firstOrNull()?.text.orEmpty()
    }

    /** Starts a workout with one exercise carrying [workingSets] empty working sets. */
    private fun startWorkoutWithExercise(exercise: Exercise, workingSets: Int) = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Declutter ${uid()}", System.currentTimeMillis())
        sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        val sessionExerciseId = sessionRepository().getSessionExercises(session.sessionId).single()
            .sessionExerciseId
        repeat(workingSets) { index ->
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(set.copy(setNumber = index + 1))
        }
        session
    }

    /** Seeds [count] working sets logging [weightKg] + [reps] against a [targetMin]–[targetMax] range. */
    private fun seedWorkingSets(
        sessionExerciseId: String,
        weightKg: Double,
        reps: Int,
        targetMin: Int,
        targetMax: Int,
        count: Int,
    ) = runBlocking {
        repeat(count) { index ->
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(
                    setNumber = index + 1,
                    weightKg = weightKg,
                    weightUnit = WeightUnit.KG,
                    actualReps = reps,
                    targetRepMin = targetMin,
                    targetRepMax = targetMax,
                ),
            )
        }
    }

    private fun sessionExerciseId(session: com.liftlog.app.domain.model.WorkoutSession) = runBlocking {
        sessionRepository().getSessionExercises(session.sessionId).single().sessionExerciseId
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
