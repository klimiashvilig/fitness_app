package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Naming workouts: the "Start empty workout" dialog (placeholder default, 60-character cap,
 * blank falls back to "Empty workout") and the live workout's "Rename workout" overflow
 * action (prefilled dialog; the title and the stored session name follow the new name).
 */
@RunWith(AndroidJUnit4::class)
class WorkoutNameUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_workout_name")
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
    fun startDialogNamesTheWorkout() {
        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog("Leg day")

        // The workout opens under the typed name — title and stored session both.
        composeRule.awaitText("Leg day")
        assertEquals("Leg day", inProgressSession()!!.sessionName)
    }

    @Test
    fun blankNameStartsTheDefaultEmptyWorkout() {
        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        // Confirm without typing: the placeholder default is the name.
        composeRule.confirmWorkoutNameDialog()

        composeRule.awaitText("Empty workout")
        assertEquals("Empty workout", inProgressSession()!!.sessionName)
    }

    @Test
    fun renameFromOverflowMenuUpdatesTitleAndDatabase() {
        runBlocking {
            sessionRepository().startEmptyWorkout("Original name", System.currentTimeMillis())
        }
        openTrain()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_options").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("workout_options").performClick()
        composeRule.onNodeWithTag("workout_rename").performClick()
        // The dialog opens prefilled with the current name.
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("workout_name_input")
                .fetchSemanticsNode().config[SemanticsProperties.EditableText].toString()
                .contains("Original name")
        }
        composeRule.setFieldText("workout_name_input", "Renamed legs")
        composeRule.onNodeWithTag("workout_name_confirm").performClick()

        composeRule.awaitText("Renamed legs")
        assertEquals("Renamed legs", inProgressSession()!!.sessionName)
    }

    @Test
    fun nameDialogCapsInputAt60Characters() {
        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()

        composeRule.onNodeWithTag("workout_name_input").performTextInput("x".repeat(70))
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("workout_name_input")
                .fetchSemanticsNode().config[SemanticsProperties.EditableText].length == 60
        }
        // Cancel leaves no session behind.
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_name_confirm").fetchSemanticsNodes().isEmpty()
        }
        assertNull(inProgressSession())
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }
}