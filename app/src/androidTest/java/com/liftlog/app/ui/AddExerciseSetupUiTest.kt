package com.liftlog.app.ui

import androidx.compose.ui.test.hasTestTag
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
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.AfterClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The "Set up exercise" step shown when an exercise is picked (or created) for a live
 * workout: the confirmed plan creates the session exercise AND all of its sets in one go,
 * each set carrying the chosen targets per channel; cancel adds nothing; "Add set" afterwards
 * keeps inheriting the previous set's targets. Durable assertions read the database back.
 */
@RunWith(AndroidJUnit4::class)
class AddExerciseSetupUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_exercise_setup")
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

    @Test
    fun fourSetsWithRepTargetsAreCreatedForEverySet() {
        val exercise = saveExercise("UI Setup Squat ${uid()}", MeasurementMode.REPS)

        startEmptyWorkoutAndPick(exercise)
        composeRule.selectDropdownOption("setup_sets", "4")
        composeRule.selectDropdownOption("setup_rep_min", "8")
        composeRule.selectDropdownOption("setup_rep_max", "12")
        composeRule.onNodeWithTag("setup_confirm").performClick()

        val sets = awaitSingleExerciseSets(4)
        assertEquals(4, sets.size)
        sets.forEachIndexed { index, set ->
            assertEquals(index + 1, set.setNumber)
            assertEquals(8, set.targetRepMin)
            assertEquals(12, set.targetRepMax)
            assertTrue("Setup never creates warm-ups", !set.isWarmup)
            assertTrue("Setup never logs a set", !set.isCompleted)
        }
    }

    @Test
    fun timedExerciseSetupCreatesDurationTargets() {
        val exercise = saveExercise("UI Setup Hold ${uid()}", MeasurementMode.DURATION)

        startEmptyWorkoutAndPick(exercise)
        composeRule.selectDropdownOption("setup_sets", "2")
        composeRule.setFieldText("setup_duration_min", "30")
        composeRule.setFieldText("setup_duration_max", "60")
        composeRule.onNodeWithTag("setup_confirm").performClick()

        val sets = awaitSingleExerciseSets(2)
        assertEquals(2, sets.size)
        sets.forEach { set ->
            assertEquals(30, set.targetDurationMinSeconds)
            assertEquals(60, set.targetDurationMaxSeconds)
            assertNull("A duration exercise never carries rep targets", set.targetRepMin)
        }
    }

    @Test
    fun setupPrefillsTheExerciseOwnDefaults() {
        val exercise = saveExercise(
            name = "UI Setup Defaulted ${uid()}",
            measurementMode = MeasurementMode.REPS,
            repMin = 5,
            repMax = 8,
        )

        startEmptyWorkoutAndPick(exercise)
        // The dropdowns show the exercise defaults without any interaction.
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("setup_rep_min").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == "5" &&
                composeRule.onNodeWithTag("setup_rep_max").fetchSemanticsNode()
                    .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == "8"
        }
        composeRule.selectDropdownOption("setup_sets", "3")
        composeRule.onNodeWithTag("setup_confirm").performClick()

        val sets = awaitSingleExerciseSets(3)
        assertEquals(3, sets.size)
        assertTrue(sets.all { it.targetRepMin == 5 && it.targetRepMax == 8 })
    }

    @Test
    fun emptyTargetsAreAllowed() {
        val exercise = saveExercise("UI Setup NoTarget ${uid()}", MeasurementMode.REPS)

        startEmptyWorkoutAndPick(exercise)
        composeRule.selectDropdownOption("setup_sets", "2")
        // Both rep targets stay on "—" (the default for an exercise without defaults).
        composeRule.onNodeWithTag("setup_confirm").performClick()

        val sets = awaitSingleExerciseSets(2)
        assertEquals(2, sets.size)
        assertTrue(sets.all { it.targetRepMin == null && it.targetRepMax == null })
    }

    @Test
    fun cancelAddsNothing() {
        val exercise = saveExercise("UI Setup Cancel ${uid()}", MeasurementMode.REPS)

        startEmptyWorkoutAndPick(exercise)
        composeRule.selectDropdownOption("setup_sets", "4")
        composeRule.onNodeWithTag("setup_cancel").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(0, runBlocking {
            sessionRepository().getSessionExercises(inProgressSession()!!.sessionId).size
        })
    }

    @Test
    fun customExerciseCreationGoesThroughTheSetupStep() {
        startEmptyWorkout()
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.onNodeWithTag("picker_custom_row").performClick()
        composeRule.setFieldText("picker_custom_name", "UI Setup Custom ${uid()}")
        composeRule.scrollUntilVisible("picker_custom_create", "picker_custom_form")
        composeRule.onNodeWithTag("picker_custom_create").performClick()

        // The freshly created exercise lands in the setup step like any other pick.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.selectDropdownOption("setup_sets", "2")
        composeRule.selectDropdownOption("setup_rep_min", "6")
        composeRule.selectDropdownOption("setup_rep_max", "10")
        composeRule.onNodeWithTag("setup_confirm").performClick()

        val sets = awaitSingleExerciseSets(2)
        assertEquals(2, sets.size)
        assertTrue(sets.all { it.targetRepMin == 6 && it.targetRepMax == 10 })
    }

    @Test
    fun addSetAfterSetupInheritsTheTargets() {
        val exercise = saveExercise("UI Setup Inherit ${uid()}", MeasurementMode.REPS)

        startEmptyWorkoutAndPick(exercise)
        composeRule.selectDropdownOption("setup_sets", "1")
        composeRule.selectDropdownOption("setup_rep_min", "8")
        composeRule.selectDropdownOption("setup_rep_max", "12")
        composeRule.onNodeWithTag("setup_confirm").performClick()

        // The summary card's set buttons are gone: the Adjust sheet's set-count change is
        // how a set is added now, and the appended set inherits the exercise's targets.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_0").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.selectDropdownOption("adjust_sets", "2")
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty()
        }

        val sets = awaitSingleExerciseSets(2)
        assertEquals(2, sets.size)
        assertEquals(8, sets[1].targetRepMin)
        assertEquals(12, sets[1].targetRepMax)
    }

    @Test
    fun invalidDurationRangeBlocksConfirm() {
        val exercise = saveExercise("UI Setup BadRange ${uid()}", MeasurementMode.DURATION)

        startEmptyWorkoutAndPick(exercise)
        composeRule.setFieldText("setup_duration_min", "90")
        composeRule.setFieldText("setup_duration_max", "30")
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("setup_confirm")
                .fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Disabled)
        }
        composeRule.onNodeWithTag("setup_cancel").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isEmpty()
        }
    }

    // ---- helpers ----

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    /** Sets of the session's single exercise, in stored order — null until it exists. */
    private fun setsOrNull() = runBlocking {
        val session = inProgressSession() ?: return@runBlocking null
        val exercises = sessionRepository().getSessionExercises(session.sessionId)
        if (exercises.size != 1) return@runBlocking null
        sessionRepository().getSets(exercises[0].sessionExerciseId).sortedBy { it.setNumber }
    }

    /** Polls until the session's single exercise holds exactly [count] sets. */
    private fun awaitSingleExerciseSets(count: Int): List<com.liftlog.app.domain.model.SetEntry> {
        var result: List<com.liftlog.app.domain.model.SetEntry> = emptyList()
        composeRule.awaitCondition {
            val sets = setsOrNull()
            result = sets ?: emptyList()
            result.size == count
        }
        return result
    }

    private fun startEmptyWorkout() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
    }

    /** Starts an empty workout, opens the picker, and picks [exercise] by name. */
    private fun startEmptyWorkoutAndPick(exercise: Exercise) {
        startEmptyWorkout()
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker(exercise.name.takeLast(8), exercise.name)
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun saveExercise(
        name: String,
        measurementMode: MeasurementMode,
        repMin: Int? = null,
        repMax: Int? = null,
    ): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.LEGS,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = measurementMode,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = repMin,
                defaultRepMax = repMax,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }
}