package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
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
import org.junit.AfterClass
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The added-exercise focus choreography: after the picker's setup step confirms, the workout
 * list clears the previous focus, scrolls to the new card, and focuses the card's FIRST input
 * — the weight field for a weighted exercise, the reps dropdown for a bodyweight reps-only
 * one. Adding a second exercise moves the focus to the new card and leaves the previous one.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseAddedFocusUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_added_focus")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** LiftLog allows one in-progress workout at a time — start every test clean. */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
        }
    }

    @Test
    fun addedWeightedExerciseFocusesItsWeightField() {
        val name = "Focus Bench ${UUID.randomUUID().toString().take(8)}"
        saveWeightedExercise(name)
        startEmptyWorkoutViaRepo()
        openTrainAndResumeWorkout()

        addExerciseThroughPicker("Focus Bench", name)

        // The new card is scrolled into view and its weight field holds the focus.
        composeRule.awaitCondition { isNodeFocused("exercise_weight_all_0") }
        composeRule.onNodeWithTag("exercise_weight_all_0").assertIsDisplayed()
    }

    @Test
    fun addedBodyweightExerciseFocusesItsRepsDropdown() {
        // The built-in Push-up is bodyweight-only reps: no weight field, the reps dropdown
        // is the first (and only) input.
        startEmptyWorkoutViaRepo()
        openTrainAndResumeWorkout()

        addExerciseThroughPicker("Push", "Push-up")

        composeRule.awaitCondition { isNodeFocused("exercise_reps_all_0") }
        composeRule.onNodeWithTag("exercise_reps_all_0").assertIsDisplayed()
    }

    @Test
    fun focusMovesToTheNewCardAndLeavesThePreviousOne() {
        val first = "Focus A ${UUID.randomUUID().toString().take(8)}"
        val second = "Focus B ${UUID.randomUUID().toString().take(8)}"
        saveWeightedExercise(first)
        saveWeightedExercise(second)
        startEmptyWorkoutViaRepo()
        openTrainAndResumeWorkout()

        addExerciseThroughPicker("Focus A", first)
        composeRule.awaitCondition { isNodeFocused("exercise_weight_all_0") }

        // Same workout, second add — the focus moves to the new card.
        addExerciseThroughPicker("Focus B", second)
        composeRule.awaitCondition { isNodeFocused("exercise_weight_all_1") }
        assertFalse(
            "The previous card's field must not keep focus",
            isNodeFocused("exercise_weight_all_0"),
        )
    }

    @Test
    fun addedTimedExerciseFocusesItsDurationField() {
        // A timed, no-load exercise: no weight field and no reps dropdown — the duration
        // field is the card's FIRST (and only) input. The query differs from the row text so
        // the picker's search field never collides with the row it must tap.
        val name = "Focus Timed ${UUID.randomUUID().toString().take(8)}"
        saveTimedExercise(name)
        startEmptyWorkoutViaRepo()
        openTrainAndResumeWorkout()

        addExerciseThroughPicker("Focus Timed", name)

        composeRule.awaitCondition { isNodeFocused("exercise_duration_all_0") }
        composeRule.onNodeWithTag("exercise_duration_all_0").assertIsDisplayed()
    }

    @Test
    fun recreatingTheActivityDoesNotJumpFocusBackToTheAddedExercise() {
        // The workout already holds a first exercise when the second is added, so the
        // added exercise is not the first input: the framework's initial-focus pass on
        // recreation may land on the first exercise's input, but the add-exercise focus
        // event must not replay and re-focus the added (second) exercise's input.
        val firstName = "Focus Recreate First ${UUID.randomUUID().toString().take(8)}"
        val secondName = "Focus Recreate Second ${UUID.randomUUID().toString().take(8)}"
        saveWeightedExercise(firstName)
        saveWeightedExercise(secondName)
        startEmptyWorkoutViaRepo()
        openTrainAndResumeWorkout()

        addExerciseThroughPicker("Focus Recreate First", firstName)
        composeRule.awaitCondition { isNodeFocused("exercise_weight_all_0") }

        addExerciseThroughPicker("Focus Recreate Second", secondName)
        composeRule.awaitCondition { isNodeFocused("exercise_weight_all_1") }

        // Move the focus off the added card: the session notes field takes it.
        composeRule.scrollUntilVisible("session_notes", "workout_list")
        composeRule.onNodeWithTag("session_notes").performClick()
        composeRule.awaitCondition { !isNodeFocused("exercise_weight_all_1") }

        // Scroll back to the top so the first exercise's input is the first focusable
        // input the framework can land on when the window re-attaches after recreation.
        // With the list scrolled to the notes, the added card is the first composed
        // input and the framework's initial-focus pass would take it — that would say
        // nothing about the one-shot event. At the top, only a replayed event can
        // move focus to the added (second) exercise.
        composeRule.onNodeWithTag("workout_list").performScrollToIndex(0)
        composeRule.awaitCondition { !isNodeFocused("exercise_weight_all_1") }

        // Recreate the activity: the workout route is restored from the database. The
        // one-shot add-exercise event from before recreation must not be replayed.
        composeRule.runOnUiThread { composeRule.activity.recreate() }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_weight_all_1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertFalse(
            "Recreation must not replay the add-exercise focus to the added exercise",
            isNodeFocused("exercise_weight_all_1"),
        )
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun startEmptyWorkoutViaRepo() {
        runBlocking {
            sessionRepository().startEmptyWorkout("Empty workout", System.currentTimeMillis())
        }
    }

    private fun openTrainAndResumeWorkout() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
    }

    /** Picker → search [query] → pick [rowText] → confirm the setup step (already in workout). */
    private fun addExerciseThroughPicker(query: String, rowText: String) {
        // The workout screen loads asynchronously; its list only composes once loaded.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.scrollUntilVisible("add_exercise_button", "workout_list")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.pickExerciseFromOpenPicker(query, rowText)
        composeRule.confirmExerciseSetup()
    }

    private fun saveWeightedExercise(name: String): Exercise = runBlocking {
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

    /** A timed, bodyweight-only exercise — duration is its only recorded channel. */
    private fun saveTimedExercise(name: String): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CORE,
                equipment = null,
                exerciseType = ExerciseType.BODYWEIGHT_ONLY,
                loadMode = LoadMode.BODYWEIGHT_ONLY,
                measurementMode = MeasurementMode.DURATION,
                weightConvention = WeightConvention.NONE,
                defaultRepMin = null,
                defaultRepMax = null,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }

    /** Whether the tagged node currently reports focused semantics (false when not composed). */
    private fun isNodeFocused(tag: String): Boolean = runCatching {
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.Focused] == true
    }.getOrDefault(false)
}