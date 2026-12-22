package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.SeedExercises
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.differsFromBuiltInCatalog
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * the built-in full-edit + restore-original-values flow.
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
        composeRule.scrollListToText("Save changes", "exercise_editor_list")
        composeRule.onNodeWithTag("exercise_archived_switch").performClick()
        composeRule.scrollListToText("Save & archive", "exercise_editor_list")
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
    fun builtInExerciseOpensFullFormAndRestoresOriginals() {
        openExerciseLibrary()

        composeRule.setFieldText("library_search", "bench")
        composeRule.awaitText("Bench Press")
        composeRule.onNodeWithText("Bench Press").performClick()

        // Built-ins open in the SAME full form as custom exercises — the read-only
        // "fixed by the catalog" card is gone; a small "Built-in" tag remains.
        composeRule.awaitText("Built-in exercise")
        composeRule.onNodeWithText("Built-in").assertIsDisplayed()
        assertTrue(
            "The 'fixed by the catalog' wording must be gone",
            composeRule.onAllNodes(hasText("fixed by the catalog", substring = true))
                .fetchSemanticsNodes().isEmpty(),
        )
        // An unmodified built-in offers no restore action.
        assertTrue(
            "Restore must be hidden while the exercise equals its catalog definition",
            composeRule.onAllNodesWithTag("restore_built_in_defaults")
                .fetchSemanticsNodes().isEmpty(),
        )

        // The unsaved-changes guard applies to built-ins exactly like custom exercises.
        composeRule.setFieldText("exercise_name", "Unsaved bench edit")
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("Discard changes?")
        composeRule.onNodeWithText("Keep editing").performClick()

        // Full editing: rename + category + load handling, then save.
        composeRule.setFieldText("exercise_name", "Bench Press UI Edited")
        composeRule.onNodeWithText("Back").performClick()
        composeRule.scrollListToText("Load handling", "exercise_editor_list")
        composeRule.onNodeWithTag("load_mode_chip_BODYWEIGHT_PLUS_LOAD").performClick()
        composeRule.scrollListToText("Save changes", "exercise_editor_list")
        composeRule.onNodeWithText("Save changes").performClick()

        // Saving returns to the library; the edits persist and identity does not change.
        composeRule.awaitText("New custom exercise")
        composeRule.awaitText("Bench Press UI Edited")
        val benchPressId = SeedExercises.catalog.first { it.name == "Bench Press" }.exerciseId
        val edited = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository.getExercise(benchPressId)!!
        }
        assertEquals("Bench Press UI Edited", edited.name)
        assertEquals(ExerciseCategory.BACK, edited.category)
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, edited.loadMode)
        assertFalse("Editing must never change built-in identity", edited.isCustom)

        // Reopen: the row is modified, so "Restore original values" is offered.
        composeRule.onNodeWithText("Bench Press UI Edited").performClick()
        composeRule.awaitText("Built-in exercise")
        composeRule.scrollListToText("Restore original values", "exercise_editor_list")
        composeRule.onNodeWithTag("restore_built_in_defaults").performClick()
        composeRule.awaitText("Restore original values?")
        composeRule.onNodeWithTag("restore_built_in_confirm").performClick()

        // The reset lands and the action hides again (the row equals its definition).
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("restore_built_in_defaults")
                .fetchSemanticsNodes().isEmpty()
        }
        val restored = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository.getExercise(benchPressId)!!
        }
        val defaults = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository.getBuiltInDefaults(benchPressId)!!
        }
        assertFalse(
            "Restore must reset every catalog-owned field",
            restored.differsFromBuiltInCatalog(defaults),
        )
        assertEquals(benchPressId, restored.exerciseId)
        assertFalse("Restore must not change identity", restored.isCustom)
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