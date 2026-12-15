package com.liftlog.app.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Abbreviation search in the two search surfaces: typing "rdl" in the exercise picker and in
 * the exercise library search both surface Romanian Deadlift (the alias table is keyed by the
 * frozen seed UUID, so renames cannot break it).
 */
@RunWith(AndroidJUnit4::class)
class ExerciseAliasSearchUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_alias_search")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Test
    fun pickerSearchFindsRomanianDeadliftByAbbreviation() {
        openRoutineEditorPicker()
        composeRule.setFieldText("picker_search", "rdl")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Romanian Deadlift").fetchSemanticsNodes().isNotEmpty()
        }
        // The name search itself still works unchanged.
        composeRule.setFieldText("picker_search", "romanian")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Romanian Deadlift").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun librarySearchFindsRomanianDeadliftByAbbreviation() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.scrollToText("Exercise library", containerTag = "settings_list")
        composeRule.onNodeWithText("Exercise library").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("library_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("library_search", "rdl")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Romanian Deadlift").fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- fixture + navigation helpers ----

    /** Train → New routine → name → "Add exercise" opens the picker. */
    private fun openRoutineEditorPicker() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("New routine").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("routine_name")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText(
            "routine_name",
            "Alias Search ${UUID.randomUUID().toString().take(8)}",
        )
        composeRule.onNodeWithText("Add exercise").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}