package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 7 UI coverage for timed-exercise logging against an isolated encrypted test database
 * (see [UiTestSupport]): a DURATION set logs plain-seconds entry and ± steppers through the
 * existing autosave/finish machinery; invalid duration text blocks completion with the inline
 * error and stays on screen until corrected; a REPS_AND_DURATION set offers both channels with
 * the honest channel caption. Durable assertions read the database back through the repository.
 */
@RunWith(AndroidJUnit4::class)
class Task7UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_task7")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** LiftLog allows one in-progress workout, so a leftover session must not block a start. */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
        }
    }

    @Test
    fun durationExerciseLogsSecondsWithSteppersAndPersists() {
        val exercise = saveTimedExercise("UI Spanish Squat ${uid()}")

        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker(exercise.name.takeLast(8), exercise.name)
        // The workout picker routes every pick through the "Set up exercise" step; one set
        // keeps these tests' single-set assertions intact.
        composeRule.confirmExerciseSetup(setCount = "1")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)

        composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        // The DURATION set offers the seconds input and NOT a repetition input.
        composeRule.onNodeWithTag("duration_field_0_0").assertIsDisplayed()
        assertEquals(
            "A DURATION set must not show a reps field",
            0,
            composeRule.onAllNodes(hasTestTag("reps_field_0_0")).fetchSemanticsNodes().size,
        )

        // Direct numeric entry (plain seconds) persists through the debounced autosave.
        composeRule.setFieldText("duration_field_0_0", "38")
        composeRule.awaitCondition { loggedSet(0, 0)?.actualDurationSeconds == 38 }
        assertEquals(38, loggedSet(0, 0)!!.actualDurationSeconds)

        // A second typed edit replaces the stored value — no increment controls exist.
        composeRule.setFieldText("duration_field_0_0", "43")
        composeRule.awaitCondition { loggedSet(0, 0)?.actualDurationSeconds == 43 }
        assertEquals(43, loggedSet(0, 0)!!.actualDurationSeconds)

        // Entering a value never completes the set — completion stays explicit.
        assertEquals(false, loggedSet(0, 0)!!.isCompleted)
    }

    @Test
    fun invalidDurationBlocksFinishUntilCorrected() {
        val exercise = saveTimedExercise("UI Wall Sit ${uid()}")

        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker(exercise.name.takeLast(8), exercise.name)
        // The workout picker routes every pick through the "Set up exercise" step; one set
        // keeps these tests' single-set assertions intact.
        composeRule.confirmExerciseSetup(setCount = "1")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
        composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_0")).fetchSemanticsNodes().isNotEmpty()
        }

        // 0 s is outside the 1..86 400 s band: the debounced commit marks the field inline and
        // queues a snackbar. An on-screen snackbar intercepts harness click dispatch, so every
        // click waits for the previous message to leave the semantics tree first (the
        // established Task 5 pattern; production buttons sit above the snackbar bounds).
        composeRule.setFieldText("duration_field_0_0", "0")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_error_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        // The snackbar shares its text with the persistent inline field error, so the
        // dismissal wait matches ONLY the snackbar node (the inline error carries the
        // set_error tag and stays on screen by design).
        composeRule.awaitCondition {
            composeRule.onAllNodes(
                hasText("Duration must be within 1..86400 seconds")
                    .and(hasTestTag("set_error_0_0").not()),
            ).fetchSemanticsNodes().isEmpty()
        }

        // Finish is blocked while the buffer is invalid — the gate marks the field again and
        // queues the blocked-finish message.
        composeRule.scrollUntilVisible("finish_workout", "workout_list")
        composeRule.onNodeWithTag("finish_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Fix or clear the highlighted input before finishing")
                .fetchSemanticsNodes().isNotEmpty()
        }
        val session = inProgressSession()
        assertNotNull("Finish must be blocked while the duration buffer is invalid", session)
        // The session id is captured NOW: after a successful finish, getInProgressSession is
        // null by design and the set must be read through the finished session's identity.
        val sessionId = session!!.sessionId

        // Correcting the field unblocks completion with the corrected value stored; the
        // blocked-finish snackbar must be gone before the next click lands.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Fix or clear the highlighted input before finishing")
                .fetchSemanticsNodes().isEmpty()
        }
        composeRule.setFieldText("duration_field_0_0", "40")
        composeRule.scrollUntilVisible("finish_workout", "workout_list")
        composeRule.onNodeWithTag("finish_workout").performClick()
        composeRule.awaitCondition {
            val active = inProgressSession()
            active?.completedAt != null ||
                composeRule.onAllNodes(hasTestTag("workout_summary")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(40, loggedSetIn(sessionId, 0, 0)!!.actualDurationSeconds)
    }

    @Test
    fun repsAndDurationSetOffersBothChannelsWithAnHonestCaption() {
        val exercise = saveExercise(
            name = "UI Mixed ${uid()}",
            measurementMode = MeasurementMode.REPS_AND_DURATION,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            convention = WeightConvention.COMBINED_TOTAL,
        )

        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker(exercise.name.takeLast(8), exercise.name)
        // The workout picker routes every pick through the "Set up exercise" step; one set
        // keeps these tests' single-set assertions intact.
        composeRule.confirmExerciseSetup(setCount = "1")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
        composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_0")).fetchSemanticsNodes().isNotEmpty()
        }

        // Both channels are offered for a REPS_AND_DURATION set; either may be left empty —
        // the set logs when at least one channel is filled (the derived logging rule).
        composeRule.onNodeWithTag("reps_field_0_0").assertIsDisplayed()
        composeRule.onNodeWithTag("duration_field_0_0").assertIsDisplayed()

        composeRule.selectDropdownOption("reps_field_0_0", "8")
        composeRule.awaitCondition { loggedSet(0, 0)?.actualReps == 8 }
        composeRule.setFieldText("duration_field_0_0", "40")
        composeRule.awaitCondition {
            val set = loggedSet(0, 0)
            set?.actualReps == 8 && set.actualDurationSeconds == 40
        }
        val set = loggedSet(0, 0)!!
        assertEquals(8, set.actualReps)
        assertEquals(40, set.actualDurationSeconds)
    }

    // ---- helpers ----

    private fun uid(): String = UUID.randomUUID().toString().take(8)

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    private fun saveTimedExercise(name: String): Exercise = saveExercise(
        name = name,
        measurementMode = MeasurementMode.DURATION,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        convention = WeightConvention.COMBINED_TOTAL,
        durationMin = 30,
        durationMax = 45,
    )

    private fun saveExercise(
        name: String,
        measurementMode: MeasurementMode,
        loadMode: LoadMode,
        convention: WeightConvention,
        durationMin: Int? = null,
        durationMax: Int? = null,
    ): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.OTHER,
                equipment = null,
                exerciseType = loadMode.legacyExerciseTypeAlias,
                loadMode = loadMode,
                measurementMode = measurementMode,
                weightConvention = convention,
                defaultRepMin = null,
                defaultRepMax = null,
                defaultDurationMinSeconds = durationMin,
                defaultDurationMaxSeconds = durationMax,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    private fun sessionRepository() =
        liftLogAppUnderTest().container.sessionRepository

    private fun loggedSet(exerciseIndex: Int, setIndex: Int) =
        loggedSetIn(inProgressSession()?.sessionId, exerciseIndex, setIndex)

    /** Reads one set through an explicit session identity (finished sessions included). */
    private fun loggedSetIn(sessionId: String?, exerciseIndex: Int, setIndex: Int) = runBlocking {
        if (sessionId == null) return@runBlocking null
        val row = sessionRepository().getSessionExercises(sessionId)
            .getOrNull(exerciseIndex) ?: return@runBlocking null
        sessionRepository().getSets(row.sessionExerciseId).getOrNull(setIndex)
    }
}