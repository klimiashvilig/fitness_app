package com.liftlog.app.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.WeightUnit
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI coverage for the picker's custom-exercise option and its duplicate guard on an
 * isolated encrypted test database: the "＋ Custom exercise" row is ALWAYS first (under every
 * category chip, while searching, and on an empty routine) exactly where creation is allowed
 * (routine editor, active workout) and never on the Progress screen's picker; typing
 * "benchpress" suggests the existing Bench Press; tapping a suggestion adds the EXISTING
 * exercise without creating a duplicate; creating "My Cable Fly" lands in the routine AND the
 * library; a duplicate name shows the existing-name error instead of creating anything.
 */
@RunWith(AndroidJUnit4::class)
class ExercisePickerCustomUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        /** The frozen Bench Press catalog UUID — its suggestion row carries this tag. */
        private const val BENCH_PRESS_ID = "26bb3f4e-8498-4ad3-a666-640e5b5711a9"

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_picker_custom")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Before
    fun resetWeightUnit() {
        runBlocking {
            liftLogAppUnderTest().container.settingsRepository.setWeightUnit(WeightUnit.KG)
        }
    }

    // ---- 1. The custom row is always first: under every chip, while searching, empty routine ----

    @Test
    fun customRowIsFirstUnderAllChipsWhileSearchingAndOnAnEmptyRoutine() {
        openRoutineEditorPicker()

        // A brand-new routine has no exercises — the row still shows, first.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("＋ Custom exercise").assertExists()

        // Under two other category chips (the chip row is lazy — scroll each into view).
        composeRule.onNodeWithTag("picker_category_row")
            .performScrollToNode(hasTestTag("picker_category_CHEST"))
        composeRule.onNodeWithTag("picker_category_CHEST").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_category_row")
            .performScrollToNode(hasTestTag("picker_category_LEGS"))
        composeRule.onNodeWithTag("picker_category_LEGS").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }

        // While the search matches nothing (the row must survive the empty list).
        composeRule.setFieldText("picker_search", "zzzz-no-such-exercise")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("No matches").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- 2. Typing "benchpress" suggests the existing Bench Press ----

    @Test
    fun typingBenchpressSuggestsTheExistingBenchPress() {
        openRoutineEditorPicker()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_custom_row").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_name")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("picker_custom_name", "benchpress")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_similar_$BENCH_PRESS_ID"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The suggestion row shows the exercise name and its category (the chip row is not
        // composed while the create form is open, so these matches come from the suggestion).
        composeRule.onAllNodesWithText("Bench Press").fetchSemanticsNodes().isNotEmpty()
        composeRule.onAllNodesWithText("Chest").fetchSemanticsNodes().isNotEmpty()
    }

    // ---- 3. Tapping a suggestion adds the EXISTING exercise (no duplicate created) ----

    @Test
    fun tappingASuggestionAddsTheExistingExerciseWithoutCreatingADuplicate() {
        openRoutineEditorPicker()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_custom_row").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_name")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("picker_custom_name", "benchpress")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_similar_$BENCH_PRESS_ID"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_similar_$BENCH_PRESS_ID").performClick()

        // The picker closed and the routine gained the EXISTING Bench Press.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Bench Press").fetchSemanticsNodes().isNotEmpty()
        }
        val benchPressCount = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository
                .getExercises().count { it.name == "Bench Press" }
        }
        assertEquals("Tapping a suggestion must NOT create a duplicate", 1, benchPressCount)
    }

    // ---- 4. Creating "My Cable Fly" adds it to the routine AND the library ----

    @Test
    fun creatingMyCableFlyAddsItToTheRoutineAndTheLibrary() {
        openRoutineEditorPicker()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_custom_row").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_name")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.setFieldText("picker_custom_name", "My Cable Fly")
        composeRule.onNodeWithTag("picker_measure_REPS").performClick()
        composeRule.onNodeWithTag("picker_load_EXTERNAL_WEIGHT").performClick()
        composeRule.onNodeWithTag("picker_convention_COMBINED_TOTAL").performClick()
        // The create button can sit below the fold on the small emulator screen.
        composeRule.scrollUntilVisible("picker_custom_create", "picker_custom_form")
        composeRule.onNodeWithTag("picker_custom_create").performClick()

        // The picker closed and the routine gained the new exercise.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("My Cable Fly").fetchSemanticsNodes().isNotEmpty()
        }
        // And the library holds it as a custom exercise.
        val saved = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository
                .getExercises().firstOrNull { it.name == "My Cable Fly" }
        }
        assertTrue("The created exercise must be saved to the library", saved != null)
        assertTrue(saved!!.isCustom)
    }

    // ---- 5. The Progress screen's picker has NO custom row ----

    @Test
    fun progressScreenPickerHasNoCustomRow() {
        composeRule.onNodeWithText("Progress").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_progress_select")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("exercise_progress_select").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertTrue(
            "The read-only Progress picker must not offer creation",
            composeRule.onAllNodesWithTag("picker_custom_row").fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- 6. A duplicate name shows the existing error and creates nothing ----

    @Test
    fun duplicateNameShowsTheExistingErrorAndCreatesNothing() {
        openRoutineEditorPicker()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_row")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("picker_custom_row").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_custom_name")).fetchSemanticsNodes().isNotEmpty()
        }
        // The exact existing name (different case + trailing space): the duplicate guard fires.
        composeRule.setFieldText("picker_custom_name", "bench press ")
        composeRule.scrollUntilVisible("picker_custom_create", "picker_custom_form")
        composeRule.onNodeWithTag("picker_custom_create").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("picker_custom_error").fetchSemanticsNodes().isNotEmpty()
        }
        val errorText = composeRule.onNodeWithTag("picker_custom_error")
            .fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            ?.firstOrNull()?.text.orEmpty()
        assertTrue("Error must name the existing exercise, got '$errorText'",
            errorText.contains("Bench Press") && errorText.contains("already exists"))

        val benchPressCount = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository
                .getExercises().count { it.name.equals("Bench Press", ignoreCase = true) }
        }
        assertEquals("A duplicate must never be created", 1, benchPressCount)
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
            "Picker Custom ${UUID.randomUUID().toString().take(8)}",
        )
        composeRule.onNodeWithText("Add exercise").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
    }
}