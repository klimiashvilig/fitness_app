package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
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
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Aborting and discarding unfinished workouts: the live workout's overflow menu
 * (`workout_options` → `workout_abort`), the destructive confirmation, the resume card's
 * Discard action, and the guarantees around them — the workout and every set it holds are
 * deleted for good, the "Workout aborted" confirmation survives the route pop, invalid text
 * never blocks an abort (nothing is being saved), a cancelled dialog changes nothing, and a
 * finished or completed session never offers the menu at all.
 */
@RunWith(AndroidJUnit4::class)
class WorkoutAbortUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_abort")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** One in-progress workout is allowed at a time — every test starts from a clean slate. */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
        }
    }

    @Test
    fun abortFromOverflowMenuDeletesTheWorkout() {
        startEmptyWorkoutViaRepo()
        openWorkoutFromResumeCard()

        composeRule.onNodeWithTag("workout_options").performClick()
        composeRule.onNodeWithTag("workout_abort").performClick()
        composeRule.onNodeWithTag("workout_abort_confirm").performClick()

        // Back on Train: the confirmation rode the pop, and the resume card is gone.
        composeRule.awaitText("Workout aborted")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("no_active_workout").fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(inProgressSession())
        assertEquals(0, runBlocking { sessionRepository().getSessions().size })
    }

    @Test
    fun cancelAbortKeepsTheWorkout() {
        startEmptyWorkoutViaRepo()
        openWorkoutFromResumeCard()

        composeRule.onNodeWithTag("workout_options").performClick()
        composeRule.onNodeWithTag("workout_abort").performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        // Still in the workout, and the session is untouched.
        composeRule.onNodeWithTag("workout_options").assertIsDisplayed()
        assertNotNull(inProgressSession())
        assertEquals(1, runBlocking { sessionRepository().getSessions().size })
    }

    @Test
    fun abortIsNotBlockedByInvalidText() {
        // Uncommittable text blocks finish/exit — it must NEVER block an abort: the user is
        // throwing the workout away, nothing is being saved.
        val exercise = saveWeightedExercise()
        runBlocking {
            val started = sessionRepository().startEmptyWorkout("Abort bench", System.currentTimeMillis())
            sessionRepository().addExerciseWithSets(
                started.sessionId,
                exercise.exerciseId,
                ExerciseSetupPlan(setCount = 1, targetRepMin = null, targetRepMax = null, targetDurationMinSeconds = null, targetDurationMaxSeconds = null),
            )
        }
        openWorkoutFromResumeCard()

        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_weight_all_0").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("exercise_weight_all_0", "abc")
        composeRule.onNodeWithTag("workout_options").performClick()
        composeRule.onNodeWithTag("workout_abort").performClick()
        composeRule.onNodeWithTag("workout_abort_confirm").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("no_active_workout").fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(inProgressSession())
        assertEquals(0, runBlocking { sessionRepository().getSessions().size })
    }

    @Test
    fun discardFromResumeCardDeletesTheWorkout() {
        startEmptyWorkoutViaRepo()
        openTrain()

        composeRule.onNodeWithTag("discard_workout").performClick()
        composeRule.onNodeWithTag("discard_workout_confirm").performClick()

        // The confirmation is the card disappearing: no unfinished workout is left anywhere.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("no_active_workout").fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(inProgressSession())
        assertEquals(0, runBlocking { sessionRepository().getSessions().size })
    }

    @Test
    fun finishedWorkoutHidesTheOverflowMenu() {
        startEmptyWorkoutViaRepo()
        openWorkoutFromResumeCard()

        composeRule.onNodeWithTag("finish_workout").performClick()

        // The summary replaces the editor: the abort menu is gone — a finished workout is not
        // abortable from here — and the session survived as completed.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_options").fetchSemanticsNodes().isEmpty()
        }
        val sessions = runBlocking { sessionRepository().getSessions() }
        assertEquals(1, sessions.size)
        assertNotNull(sessions.single().completedAt)
    }

    @Test
    fun completedWorkoutEditorHasNoOverflowMenu() {
        // The History-tab editor for a COMPLETED session must never offer the abort menu.
        val exercise = saveWeightedExercise()
        val sessionId = runBlocking {
            val session = sessionRepository().startEmptyWorkout("Done ${UUID.randomUUID().toString().take(8)}", 1_000_000L)
            sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
            sessionRepository().completeSession(session.sessionId, 1_600_000L)
            session.sessionId
        }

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

        assertTrue(
            "A completed session's editor must not offer the abort menu",
            composeRule.onAllNodesWithTag("workout_options").fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    private fun startEmptyWorkoutViaRepo() {
        runBlocking {
            sessionRepository().startEmptyWorkout("Empty workout", System.currentTimeMillis())
        }
    }

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    private fun openWorkoutFromResumeCard() {
        openTrain()
        // The resume card lands with the async refresh — wait for it before clicking.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_options").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun saveWeightedExercise(): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "Abort Bench ${UUID.randomUUID().toString().take(8)}",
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