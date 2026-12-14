package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.WorkoutRoutine
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.After
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The bottom-bar unsaved-changes gate: tapping another tab while an editor holds unsaved
 * changes confirms first (the shared dialog); "Keep editing" leaves everything as is,
 * "Discard" pops the editor entry and lands on the tapped tab with no stale draft behind.
 * A clean editor — or any non-editor screen — switches tabs immediately, and a successful
 * save never prompts.
 */
@RunWith(AndroidJUnit4::class)
class TabSwitchGuardUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_tab_switch_guard")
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
            routineRepository().getRoutines().forEach { routineRepository().deleteRoutine(it.routineId) }
        }
    }

    // Never leave an editor open between tests: a dirty draft would gate the next test's
    // own tab taps (and a popped editor must not linger in the back stack).
    @After
    fun leaveAnyOpenEditor() {
        val editorOpen =
            composeRule.onAllNodesWithTag("routine_name").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("exercise_name").fetchSemanticsNodes().isNotEmpty()
        if (editorOpen) {
            systemBack()
            runCatching { composeRule.onNodeWithText("Discard").performClick() }
            composeRule.waitForIdle()
        }
    }

    @Test
    fun dirtyRoutineEditorPromptsBeforeTheTabSwitch() {
        val name = createRoutine("TabGuard routine ${uid()}")
        openRoutineEditor(name)
        composeRule.setFieldText("routine_name", "$name dirty")

        composeRule.onNodeWithText("History").performClick()

        composeRule.awaitText("Discard changes?")
        // The tab did NOT change: the editor is still on screen with the edit intact.
        composeRule.onNodeWithText("Edit routine").assertIsDisplayed()
        assertEquals("$name dirty", fieldText("routine_name"))
        composeRule.onNodeWithText("Keep editing").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Discard changes?").fetchSemanticsNodes().isEmpty()
        }
        // Keep editing: still on the editor, draft untouched.
        composeRule.onNodeWithText("Edit routine").assertIsDisplayed()
        assertEquals("$name dirty", fieldText("routine_name"))
    }

    @Test
    fun discardPopsTheEditorAndLandsOnTheTappedTab() {
        val name = createRoutine("TabGuard discard ${uid()}")
        openRoutineEditor(name)
        composeRule.setFieldText("routine_name", "$name unsaved")

        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Discard").performClick()

        // Landed on the tapped tab (empty History), editor gone.
        composeRule.awaitText("No completed workouts yet")
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("routine_name").fetchSemanticsNodes().isEmpty()
        }
        // Nothing persisted; going back does NOT reopen a stale draft — the next screen is
        // the Train tab, never the popped editor.
        val persisted = runBlocking { routineRepository().getRoutine(routineIdFor(name)) }
        assertEquals(name, persisted?.name)
        systemBack()
        composeRule.awaitText("New routine")
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("routine_name").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun cleanRoutineEditorSwitchesTabsWithoutAPrompt() {
        val name = createRoutine("TabGuard clean ${uid()}")
        openRoutineEditor(name)

        composeRule.onNodeWithText("History").performClick()

        composeRule.awaitText("No completed workouts yet")
        assertTrue(
            "A clean editor must never prompt",
            composeRule.onAllNodesWithText("Discard changes?").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun dirtyExerciseEditorPromptsAndDiscardLeavesNoDraft() {
        val name = "TabGuard exercise ${uid()}"
        openExerciseLibrary()
        composeRule.onNodeWithText("New custom exercise").performClick()
        composeRule.awaitText("New exercise")
        composeRule.setFieldText("exercise_name", name)

        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitText("Discard changes?")
        // Keep editing keeps the draft.
        composeRule.onNodeWithText("Keep editing").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Discard changes?").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(name, fieldText("exercise_name"))

        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Discard").performClick()
        composeRule.awaitText("No completed workouts yet")
        val exercises = runBlocking {
            exerciseRepository().getExercises(includeArchived = true)
        }
        assertTrue("A discarded draft must never persist", exercises.none { it.name == name })
    }

    @Test
    fun saveThenTabSwitchShowsNoDialog() {
        val name = createRoutine("TabGuard saved ${uid()}")
        openRoutineEditor(name)
        composeRule.setFieldText("routine_name", "$name saved")
        composeRule.scrollToText("Save changes", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Save changes").performClick()
        composeRule.awaitText("Routine saved")

        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitText("No completed workouts yet")
        assertTrue(
            "A saved editor must never prompt",
            composeRule.onAllNodesWithText("Discard changes?").fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- helpers ----

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun routineRepository() = liftLogAppUnderTest().container.routineRepository

    private fun exerciseRepository() = liftLogAppUnderTest().container.exerciseRepository

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun createRoutine(name: String) = runBlocking {
        routineRepository().createRoutineWithExercises(
            WorkoutRoutine("", name, null, 0L, 0L),
            emptyList(),
        )
        name
    }

    private fun routineIdFor(name: String): String = runBlocking {
        routineRepository().getRoutines().first { it.name == name }.routineId
    }

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    private fun openRoutineEditor(name: String) {
        openTrain()
        composeRule.awaitText(name)
        composeRule.onNodeWithText(name).performClick()
        composeRule.awaitText("Edit routine")
    }

    private fun openExerciseLibrary() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.scrollToText("Exercise library", containerTag = "settings_list")
        composeRule.onNodeWithText("Exercise library").performClick()
    }

    private fun systemBack() {
        composeRule.runOnIdle {
            (composeRule.activity as androidx.activity.ComponentActivity)
                .onBackPressedDispatcher
                .onBackPressed()
        }
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text
}