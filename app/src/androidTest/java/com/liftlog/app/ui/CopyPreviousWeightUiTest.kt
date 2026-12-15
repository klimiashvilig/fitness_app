package com.liftlog.app.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.setOutcome
import com.liftlog.app.domain.model.tracksWeightConvention
import java.util.UUID
import kotlin.math.abs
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
 * The copy-previous-weight feature: the contextual copy action appears ONLY under the stated
 * conditions (weights allowed, this weight empty, previous SAME-KIND set has a stored weight,
 * editor unlocked), copies weight AND entered unit through the normal set-save path (derived
 * completion applies), and "Add set" prefills the previous working set's weight — which alone
 * never logs a set. "Add warm-up set" does not prefill; no-weights exercises show neither.
 */
@RunWith(AndroidJUnit4::class)
class CopyPreviousWeightUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_copy_prev_weight")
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
            liftLogAppUnderTest().container.settingsRepository.setWeightUnit(WeightUnit.KG)
        }
    }

    @Test
    fun copyActionAppearsOnlyUnderTheStatedConditions() {
        // w1 40 kg, w2 empty, s1 100 kg, s2 empty — the copy action belongs on w2 and s2 only.
        val exercise = saveExercise("UI Copy ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise)
        seedSets(
            session.sessionId,
            sessionExerciseId(session)!!,
            listOf(
                Triple(true, 40.0, null),
                Triple(true, null, null),
                Triple(false, 100.0, null),
                Triple(false, null, null),
            ),
        )
        openWorkout(session.sessionId)

        assertTrue("First warm-up has no source", !hasCopyAction(0, 0))
        assertTrue("Second warm-up copies the first warm-up", hasCopyAction(0, 1))
        assertTrue("First working set has no source (no warm-up source)", !hasCopyAction(0, 2))
        assertTrue("Second working set copies the first working set", hasCopyAction(0, 3))
    }

    @Test
    fun copyActionIsAbsentOnFilledRows() {
        val exercise = saveExercise("UI CopyFilled ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)!!
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(
                Triple(false, 100.0, null),
                Triple(false, 100.0, null), // filled — no copy action here
            ),
        )
        openWorkout(session.sessionId)
        assertTrue(!hasCopyAction(0, 1))
    }

    @Test
    fun copyWritesWeightAndUnitThroughTheSavePathAndLogsAFilledSet() {
        // Pounds display: the source was entered as 110 lb (stored ≈ 49.8952 kg).
        runBlocking { liftLogAppUnderTest().container.settingsRepository.setWeightUnit(WeightUnit.LB) }
        val exercise = saveExercise("UI CopyLb ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)!!
        seedSets(
            session.sessionId,
            sessionExerciseId,
            // Source: 110 lb entered, reps already filled. Target: empty weight, reps already
            // filled — copying logs the set.
            listOf(
                Triple(false, 110.0 / 2.2046226218, 8),
                Triple(false, null, 6),
            ),
            unit = WeightUnit.LB,
        )
        openWorkout(session.sessionId)

        tap("copy_prev_weight_0_1")

        val target = awaitSets(sessionExerciseId) { list ->
            list.firstOrNull { it.setNumber == 2 }?.weightKg != null
        }.first { it.setNumber == 2 }
        assertEquals(110.0 / 2.2046226218, target.weightKg!!, 0.001)
        assertEquals(WeightUnit.LB, target.weightUnit)
        // Derived completion applies through the normal save path: reps were already filled.
        val snapshot = runBlocking {
            sessionRepository().getSessionExercises(session.sessionId).single()
        }
        assertEquals(SetOutcome.COMPLETED, setOutcome(target, snapshot))
        // The field re-renders from the saved value in the display unit.
        composeRule.awaitCondition {
            fieldText("weight_field_0_1") == "110"
        }
    }

    @Test
    fun addSetPrefillsThePreviousWorkingWeightWithoutLogging() {
        val exercise = saveExercise("UI Prefill ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)!!
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(
                Triple(true, 40.0, null), // warm-up — never a prefill source for "Add set"? no:
                Triple(false, 100.0, null), // previous WORKING set — the prefill source
            ),
        )
        openWorkout(session.sessionId)

        tap("exercise_add_set_0")

        val sets = awaitSets(sessionExerciseId) { list -> list.size == 3 }
        val appended = sets.first { it.setNumber == 3 }
        assertEquals(100.0, appended.weightKg!!, 0.001)
        assertEquals(WeightUnit.KG, appended.weightUnit)
        // A prefilled weight alone NEVER logs the set — reps are still required.
        assertEquals(null, appended.actualReps)
        val snapshot = runBlocking {
            sessionRepository().getSessionExercises(session.sessionId).single()
        }
        assertEquals(SetOutcome.NOT_LOGGED, setOutcome(appended, snapshot))
        composeRule.awaitCondition { fieldText("weight_field_0_2") == "100" }
    }

    @Test
    fun addWarmUpSetDoesNotPrefillWeight() {
        val exercise = saveExercise("UI NoPrefillWU ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)!!
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(Triple(false, 100.0, null)),
        )
        openWorkout(session.sessionId)

        tap("exercise_add_warmup_0")

        val sets = awaitSets(sessionExerciseId) { list -> list.any { it.isWarmup } }
        val warmUp = sets.first { it.isWarmup }
        assertEquals(null, warmUp.weightKg)
    }

    @Test
    fun noWeightsExerciseShowsNeitherCopyActionNorPrefill() {
        val exercise = saveExercise("UI NoWeights ${uid()}", LoadMode.NO_EXTERNAL_LOAD)
        val session = startWorkoutWithExercise(exercise)
        val sessionExerciseId = sessionExerciseId(session)!!
        seedSets(
            session.sessionId,
            sessionExerciseId,
            listOf(
                Triple(false, null, null),
                Triple(false, null, null),
            ),
        )
        openWorkout(session.sessionId)

        // No weight fields at all: neither the copy action nor a prefilled weight can appear.
        assertTrue(
            composeRule.onAllNodesWithTag("copy_prev_weight_0_0").fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            composeRule.onAllNodesWithTag("copy_prev_weight_0_1").fetchSemanticsNodes().isEmpty(),
        )
        tap("exercise_add_set_0")
        val sets = awaitSets(sessionExerciseId) { list -> list.size == 3 }
        assertEquals(3, sets.size)
        assertEquals(null, sets.last().weightKg)
    }

    // ---- helpers ----

    /**
     * Scrolls the tagged control into view before tapping it. A tap on a composed-but-clipped
     * node is a silent no-op, and the set cards push lower controls below the fold on the small
     * API 24 viewport (same reason as ActiveWorkoutUiTest's scrollIntoView).
     */
    private fun tap(tag: String) {
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(tag).performClick()
    }

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun hasCopyAction(exerciseIndex: Int, setIndex: Int): Boolean =
        composeRule.onAllNodesWithTag("copy_prev_weight_${exerciseIndex}_$setIndex")
            .fetchSemanticsNodes()
            .isNotEmpty()

    /** Polls the sets of [sessionExerciseId] until [predicate] holds; returns them. */
    private fun awaitSets(
        sessionExerciseId: String,
        predicate: (List<com.liftlog.app.domain.model.SetEntry>) -> Boolean,
    ): List<com.liftlog.app.domain.model.SetEntry> {
        var result: List<com.liftlog.app.domain.model.SetEntry> = emptyList()
        composeRule.awaitCondition {
            result = runBlocking { sessionRepository().getSets(sessionExerciseId) }
            predicate(result)
        }
        return result
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText]
            .text

    private fun startWorkoutWithExercise(exercise: Exercise) = runBlocking {
        val session = sessionRepository().startEmptyWorkout("UI Copy workout ${uid()}", System.currentTimeMillis())
        sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        session
    }

    private fun sessionExerciseId(session: WorkoutSession) = runBlocking {
        sessionRepository().getSessionExercises(session.sessionId).single().sessionExerciseId
    }

    /** Seeds sets: (isWarmup, stored weightKg, entered reps); [unit] is the entered unit. */
    private fun seedSets(
        sessionId: String,
        sessionExerciseId: String,
        sets: List<Triple<Boolean, Double?, Int?>>,
        unit: WeightUnit = WeightUnit.KG,
    ) = runBlocking {
        sets.forEachIndexed { index, (warmup, weightKg, reps) ->
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(
                    setNumber = index + 1,
                    isWarmup = warmup,
                    weightKg = weightKg,
                    weightUnit = weightKg?.let { unit },
                    actualReps = reps,
                ),
            )
        }
    }

    private fun openWorkout(sessionId: String) {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
        // The Train tab loads asynchronously: wait for the resume card before tapping it.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        // Wait until the exercise card is composed, then open its individual set rows.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_row_0").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
    }

    private fun saveExercise(name: String, loadMode: LoadMode): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = loadMode,
                measurementMode = MeasurementMode.REPS,
                weightConvention = if (loadMode.tracksWeightConvention) {
                    WeightConvention.COMBINED_TOTAL
                } else {
                    WeightConvention.NONE
                },
                defaultRepMin = null,
                defaultRepMax = null,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }
}