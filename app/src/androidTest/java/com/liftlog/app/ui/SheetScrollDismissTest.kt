package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Scrolling a sheet's content must never be read as "dismiss the sheet": the scrollable
 * bottom sheets (exercise picker, add-exercise setup, bodyweight editor, routine slot defaults)
 * run with body-drag dismissal disabled. Dismissal stays available via the visible Close
 * button, a scrim tap, and system back.
 */
@RunWith(AndroidJUnit4::class)
class SheetScrollDismissTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_sheet_scroll")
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
            val sessions = sessionRepository()
            sessions.getSessions().forEach { sessions.deleteSession(it.sessionId) }
        }
    }

    // ---- exercise picker ----

    @Test
    fun pickerDownwardSwipeAtScrollTopKeepsTheSheetOpen() {
        openWorkoutPicker()
        // The list starts at its top: a downward drag inside it must not move or dismiss.
        composeRule.onNodeWithTag("picker_list").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("picker_search").assertIsDisplayed()
        composeRule.onNodeWithText("Bench Press").assertIsDisplayed()
    }

    @Test
    fun pickerScrollsDownAndBackUpWithoutDismissing() {
        openWorkoutPicker()
        val list = composeRule.onNodeWithTag("picker_list")
        // A fixed row's position is the scroll probe: scroll down, then back to the top.
        val benchTop = composeRule.onAllNodes(hasText("Bench Press"))
            .fetchSemanticsNodes()
            .firstOrNull()
            ?.boundsInWindow
            ?.top
        list.performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("picker_search").assertIsDisplayed()
        list.performTouchInput { swipeDown() }
        list.performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("picker_search").assertIsDisplayed()
        if (benchTop != null) {
            val nowTop = composeRule.onAllNodes(hasText("Bench Press"))
                .fetchSemanticsNodes()
                .first()
                .boundsInWindow
                .top
            assertTrue(
                "The list must be back at its top (Bench Press was at $benchTop, now $nowTop)",
                kotlin.math.abs(benchTop - nowTop) < 2f,
            )
        }
    }

    @Test
    fun pickerClosesViaCloseButtonScrimAndBack() {
        // One workout serves all three dismissal cycles; the picker is re-opened each time.
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")

        // Close button.
        openPickerFromWorkout()
        composeRule.onNodeWithTag("picker_close").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("picker_search").fetchSemanticsNodes().isEmpty()
        }

        // Scrim tap — the scrim is a semantics node ("Close sheet") carrying the
        // click-to-dismiss action; invoking it exercises the real scrim dismissal.
        openPickerFromWorkout()
        composeRule.onNodeWithContentDescription("Close sheet").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("picker_search").fetchSemanticsNodes().isEmpty()
        }

        // System back.
        openPickerFromWorkout()
        composeRule.runOnIdle {
            (composeRule.activity as androidx.activity.ComponentActivity)
                .onBackPressedDispatcher
                .onBackPressed()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("picker_search").fetchSemanticsNodes().isEmpty()
        }
    }

    // ---- add-exercise setup sheet ----

    @Test
    fun setupSheetKeepsOpenOnContentDragAndClosesViaClose() {
        openWorkoutPicker()
        composeRule.onNodeWithText("Bench Press").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("exercise_setup_sheet").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("setup_confirm").assertIsDisplayed()
        composeRule.onNodeWithTag("setup_close").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isEmpty()
        }
    }

    // ---- bodyweight editor ----

    @Test
    fun bodyweightSheetKeepsOpenOnContentDragAndClosesViaClose() {
        composeRule.onNodeWithText("Progress").performClick()
        composeRule.scrollUntilVisible("bodyweight_add", "progress_list")
        composeRule.onNodeWithTag("bodyweight_add").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_editor")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bodyweight_editor").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bodyweight_editor").assertIsDisplayed()
        composeRule.onNodeWithTag("bodyweight_editor_close").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_editor")).fetchSemanticsNodes().isEmpty()
        }
    }

    // ---- routine slot defaults sheet ----

    @Test
    fun slotSheetKeepsOpenOnContentDragAndClosesViaClose() {
        val name = "UI SheetSlot ${UUID.randomUUID().toString().take(8)}"
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        composeRule.onNodeWithText("Add exercise").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker("bench", "Bench Press")
        composeRule.awaitText("3 sets")
        composeRule.onNodeWithTag("slot_tune_0").performClick()
        composeRule.awaitText("Exercise defaults")
        composeRule.onNodeWithTag("slot_defaults_sheet").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        // The sheet survived the content drag (the Apply button may sit below the fold on the
        // small viewport — the sheet's presence is the assertion).
        composeRule.onNodeWithTag("slot_defaults_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("slot_sheet_close").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("slot_defaults_sheet")).fetchSemanticsNodes().isEmpty()
        }
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun openWorkoutPicker() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
        openPickerFromWorkout()
    }

    /** Opens the picker from the workout screen that is already showing. */
    private fun openPickerFromWorkout() {
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}