package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Navigation and editing conventions: saving an editor returns to the screen that opened it
 * and shows a one-shot confirmation there; leaving an editor with unsaved changes confirms
 * first (top-bar back AND system back), a clean draft leaves silently, and a successful save
 * never prompts. The confirmation is not repeated after the activity is recreated.
 */
@RunWith(AndroidJUnit4::class)
class EditorNavigationGuardUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_editor_nav")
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
            routineRepository().getRoutines().forEach { routineRepository().deleteRoutine(it.routineId) }
        }
    }

    // ---- routine editor ----

    @Test
    fun createRoutineReturnsToTheOriginWithOneTimeConfirmation() {
        val name = "UI NavCreate ${uid()}"
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()

        // Back on the Train screen (the origin) with the confirmation shown once.
        composeRule.awaitText("New routine")
        composeRule.awaitText("Routine created")
        composeRule.awaitText(name)
    }

    @Test
    fun editSaveReturnsToTheOriginWithRoutineSaved() {
        val name = "UI NavEdit ${uid()}"
        val routine = createRoutine(name)

        openTrain()
        composeRule.onNodeWithText(name).performClick()
        composeRule.awaitText("Edit routine")
        val renamed = "$name renamed"
        composeRule.setFieldText("routine_name", renamed)
        composeRule.scrollToText("Save changes", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Save changes").performClick()

        composeRule.awaitText("New routine")
        composeRule.awaitText("Routine saved")
        composeRule.awaitText(renamed)
        val persisted = runBlocking { routineRepository().getRoutine(routine.routineId) }
        assertEquals(renamed, persisted?.name)
    }

    @Test
    fun failedSaveStaysOnTheEditor() {
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()

        // The blank-name error shows and the editor stays put.
        composeRule.awaitText("Routine name must not be blank")
        composeRule.onNodeWithText("New routine").assertIsDisplayed()
    }

    @Test
    fun dirtyBackShowsTheDialogAndKeepEditingPreservesTheDraft() {
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", "Draft edit")
        composeRule.onNodeWithContentDescription("Back").performClick()

        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("You have unsaved changes.").assertIsDisplayed()
        composeRule.onNodeWithText("Keep editing").performClick()

        // Still on the editor, edit intact.
        composeRule.onNodeWithText("New routine").assertIsDisplayed()
        assertEquals("Draft edit", fieldText("routine_name"))
    }

    @Test
    fun systemBackBehavesLikeTheTopBarBack() {
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", "Draft via gesture")
        // The system back gesture routes through the activity's back dispatcher — the same
        // path the Compose BackHandler listens on.
        composeRule.runOnIdle {
            (composeRule.activity as androidx.activity.ComponentActivity)
                .onBackPressedDispatcher
                .onBackPressed()
        }

        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Discard").performClick()
        composeRule.onNodeWithText("New routine").assertIsDisplayed()
    }

    @Test
    fun discardLeavesWithoutPersistingAnything() {
        val name = "UI NavDiscard ${uid()}"
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Discard").performClick()

        composeRule.onNodeWithText("New routine").assertIsDisplayed()
        val routines = runBlocking { routineRepository().getRoutines() }
        assertTrue("A discarded draft must never persist", routines.none { it.name == name })
    }

    @Test
    fun cleanDraftLeavesWithoutAPrompt() {
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        // No edits at all: back leaves immediately, no dialog.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.onNodeWithText("New routine").assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithText("Discard changes?").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun confirmationIsNotRepeatedAfterTheActivityIsRecreated() {
        val name = "UI NavRotate ${uid()}"
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()
        composeRule.awaitText("Routine created")

        // Recreation happens on the instrumentation thread (ActivityScenario forbids the main
        // thread); the shell-level confirmation is not saved state, so it never replays.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        // The shell-level confirmation is not saved state: recreation never replays it.
        composeRule.waitUntil(timeoutMillis = 3_000) {
            composeRule.onAllNodesWithText("Routine created").fetchSemanticsNodes().isEmpty()
        }
        val persisted = runBlocking {
            routineRepository().getRoutines().firstOrNull { it.name == name }
        }
        assertTrue("The routine itself still persists", persisted != null)
    }

    // ---- exercise editor ----

    @Test
    fun exerciseEditorGuardsUnsavedChangesAndReturnsToItsOrigin() {
        val name = "UI NavExercise ${uid()}"
        openExerciseLibrary()
        composeRule.onNodeWithText("New custom exercise").performClick()
        composeRule.awaitText("New exercise")
        composeRule.setFieldText("exercise_name", name)

        // Dirty exit confirms; Discard leaves without saving.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Keep editing").performClick()
        assertEquals(name, fieldText("exercise_name"))
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Discard").performClick()
        composeRule.onNodeWithText("New custom exercise").assertIsDisplayed()
        val exercises = runBlocking {
            exerciseRepository().getExercises(includeArchived = true)
        }
        assertTrue(exercises.none { it.name == name })

        // A successful save returns to the origin with the confirmation there.
        composeRule.onNodeWithText("New custom exercise").performClick()
        composeRule.awaitText("New exercise")
        composeRule.setFieldText("exercise_name", name)
        composeRule.scrollToText("Create exercise", containerTag = "exercise_editor_list")
        composeRule.onNodeWithText("Create exercise").performClick()
        composeRule.awaitText("New custom exercise")
        composeRule.awaitText("Exercise saved")
        val saved = runBlocking {
            exerciseRepository().getExercises(includeArchived = true).firstOrNull { it.name == name }
        }
        assertTrue(saved != null)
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
    }

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    private fun openExerciseLibrary() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.scrollToText("Exercise library", containerTag = "settings_list")
        composeRule.onNodeWithText("Exercise library").performClick()
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text
}