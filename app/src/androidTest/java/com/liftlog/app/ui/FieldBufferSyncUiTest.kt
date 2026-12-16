package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutRoutine
import java.util.UUID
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
 * Field buffers must follow PROGRAMMATIC changes: after "Prefill from previous" or a
 * no-weights toggle the visible fields re-render from the database immediately, while typed
 * but uncommitted text survives structural changes like "Add set".
 */
@RunWith(AndroidJUnit4::class)
class FieldBufferSyncUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_field_buffer_sync")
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
            // Routines are NOT session-scoped: without this, routines from earlier methods in
            // the class shift "start_routine_0" to a different routine.
            liftLogAppUnderTest().container.routineRepository.getRoutines()
                .forEach { liftLogAppUnderTest().container.routineRepository.deleteRoutine(it.routineId) }
            liftLogAppUnderTest().container.settingsRepository.setWeightUnit(WeightUnit.KG)
        }
    }

    @Test
    fun prefillFromPreviousShowsStoredValuesInVisibleFieldsImmediately() {
        val exercise = saveExercise("FBSync Prefill ${uid()}")
        val routineName = "FBSync routine ${uid()}"
        // No routine targets: the set starts fully empty so prefill fills weight AND targets.
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, null to null)))
        logAndFinishHistory(routineName, weightKg = 80.0, reps = 8, targetMin = 6, targetMax = 8)

        openWorkoutForRoutine()
        scrollIntoView("exercise_prefill_0")
        composeRule.onNodeWithTag("exercise_prefill_0").performClick()

        // The weight buffer re-renders from storage the moment the prefill lands — a blank
        // preserved buffer must never keep the field empty.
        composeRule.awaitCondition { editText("weight_field_0_0") == "80" }

        // The prefilled targets are visible in the set's details sheet.
        composeRule.onNodeWithTag("set_details_0_0").performClick()
        composeRule.awaitCondition { editText("set_target_min_0_0") == "6" }
        composeRule.awaitCondition { editText("set_target_max_0_0") == "8" }
        composeRule.onNodeWithTag("set_details_apply").performClick()

        // A subsequent reps entry logs the set on top of the prefilled weight.
        composeRule.selectDropdownOption("reps_field_0_0", "8")
        composeRule.awaitCondition {
            val set = committedSets().first()
            set.actualReps == 8 && set.isCompleted && set.weightKg == 80.0
        }
    }

    @Test
    fun noWeightsToggleLeavesWeightFieldEmptyAndMatchingDatabase() {
        val exercise = saveExercise("FBSync NoWeights ${uid()}")
        val routineName = "FBSync routine ${uid()}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, null to null)))
        openWorkoutForRoutine()

        typeAndCommit("weight_field_0_0", "60")
        composeRule.awaitCondition { committedSets().first().weightKg == 60.0 }

        // The "No weights" switch lives in the Adjust sheet now. ON (confirmed — a set holds
        // a weight): stored weights clear; the weight field itself is not composed under a
        // no-weights snapshot.
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("adjust_no_weights").performClick()
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.onNodeWithText("Turn off weights").performClick()
        composeRule.awaitCondition { committedSets().first().weightKg == null }

        // Switch back OFF through the sheet: the weight field comes BACK EMPTY and matches
        // the (still empty) database — a preserved blank-or-stale buffer must never shadow
        // the stored truth.
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("adjust_no_weights").performClick()
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty()
        }
        composeRule.awaitCondition { editText("weight_field_0_0") == "" }
        assertNull("Weights stay cleared after switching back", committedSets().first().weightKg)
    }

    @Test
    fun uncommittedWeightTextSurvivesAddSet() {
        val exercise = saveExercise("FBSync AddSet ${uid()}")
        val routineName = "FBSync routine ${uid()}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, null to null)))
        openWorkoutForRoutine()

        // Typed but NOT committed (no IME action): the text must survive the structural reload.
        composeRule.setFieldText("weight_field_0_0", "65")
        scrollIntoView("exercise_add_set_0")
        composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_1")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertEquals("65", editText("weight_field_0_0"))
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** The current EditableText of a field, or null when it is not composed yet. */
    private fun editText(tag: String): String? = runCatching {
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text
    }.getOrNull()

    private fun committedSets() = runBlocking {
        val session = inProgressSession() ?: error("No in-progress session")
        sessionRepository().getSessionExercises(session.sessionId)
            .flatMap { sessionRepository().getSets(it.sessionExerciseId) }
    }

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    private fun openWorkoutForRoutine() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("start_routine_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("start_routine_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
    }

    private fun scrollIntoView(tag: String) {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).performScrollTo()
        composeRule.waitForIdle()
    }

    /** Types into a field and commits it the way a user does (IME done action). */
    private fun typeAndCommit(tag: String, value: String) {
        composeRule.setFieldText(tag, value)
        composeRule.onNodeWithTag(tag).performImeAction()
        composeRule.waitForIdle()
    }

    /** Creates a finished session from [routineName] with one completed set (history fixture). */
    private fun logAndFinishHistory(
        routineName: String,
        weightKg: Double,
        reps: Int,
        targetMin: Int?,
        targetMax: Int?,
    ) = runBlocking {
        val routine = liftLogAppUnderTest().container.routineRepository
            .getRoutines().first { it.name == routineName }
        val session = liftLogAppUnderTest().container.sessionRepository
            .startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis() - 3_600_000L)
        val sessionExercise = sessionRepository().getSessionExercises(session.sessionId).first()
        val set = sessionRepository().getSets(sessionExercise.sessionExerciseId).first()
        sessionRepository().saveSet(
            set.copy(
                weightKg = weightKg,
                actualReps = reps,
                targetRepMin = targetMin,
                targetRepMax = targetMax,
                isCompleted = true,
            ),
        )
        sessionRepository().completeSession(session.sessionId, System.currentTimeMillis() - 3_000_000L)
    }

    private fun saveExercise(name: String): Exercise = runBlocking {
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

    private fun createRoutine(
        name: String,
        slots: List<Triple<String, Int, Pair<Int?, Int?>>>,
    ) = runBlocking {
        liftLogAppUnderTest().container.routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", name, null, 0L, 0L),
            slots.mapIndexed { index, (exerciseId, sets, range) ->
                RoutineExercise(
                    "", "", exerciseId, index + 1, sets, false,
                    range.first, range.second, null, null, null,
                )
            },
        )
    }
}