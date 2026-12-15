package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI regression coverage for the Task 4 corrective review
 * (`LIFTLOG_TASK4_CORRECTIVE_REVIEW_PROMPT.md` Findings A and B) on an isolated encrypted test
 * database:
 *
 * - **Finding A (UI)** — reordering exercises through the screen keeps every logged set value
 *   visible and persisted (row identity and all field values unchanged in the database).
 * - **Finding B** — values typed immediately before tapping Finish (inside the 450 ms debounce
 *   window) are persisted before completion, survive leaving the screen (ViewModel cleared), and
 *   re-read from the database afterwards; several fields pending at once lose nothing. Invalid
 *   text blocks completion with an actionable error instead of being silently discarded, and the
 *   buffer stays on screen until corrected or cleared.
 *
 * The database is the only source of truth, so "no pending writes lost" is proven by re-reading
 * the repository after navigation (and by the encrypted close/reopen test in
 * `data/db/Task4CorrectiveTest`). Reopening a *completed* session from the History tab is Task 5
 * scope (KI-10), so this suite asserts durability through the database after the screen is gone.
 */
@RunWith(AndroidJUnit4::class)
class Task4CorrectiveUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_corrective")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** Wipes routines and sessions between tests (one-active-workout policy blocks leftovers). */
    @Before
    fun resetWorkspace() {
        runBlocking {
            val sessions = sessionRepository()
            sessions.getSessions().forEach { sessions.deleteSession(it.sessionId) }
            val routines = liftLogAppUnderTest().container.routineRepository
            routines.getRoutines().forEach { routines.deleteRoutine(it.routineId) }
        }
    }

    @Test
    fun reorderKeepsLoggedSetValuesVisibleAndPersisted() {
        val first = saveExercise("Corr First ${UUID.randomUUID().toString().take(8)}")
        val second = saveExercise("Corr Second ${UUID.randomUUID().toString().take(8)}")
        val routineName = "Corr Order ${UUID.randomUUID().toString().take(8)}"
        createRoutine(
            routineName,
            listOf(
                Triple(first.exerciseId, 1, null to null),
                Triple(second.exerciseId, 1, null to null),
            ),
        )

        // Log distinct values through the repository BEFORE the screen opens, so the workout
        // screen loads with them already displayed and the test never has to scroll the list:
        // on the API 24 emulator, nodes inside a scrolled LazyColumn item can report zero
        // layout bounds (Compose 1.13 quirk), which makes display/bounds-based interaction
        // unreliable — values are therefore asserted through EditableText semantics instead,
        // and the compact two-exercise layout stays unscrolled (the established Task 4 pattern).
        val session = runBlocking {
            val routine = liftLogAppUnderTest().container.routineRepository
                .getRoutines().first { it.name == routineName }
            val started = liftLogAppUnderTest().container.sessionRepository
                .startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis())
            val exercises = sessionRepository().getSessionExercises(started.sessionId)
            val firstSet = sessionRepository().getSets(exercises[0].sessionExerciseId).single()
            val secondSet = sessionRepository().getSets(exercises[1].sessionExerciseId).single()
            sessionRepository().saveSet(
                firstSet.copy(weightKg = 100.0, actualReps = 5, isCompleted = true, rir = 2),
            )
            sessionRepository().saveSet(
                secondSet.copy(weightKg = 80.0, actualReps = 9),
            )
            started
        }
        val exercisesBefore = runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
        val setsBefore = runBlocking {
            exercisesBefore.flatMap { sessionRepository().getSets(it.sessionExerciseId) }
                .associateBy { it.setId }
        }
        assertEquals(2, setsBefore.size)

        // Open the unfinished workout from Train (resume path — no new session is created).
        // The resume button appears once Train's refresh has read the in-progress session.
        openTrain()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("resume_workout")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        // The logged values are displayed on load (asserted through editable-text semantics).
        // Both cards are compact while the list sits at the top, so the second card's value is
        // read from the exercise-level summary field first — editable-text semantics exist for
        // composed-but-unlaid-out lazy items, the established pattern for this viewport
        // (display-based interaction with scrolled nodes is unreliable there). The first card's
        // per-set field is read after opening its rows at the top of the list.
        assertEquals("80", readFieldWhileScrollingToCompose("exercise_weight_all_1"))
        // Return to the top before opening the first card's rows.
        repeat(6) {
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
        }
        composeRule.expandSets(0)
        composeRule.awaitCondition {
            runCatching { fieldText("weight_field_0_0") }.getOrNull() == "100"
        }

        // Reorder: move the second exercise above the first through the UI. The per-exercise
        // controls now include the warm-up and no-weights rows, so the second header can sit
        // below the fold on the small API 24 viewport — scroll it in and retry the tap until
        // the reorder lands (guarded by the order check so a retry can't double-fire).
        // The expanded first card pushes the second card's header controls out of the
        // composed window: scroll until the move-up control is composed before tapping it.
        var moveUpComposed = false
        var composeTries = 0
        while (!moveUpComposed && composeTries < 8) {
            composeTries++
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeUp() }
            composeRule.waitForIdle()
            moveUpComposed = composeRule
                .onAllNodes(hasTestTag("exercise_move_up_1")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_move_up_1")).fetchSemanticsNodes().isNotEmpty()
        }
        repeat(5) {
            if (runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
                    .map { it.exerciseId } == listOf(second.exerciseId, first.exerciseId)) {
                return@repeat
            }
            // performScrollTo (not swipe-based scrolling): it scrolls minimally and leaves
            // the button with fresh bounds, so the coordinate tap below actually lands.
            runCatching { composeRule.onNodeWithTag("exercise_move_up_1").performScrollTo() }
            composeRule.waitForIdle()
            runCatching { composeRule.onNodeWithTag("exercise_move_up_1").performClick() }
            composeRule.waitForIdle()
        }
        composeRule.awaitCondition {
            runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
                .map { it.exerciseId } == listOf(second.exerciseId, first.exerciseId)
        }

        // The database kept every row identity (the order change itself is asserted above) and
        // every field value (Finding A).
        val exercisesAfter = runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
        assertEquals(
            exercisesBefore.map { it.sessionExerciseId }.toSet(),
            exercisesAfter.map { it.sessionExerciseId }.toSet(),
        )
        val setsAfter = runBlocking {
            exercisesAfter.flatMap { sessionRepository().getSets(it.sessionExerciseId) }
                .associateBy { it.setId }
        }
        assertEquals(setsBefore, setsAfter)

        // The set rows remain visible with their data, now under the reordered exercises:
        // the second exercise's logged weight is on top, the first's below.
        // The reorder reload can leave the new top card's field outside the composed window —
        // scroll back to the top with real input so it composes.
        repeat(6) {
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
        }
        // The reordered-first exercise comes back collapsed (summary view): open its individual
        // rows at the top of the list, where the toggle is composed and laid out.
        // The second card keeps its expansion state and its per-set field is read through
        // editable-text semantics while the list is at the top; then the reordered-first
        // exercise's rows are opened at the top of the list.
        assertEquals("100", readFieldWhileScrollingToCompose("weight_field_1_0"))
        repeat(6) {
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
        }
        composeRule.expandSets(0)
        composeRule.awaitCondition {
            runCatching { fieldText("weight_field_0_0") }.getOrNull() == "80"
        }
        // The reordered session is still the same in-progress record (nothing was recreated).
        assertEquals(session.sessionId, inProgressSession()?.sessionId)
    }

    @Test
    fun finishImmediatelyAfterTypingPersistsEveryPendingEdit() {
        val exercise = saveExercise("Corr Finish ${UUID.randomUUID().toString().take(8)}")
        val routineName = "Corr Finish routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 2, null to null)))

        openWorkoutForRoutine()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_1")).fetchSemanticsNodes().isNotEmpty()
        }
        val sessionId = inProgressSession()!!.sessionId

        // Type four fields WITHOUT the IME action so their debounced commits are still pending
        // when Finish is tapped. The session notes go last: they sit closest to the Finish
        // button, so their debounce window is certainly still open at completion time.
        composeRule.setFieldText("weight_field_0_0", "102.5")
        composeRule.selectDropdownOption("reps_field_0_0", "7")
        composeRule.scrollTagIntoView("exercise_notes_0")
        composeRule.setFieldText("exercise_notes_0", "Knees OK")
        composeRule.scrollTagIntoView("session_notes")
        composeRule.setFieldText("session_notes", "Felt great")
        composeRule.scrollUntilVisible("finish_workout", "workout_list")
        composeRule.onNodeWithTag("finish_workout").performClick()

        // Completion is only allowed after every pending edit was flushed (Finding B).
        composeRule.awaitText("Workout finished")
        val finished = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertTrue("Finishing must store completed_at", finished.completedAt != null)
        val finishedSets = setsOf(sessionId)
        assertEquals(102.5, finishedSets[0].weightKg!!, 0.0)
        assertEquals(7, finishedSets[0].actualReps)
        assertEquals("Felt great", finished.notes)
        val finishedExercise = runBlocking {
            sessionRepository().getSessionExercises(sessionId).single()
        }
        assertEquals("Knees OK", finishedExercise.notes)

        // Leaving the screen clears the ViewModel: a pending write that had not been flushed
        // would be lost here. Re-reading the database proves nothing was.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("No workout in progress")
        val afterLeaving = setsOf(sessionId)
        assertEquals(finishedSets.map { it.setId }, afterLeaving.map { it.setId })
        assertEquals(102.5, afterLeaving[0].weightKg!!, 0.0)
        assertEquals(7, afterLeaving[0].actualReps)
        val sessionAfterLeaving = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertEquals("Felt great", sessionAfterLeaving.notes)
        assertEquals(finished.completedAt, sessionAfterLeaving.completedAt)
    }

    @Test
    fun finishIsBlockedWhileAFieldHoldsInvalidText() {
        val exercise = saveExercise("Corr Invalid ${UUID.randomUUID().toString().take(8)}")
        val routineName = "Corr Invalid routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, null to null)))

        openWorkoutForRoutine()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        val sessionId = inProgressSession()!!.sessionId

        // Uncommittable text in the weight buffer.
        composeRule.setFieldText("weight_field_0_0", "abc")
        composeRule.waitForIdle()
        composeRule.scrollUntilVisible("finish_workout", "workout_list")
        composeRule.onNodeWithTag("finish_workout").performClick()

        // The session must NOT be completed while the invalid buffer is on screen, and the
        // buffer must not be silently discarded (Finding B).
        composeRule.waitForIdle()
        val session = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertNull("Finish must be blocked while a field holds invalid text", session.completedAt)
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_error_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("abc", fieldText("weight_field_0_0"))
        assertTrue(
            "No summary may be shown",
            composeRule.onAllNodes(hasTestTag("summary_counts")).fetchSemanticsNodes().isEmpty(),
        )

        // Correcting the field unblocks completion, and the corrected value is what gets stored.
        composeRule.setFieldText("weight_field_0_0", "80")
        // KI-11 (Task 5): the blocked Finish queued a snackbar and the debounced "abc" commit
        // queued another; they present back-to-back. A snackbar that is on screen intercepts the
        // test harness's click dispatch, so the corrected tap waits until neither snackbar text
        // remains. The wait is an awaitCondition poll — the established Task 5 pattern — which
        // yields to each snackbar's dismissal cycle; driving the wait through repeated taps (or a
        // raw sleep loop) instead stalls the snackbar on screen. Production is unaffected: the
        // button sits above the snackbar and a real tap lands on it. A real regression still
        // fails via the awaitText / assertions below.
        val blockFinishMsg = "Fix or clear the highlighted input before finishing"
        val weightErrMsg = "Weight must be a number, e.g. 70 or 72.5"
        composeRule.awaitCondition(timeoutMillis = 30_000) {
            composeRule.onAllNodesWithText(blockFinishMsg).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithText(weightErrMsg).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("finish_workout").performClick()
        composeRule.awaitText("Workout finished")
        val finishedSets = setsOf(sessionId)
        assertEquals(80.0, finishedSets[0].weightKg!!, 0.0)
        val finished = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertTrue("Corrected finish must store completed_at", finished.completedAt != null)
    }

    // ---- helpers ----

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    /** Starts the workspace's only routine from the Train tab and waits for its set rows. */
    private fun openWorkoutForRoutine() {
        openTrain()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("start_routine_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("start_routine_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
    }

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    /** Sets of one specific session — used after finishing, when nothing is in progress. */
    private fun setsOf(sessionId: String) = runBlocking {
        sessionRepository().getSessionExercises(sessionId)
            .flatMap { sessionRepository().getSets(it.sessionExerciseId) }
    }

    /** The current text of an input field, verified through its editable-text semantics. */
    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text

    /**
     * Scrolls the list until [tag]'s editable-text semantics are composed and returns its text.
     * Reading semantics is safe for composed-but-unlaid-out lazy items (zero layout bounds),
     * while display-based interaction with them is not — so composing the node by scrolling is
     * all this helper needs before the value can be asserted.
     */
    private fun readFieldWhileScrollingToCompose(tag: String): String? {
        var text: String? = null
        var tries = 0
        while (text == null && tries < 8) {
            tries++
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeUp() }
            composeRule.waitForIdle()
            text = runCatching { fieldText(tag) }.getOrNull()
        }
        return text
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
                RoutineExercise("", "", exerciseId, index + 1, sets, false, range.first, range.second, null, null, null)
            },
        )
    }
}

/**
 * Scrolls the workout list until [tag] is displayed; [downward] swipes back toward the top.
 * Both the display probe and the swipe tolerate a missing node/container so a transient state
 * swap (or a node that has not been composed yet) cannot fail the test.
 */
private fun ComposeTestRule.scrollTagIntoView(
    tag: String,
    containerTag: String = "workout_list",
    downward: Boolean = false,
    swipes: Int = 8,
) {
    repeat(swipes) {
        if (runCatching { onNodeWithTag(tag).assertIsDisplayed() }.isSuccess) return
        runCatching {
            onNodeWithTag(containerTag).performTouchInput {
                if (downward) swipeDown() else swipeUp()
            }
        }
        waitForIdle()
    }
    onNodeWithTag(tag).assertIsDisplayed()
}