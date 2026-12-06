package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 3 UI coverage for the exercise library's primary browse/create/edit flows
 * (plan §6.1/§6.2), running against an isolated encrypted test database (see
 * [UiTestSupport]). Real persisted data end-to-end: seeded catalog visibility, search +
 * category filtering composing, custom-exercise creation, edit + archive visibility, and
 * the built-in rename-only management rule.
 *
 * Design notes:
 * - The list is a LazyColumn: rows far down the alphabetical list are NOT composed on small
 *   screens (verified on the API 24 emulator), so every row assertion goes through search or
 *   a category filter first — that both proves the filter works and guarantees the target row
 *   is composed. Absence checks are only made against the explicit "No matches" empty state.
 * - Text entry uses [setFieldText] (verified, retrying) because the API 24 emulator drops
 *   injected keys during transient IME/sheet-animation races.
 * - Tests are order-independent: unique-name markers, frozen-catalog rows restored after
 *   modification, and no reliance on list sizes or other tests' leftovers.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseLibraryUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_library")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Test
    fun seededCatalogIsVisibleInLibrary() {
        openExerciseLibrary()

        // The frozen catalog is seeded on first library access (idempotent INSERT OR IGNORE).
        // Search brings specific built-ins into the composed viewport. Each query below is
        // narrow on purpose: the asserted row must be the FIRST match, because the small
        // API 24 viewport does not compose rows further down a longer result list.
        composeRule.setFieldText("library_search", "bench")
        composeRule.awaitText("Bench Press")
        assertTrue(
            "Built-in rows must be labeled",
            composeRule.onAllNodesWithText("Built-in").fetchSemanticsNodes().isNotEmpty(),
        )

        composeRule.setFieldText("library_search", "incline")
        composeRule.awaitText("Incline Bench Press")

        // A seeded exercise from a distant category is reachable through search too.
        composeRule.setFieldText("library_search", "bulgarian")
        composeRule.awaitText("Bulgarian Split Squat")
    }

    @Test
    fun searchAndCategoryFilterCompose() {
        openExerciseLibrary()

        // Search narrows by name (case-insensitive substring): "Incline Bench Press" sits
        // deep in the alphabetical list — below the composed viewport on small screens —
        // and becomes reachable only once the search is active.
        composeRule.setFieldText("library_search", "incline")
        composeRule.awaitText("Incline Bench Press")

        // Clearing the search restores the full list; the category chip filters alone.
        // On the small API 24 screen "Bench Press" is NOT composed in the unfiltered list,
        // so its appearance after selecting Chest proves the filter applied.
        composeRule.setFieldText("library_search", "")
        composeRule.onNodeWithText("Chest").performClick()
        composeRule.awaitText("Bench Press")

        // Search + category compose with AND: Squat exists in the library but no Chest
        // exercise matches "squat" -> the explicit "No matches" empty state.
        composeRule.setFieldText("library_search", "squat")
        composeRule.awaitText("No matches")
    }

    @Test
    fun createCustomExerciseAppearsInLibrary() {
        val name = "UI Custom ${UUID.randomUUID().toString().take(8)}"
        // "Chest" is the first category chip — always composed (the chip row is lazy).
        createCustomExercise(name, category = "Chest")

        // Find the new row through search; built-in/custom labeling is explicit.
        composeRule.setFieldText("library_search", "UI Custom")
        composeRule.awaitText(name)
        assertTrue(
            "Custom exercises must be labeled Custom",
            composeRule.onAllNodesWithText("Custom").fetchSemanticsNodes().isNotEmpty(),
        )

        val persisted = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository
                .getExercises(includeArchived = true)
                .first { it.name == name }
        }
        assertEquals(ExerciseCategory.CHEST, persisted.category)
        assertEquals(ExerciseType.WEIGHTED, persisted.exerciseType)
        assertEquals(WeightConvention.COMBINED_TOTAL, persisted.weightConvention)
        assertTrue(persisted.isCustom)
    }

    @Test
    fun editAndArchiveCustomExerciseControlsVisibility() {
        val name = "UI Archive ${UUID.randomUUID().toString().take(8)}"
        // "Back" is an early category chip — always composed (the chip row is lazy).
        createCustomExercise(name, category = "Back")

        // Rename + archive through the editor.
        composeRule.setFieldText("library_search", "UI Archive")
        composeRule.awaitText(name)
        composeRule.onNodeWithText(name).performClick()
        composeRule.awaitText("Edit exercise")
        composeRule.setFieldText("exercise_name", "$name renamed")
        // The archive switch and save button sit below the fold on small screens — scroll
        // the editor list first so the switch is composed before it is clicked.
        composeRule.scrollToText("Save changes", containerTag = "exercise_editor_list")
        composeRule.onNodeWithTag("exercise_archived_switch").performClick()
        composeRule.scrollToText("Save & archive", containerTag = "exercise_editor_list")
        composeRule.onNodeWithText("Save & archive").performClick()

        // The search query persists on the library; the archived exercise is now hidden.
        composeRule.awaitText("New custom exercise")
        composeRule.awaitText("No matches")
        assertTrue(
            "Archived exercise must be hidden by default",
            composeRule.onAllNodesWithText("$name renamed").fetchSemanticsNodes().isEmpty(),
        )

        // …and visible (with the Archived marker) when archived exercises are shown.
        composeRule.onNodeWithTag("library_archived_switch").performClick()
        composeRule.awaitText("$name renamed")
        assertTrue(
            "Archived rows must carry the Archived marker",
            composeRule.onAllNodesWithText("Archived").fetchSemanticsNodes().isNotEmpty(),
        )

        val persisted = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository
                .getExercises(includeArchived = true)
                .first { it.name == "$name renamed" }
        }
        assertTrue("Archive state must persist", persisted.isArchived)
    }

    @Test
    fun builtInExerciseAllowsRenameOnlyAndRestore() {
        openExerciseLibrary()

        composeRule.setFieldText("library_search", "bench")
        composeRule.awaitText("Bench Press")
        composeRule.onNodeWithText("Bench Press").performClick()

        // Built-in management rules: fixed fields shown read-only, rename allowed.
        composeRule.awaitText("Built-in exercise")
        composeRule.onNodeWithText("Weight tracking").assertIsDisplayed()
        composeRule.setFieldText("exercise_name", "Bench Press UI Renamed")
        composeRule.scrollToText("Save changes", containerTag = "exercise_editor_list")
        composeRule.onNodeWithText("Save changes").performClick()

        // Back on the library; the retained "bench" query already lists the renamed row.
        composeRule.awaitText("New custom exercise")
        composeRule.awaitText("Bench Press UI Renamed")

        // Restore the catalog name so sibling tests see the frozen catalog.
        composeRule.onNodeWithText("Bench Press UI Renamed").performClick()
        composeRule.awaitText("Built-in exercise")
        composeRule.setFieldText("exercise_name", "Bench Press")
        composeRule.scrollToText("Save changes", containerTag = "exercise_editor_list")
        composeRule.onNodeWithText("Save changes").performClick()
        composeRule.awaitText("New custom exercise")
        composeRule.awaitText("Bench Press")
    }

    // ---- helpers ----

    private fun openExerciseLibrary() {
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.scrollToText("Exercise library", containerTag = "settings_list")
        composeRule.onNodeWithText("Exercise library").performClick()
    }

    private fun createCustomExercise(name: String, category: String) {
        openExerciseLibrary()
        composeRule.awaitText("New custom exercise")
        composeRule.onNodeWithText("New custom exercise").performClick()
        composeRule.awaitText("New exercise")
        composeRule.setFieldText("exercise_name", name)
        // Category chip; type stays Weighted (default) with Total load (default).
        composeRule.onNodeWithText(category).performClick()
        // The save button can sit below the fold on small screens — scroll it into view.
        // The editor has several scrollables (chip rows), so target the list container.
        composeRule.scrollToText("Create exercise", containerTag = "exercise_editor_list")
        composeRule.onNodeWithText("Create exercise").performClick()
        composeRule.awaitText("New custom exercise")
    }
}