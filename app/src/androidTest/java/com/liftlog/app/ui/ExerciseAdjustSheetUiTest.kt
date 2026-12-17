package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.tracksWeightConvention
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The exercise "Adjust" sheet: working-set count changes (common values on append,
 * confirmation before removing sets that hold data, warm-ups untouched, never below 1),
 * target ranges applied to every working set (mixed targets, validation, only-changed
 * fields), the no-weights switch with its confirmation, the edit-completed-session path,
 * and the full (wrapping) exercise names in the card header and the sheet title.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseAdjustSheetUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_adjust_sheet")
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
            val sessions = liftLogAppUnderTest().container.sessionRepository
            sessions.getSessions().forEach { sessions.deleteSession(it.sessionId) }
            liftLogAppUnderTest().container.settingsRepository.setWeightUnit(WeightUnit.KG)
        }
    }

    // ---- set count ----

    @Test
    fun increasingWorkingSetsFromTheSheetLogsTheNewSetsWithTheCommonValues() {
        val exercise = saveExercise("Adjust Add ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(40.0 to 8, 40.0 to 8, 40.0 to 8))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "5")
        applyAdjustments()

        val sets = awaitSets(sessionExerciseId) { list -> list.size == 5 }
        val appended = sets.drop(3)
        assertTrue(appended.all { it.weightKg == 40.0 && it.weightUnit == WeightUnit.KG })
        assertTrue("The common values log the appended sets", appended.all { it.actualReps == 8 })
        composeRule.awaitCondition { statusText(0) == "5 of 5 sets logged" }
    }

    @Test
    fun decreasingWorkingSetsAsksForConfirmationAndCancelKeepsEverything() {
        val exercise = saveExercise("Adjust Del ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(40.0 to 8, 40.0 to 8, 40.0 to 8, 40.0 to 8, 40.0 to 8))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "2")
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitText("Remove 3 sets that contain data?")
        // Cancel keeps every set.
        composeRule.onNodeWithTag("adjust_remove_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(5, committedSets(sessionExerciseId).size)
        composeRule.onNodeWithTag("adjust_cancel").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(5, committedSets(sessionExerciseId).size)
    }

    @Test
    fun decreasingWorkingSetsRemovesTheLastSetsAndNeverGoesBelowOne() {
        val exercise = saveExercise("Adjust Del2 ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(40.0 to 8, 40.0 to 8))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "1")
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitText("Remove 1 set that contains data?")
        composeRule.onNodeWithTag("adjust_remove_confirm").performClick()

        val sets = awaitSets(sessionExerciseId) { list -> list.size == 1 }
        assertEquals(1, sets.single().setNumber)
        assertFalse(sets.single().isWarmup)
    }

    @Test
    fun setCountChangesNeverTouchWarmUps() {
        val exercise = saveExercise("Adjust Warm ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            sessionExerciseId,
            setsOf(40.0 to 8, 40.0 to 8, 40.0 to 8),
            warmUpCount = 1,
        )
        openWorkout(session.sessionId)

        // 3 working sets -> 2: the LAST working set goes, the warm-up stays.
        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "2")
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitText("Remove 1 set that contains data?")
        composeRule.onNodeWithTag("adjust_remove_confirm").performClick()
        val afterRemove = awaitSets(sessionExerciseId) { list -> list.size == 3 }
        assertEquals(1, afterRemove.count { it.isWarmup })
        assertEquals(2, afterRemove.count { !it.isWarmup })

        // 2 -> 3 appends a working set; the warm-up is still untouched.
        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "3")
        applyAdjustments()
        val afterAdd = awaitSets(sessionExerciseId) { list -> list.size == 4 }
        assertEquals(1, afterAdd.count { it.isWarmup })
        assertEquals(3, afterAdd.count { !it.isWarmup })
        assertEquals(40.0, afterAdd.last { !it.isWarmup }.weightKg!!, 0.001)
    }

    // ---- targets ----

    @Test
    fun repTargetsApplyToEveryWorkingSetAndShowOnTheStatusLine() {
        val exercise = saveExercise("Adjust RepTarget ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(
            sessionExerciseId,
            setsOf(null to null, null to null, null to null),
            warmUpCount = 1,
            warmUpTargets = 1 to 1,
        )
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_rep_min", "8")
        composeRule.selectDropdownOption("adjust_rep_max", "12")
        applyAdjustments()

        val sets = awaitSets(sessionExerciseId) { list ->
            list.filterNot { it.isWarmup }.all { it.targetRepMin == 8 && it.targetRepMax == 12 }
        }
        assertEquals("Warm-ups keep their own targets", 1 to 1, sets.first { it.isWarmup }.let { it.targetRepMin to it.targetRepMax })
        // The status line's target half is untagged text inside the ONE aggregate line —
        // it appears once the apply's reload lands.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Target 8–12 reps").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun durationTargetsApplyToEveryWorkingSetOfATimedExercise() {
        val exercise = saveExercise(
            "Adjust Duration ${uid()}",
            LoadMode.EXTERNAL_WEIGHT,
            MeasurementMode.DURATION,
        )
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedDurationSets(sessionExerciseId, durations = listOf(40, 40))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.setFieldText("adjust_duration_min", "30")
        composeRule.setFieldText("adjust_duration_max", "60")
        applyAdjustments()

        val sets = awaitSets(sessionExerciseId) { list ->
            list.all { it.targetDurationMinSeconds == 30 && it.targetDurationMaxSeconds == 60 }
        }
        assertEquals(2, sets.size)
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Target 30–60 s").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun mixedTargetsShowTheHintAndApplyingReplacesThem() {
        val exercise = saveExercise("Adjust Mixed ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSetsWithTargets(
            sessionExerciseId,
            listOf(8 to 12, 8 to 12, 5 to 10),
        )
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_mixed_hint").assertIsDisplayed()
        composeRule.selectDropdownOption("adjust_rep_min", "8")
        composeRule.selectDropdownOption("adjust_rep_max", "12")
        applyAdjustments()

        val sets = awaitSets(sessionExerciseId) { list ->
            list.all { it.targetRepMin == 8 && it.targetRepMax == 12 }
        }
        assertEquals(3, sets.size)
    }

    @Test
    fun minAboveMaxDisablesApply() {
        val exercise = saveExercise("Adjust Invalid ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        seedSets(sessionExerciseId(session), setsOf(null to null, null to null))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_rep_min", "12")
        composeRule.selectDropdownOption("adjust_rep_max", "8")
        composeRule.onNodeWithTag("adjust_apply").assertIsNotEnabled()
        composeRule.onNodeWithTag("adjust_cancel").performClick()
    }

    @Test
    fun applyingWithoutEditingAFieldLeavesItsStoredRowsUntouched() {
        val exercise = saveExercise("Adjust Untouched ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(40.0 to 8, 40.0 to 8, 40.0 to 8), targetMin = 8, targetMax = 12)
        val before = committedSets(sessionExerciseId)
        openWorkout(session.sessionId)

        // Only the set count changes: the three stored rows must not be rewritten at all.
        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "4")
        applyAdjustments()

        val after = awaitSets(sessionExerciseId) { list -> list.size == 4 }
        assertEquals(before.map { it.setId }, after.take(3).map { it.setId })
        assertEquals(before.map { it.updatedAt }, after.take(3).map { it.updatedAt })
        assertTrue(after.take(3).all { it.targetRepMin == 8 && it.targetRepMax == 12 && it.weightKg == 40.0 })
    }

    // ---- no weights ----

    @Test
    fun noWeightsThroughTheSheetConfirmsClearsAndRestores() {
        val exercise = saveExercise("Adjust NoWeights ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(80.0 to 5))
        openWorkout(session.sessionId)

        // ON with a stored weight: the existing confirmation, then the weights clear.
        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_no_weights").performClick()
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitText("Turn off weights?")
        composeRule.onNodeWithTag("adjust_no_weights_confirm").performClick()
        val cleared = awaitSets(sessionExerciseId) { list -> list.single().weightKg == null }
        assertEquals(5, cleared.single().actualReps)
        assertEquals(
            "The snapshot drops external weight",
            com.liftlog.app.domain.model.LoadMode.NO_EXTERNAL_LOAD,
            committedExercises(session.sessionId).single().loadMode,
        )
        // The weight field is gone from the summary row once the reload lands.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_weight_all_0").fetchSemanticsNodes().isEmpty()
        }

        // OFF again: the field comes back (empty) and the weights stay cleared.
        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_no_weights").performClick()
        applyAdjustments()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_weight_all_0").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("exercise_weight_all_0").assertIsDisplayed()
        assertNull(committedSets(sessionExerciseId).single().weightKg)
    }

    @Test
    fun noWeightsConfirmationCancelKeepsTheWeights() {
        val exercise = saveExercise("Adjust NwCancel ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(80.0 to 5))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_no_weights").performClick()
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitText("Turn off weights?")
        composeRule.onNodeWithTag("adjust_no_weights_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(80.0, committedSets(sessionExerciseId).single().weightKg!!, 0.001)
        composeRule.onNodeWithTag("adjust_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(80.0, committedSets(sessionExerciseId).single().weightKg!!, 0.001)
    }

    @Test
    fun noWeightsIsNotOfferedWhenTheBaseLoadModeDisallowsWeights() {
        val exercise = saveExercise("Adjust NwNone ${uid()}", LoadMode.NO_EXTERNAL_LOAD)
        val session = startWorkout(exercise)
        seedSets(sessionExerciseId(session), setsOf(null to null))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_no_weights").assertDoesNotExist()
        composeRule.onNodeWithTag("adjust_cancel").performClick()
    }

    // ---- rest between sets (stored only, no timer) ----

    @Test
    fun restFieldStoresAndClearsTheStoredRest() {
        val exercise = saveExercise("Adjust Rest ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        val sessionExerciseId = sessionExerciseId(session)
        seedSets(sessionExerciseId, setsOf(40.0 to 8))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_rest").performScrollTo()
        composeRule.setFieldText("adjust_rest", "90")
        applyAdjustments()
        composeRule.awaitCondition {
            committedExercises(session.sessionId).single().restSeconds == 90
        }

        // A blank field clears the stored rest; nothing else is rewritten.
        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_rest").performScrollTo()
        composeRule.setFieldText("adjust_rest", "")
        applyAdjustments()
        composeRule.awaitCondition {
            committedExercises(session.sessionId).single().restSeconds == null
        }
        assertEquals(40.0, committedSets(sessionExerciseId).single().weightKg!!, 0.001)
    }

    @Test
    fun restAboveTheSheetBandDisablesApply() {
        val exercise = saveExercise("Adjust RestBad ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        seedSets(sessionExerciseId(session), setsOf(40.0 to 8))
        openWorkout(session.sessionId)

        openAdjustSheet()
        composeRule.onNodeWithTag("adjust_rest").performScrollTo()
        composeRule.setFieldText("adjust_rest", "3601")
        composeRule.onNodeWithTag("adjust_apply").assertIsNotEnabled()
        composeRule.setFieldText("adjust_rest", "3600")
        composeRule.onNodeWithTag("adjust_apply").assertIsEnabled()
        composeRule.onNodeWithTag("adjust_cancel").performClick()
    }

    // ---- edit-completed-session path ----

    @Test
    fun adjustSheetWorksOnTheEditCompletedSessionPath() {
        val exercise = saveExercise("Adjust Completed ${uid()}", LoadMode.EXTERNAL_WEIGHT)
        val sessionId = seedCompletedSession(exercise, weights = listOf(40.0, 40.0))
        openEditorFor(sessionId)

        openAdjustSheet()
        composeRule.selectDropdownOption("adjust_sets", "3")
        applyAdjustments()

        val sets = awaitSets(sessionExerciseIdById(sessionId)) { list -> list.size == 3 }
        assertEquals(3, sets.size)
        val stored = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertEquals("Editing never rewrites the completion timestamp", 1_600_000L, stored.completedAt)
    }

    // ---- full names ----

    @Test
    fun longExerciseNamesWrapWithoutTruncationInCardAndSheetTitle() {
        val longName = "Dumbbell Romanian Deadlift Variation With Pause And Isometric Hold"
        val exercise = saveExercise(longName, LoadMode.EXTERNAL_WEIGHT)
        val session = startWorkout(exercise)
        seedSets(sessionExerciseId(session), setsOf(40.0 to 8))
        openWorkout(session.sessionId)

        // The card header name: full semantics text, no visual overflow, more than one line.
        val cardLayout = textLayoutOf("exercise_name_0")
        assertFalse("The name must never be clipped with an ellipsis", cardLayout.hasVisualOverflow)
        assertTrue("The long name must wrap onto several lines", cardLayout.lineCount > 1)
        composeRule.onNodeWithTag("exercise_name_0")
            .assertTextEquals("1. $longName")

        // The adjust sheet title shows the name in full as well.
        openAdjustSheet()
        val sheetLayout = textLayoutOf("adjust_sheet_title")
        assertFalse(sheetLayout.hasVisualOverflow)
        composeRule.onNodeWithTag("adjust_sheet_title").assertTextEquals(longName)
    }

    // ---- helpers ----

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun statusText(exerciseIndex: Int): String {
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_status_$exerciseIndex")
                .fetchSemanticsNodes().isNotEmpty()
        }
        return composeRule.onNodeWithTag("exercise_status_$exerciseIndex")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .firstOrNull()?.text.orEmpty()
    }

    private fun setsOf(vararg pairs: Pair<Double?, Int?>) = pairs.toList()

    /** The TextLayoutResult a text node exposes through its semantics (truncation checks). */
    private fun textLayoutOf(tag: String): TextLayoutResult {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        assertTrue("The node '$tag' must expose a TextLayoutResult", results.isNotEmpty())
        return results.first()
    }

    private fun startWorkout(exercise: Exercise) = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Adjust ${uid()}", System.currentTimeMillis())
        sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        session
    }

    private fun sessionExerciseId(session: WorkoutSession) = runBlocking {
        sessionRepository().getSessionExercises(session.sessionId).single().sessionExerciseId
    }

    private fun sessionExerciseIdById(sessionId: String) = runBlocking {
        sessionRepository().getSessionExercises(sessionId).single().sessionExerciseId
    }

    /** Seeds working sets from (weightKg, reps) pairs; [warmUpCount] leading warm-ups, empty. */
    private fun seedSets(
        sessionExerciseId: String,
        sets: List<Pair<Double?, Int?>>,
        warmUpCount: Int = 0,
        warmUpTargets: Pair<Int?, Int?>? = null,
        targetMin: Int? = null,
        targetMax: Int? = null,
    ) = runBlocking {
        var number = 1
        repeat(warmUpCount) {
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(
                    setNumber = number++,
                    isWarmup = true,
                    targetRepMin = warmUpTargets?.first,
                    targetRepMax = warmUpTargets?.second,
                ),
            )
        }
        sets.forEach { (weightKg, reps) ->
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(
                    setNumber = number++,
                    weightKg = weightKg,
                    weightUnit = weightKg?.let { WeightUnit.KG },
                    actualReps = reps,
                    targetRepMin = targetMin,
                    targetRepMax = targetMax,
                ),
            )
        }
    }

    private fun seedSetsWithTargets(sessionExerciseId: String, targets: List<Pair<Int?, Int?>>) =
        runBlocking {
            targets.forEachIndexed { index, (min, max) ->
                val set = sessionRepository().appendSet(sessionExerciseId)
                sessionRepository().saveSet(
                    set.copy(setNumber = index + 1, targetRepMin = min, targetRepMax = max),
                )
            }
        }

    private fun seedDurationSets(sessionExerciseId: String, durations: List<Int>) = runBlocking {
        durations.forEachIndexed { index, seconds ->
            val set = sessionRepository().appendSet(sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(setNumber = index + 1, actualDurationSeconds = seconds),
            )
        }
    }

    /** A COMPLETED session with the given working-set weights (all logged with 8 reps). */
    private fun seedCompletedSession(exercise: Exercise, weights: List<Double>): String = runBlocking {
        val session = sessionRepository().startEmptyWorkout("Adjust done ${uid()}", 1_000_000L)
        sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        val sessionExercise = sessionRepository().getSessionExercises(session.sessionId).single()
        weights.forEachIndexed { index, weightKg ->
            val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
            sessionRepository().saveSet(
                set.copy(setNumber = index + 1, weightKg = weightKg, weightUnit = WeightUnit.KG, actualReps = 8),
            )
        }
        sessionRepository().completeSession(session.sessionId, 1_600_000L)
        session.sessionId
    }

    private fun openWorkout(sessionId: String) {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_row_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openEditorFor(sessionId: String) {
        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("history_row_$sessionId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("history_row_$sessionId").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("detail_edit").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("detail_edit").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_row_0").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openAdjustSheet() {
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun applyAdjustments() {
        // On short screens the button row can sit below the sheet's fold (especially with
        // the keyboard open); scroll it into view before clicking.
        composeRule.onNodeWithTag("adjust_apply").performScrollTo()
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun committedSets(sessionExerciseId: String): List<SetEntry> = runBlocking {
        sessionRepository().getSets(sessionExerciseId)
    }

    private fun committedExercises(sessionId: String) = runBlocking {
        sessionRepository().getSessionExercises(sessionId)
    }

    private fun awaitSets(
        sessionExerciseId: String,
        predicate: (List<SetEntry>) -> Boolean,
    ): List<SetEntry> {
        var result: List<SetEntry> = emptyList()
        composeRule.awaitCondition {
            result = committedSets(sessionExerciseId)
            predicate(result)
        }
        return result
    }

    private fun saveExercise(
        name: String,
        loadMode: LoadMode,
        measurementMode: MeasurementMode = MeasurementMode.REPS,
    ): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = loadMode,
                measurementMode = measurementMode,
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
