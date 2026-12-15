package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
 * Compose UI regression coverage for the Task 5 corrective pass
 * (`LIFTLOG_TASK5_PROMPT.md` — flush historical edits before exit) on an isolated encrypted
 * test database.
 *
 * The defect: editing a completed session from History uses debounced commits (450 ms), but
 * Done and Back navigation left the editor immediately — popping the route clears the ViewModel
 * and cancels the pending debounce jobs, silently discarding the last edits. The fix routes
 * EVERY exit path (completed-session Done, top-bar back, system/gesture back, summary Done)
 * through the ViewModel's flush gate, which reuses the finish flow's validation and
 * `flushAllBuffers` under the write mutex and navigates only after every write succeeds.
 *
 * Covered here:
 * - values and notes typed immediately before Done are persisted (re-read from the database
 *   after the screen is gone, the established durability pattern);
 * - Back navigation — both the top-bar button and the system back gesture — flushes pending
 *   edits before leaving;
 * - uncommittable text blocks the exit, marks the field inline, and stays on screen;
 * - a persistence failure during the flush blocks the exit and keeps the editor open;
 * - the exit flush never alters the completed session's identity, `started_at`, `completed_at`,
 *   routine provenance, creation timestamp, row identities, or the source routine.
 *
 * The validation rules behind the gate are unit-tested in `ui/workout/ExitValidationTest`
 * (pure `collectInvalidBuffers`); this suite proves the navigation/flush behaviour around it.
 */
@RunWith(AndroidJUnit4::class)
class Task5CorrectiveUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_task5_corrective")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** Wipes sessions and routines between tests (isolated fixtures only). */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
            liftLogAppUnderTest().container.routineRepository
                .getRoutines().forEach { liftLogAppUnderTest().container.routineRepository.deleteRoutine(it.routineId) }
        }
    }

    // ---- 1. Done immediately after typing flushes every pending edit ----

    @Test
    fun doneImmediatelyAfterTypingPersistsEveryPendingEdit() {
        val exercise = saveExercise("T5Corr Flush ${uid()}")
        val session = seedCompletedSession(
            "T5Corr Numeric ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
            startedAt = 4_000_000L,
            completedAt = 4_300_000L,
        )
        val setId = runBlocking {
            sessionRepository().getSets(firstSessionExerciseId(session.sessionId)).single().setId
        }

        openDetailFor(session.sessionId)
        openEditor()

        // Type four fields WITHOUT the IME action so their debounced commits are still pending
        // when Done is tapped. The session notes go last: they sit closest to the Done button,
        // so their debounce window is certainly still open at exit time (the established
        // Task 4 corrective pattern).
        composeRule.setFieldText("weight_field_0_0", "102.5")
        composeRule.selectDropdownOption("reps_field_0_0", "7")
        composeRule.scrollTagIntoView("exercise_notes_0")
        composeRule.setFieldText("exercise_notes_0", "Knees OK")
        composeRule.scrollTagIntoView("session_notes")
        composeRule.setFieldText("session_notes", "Felt great")
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()

        // Navigation happens only after the flush succeeded: we are back on the detail.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("weight_field_0_0")).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }

        // Leaving the screen clears the ViewModel: a pending write that had not been flushed
        // would be lost here. Re-reading the database proves nothing was.
        val storedSet = runBlocking { sessionRepository().getSet(setId) }!!
        assertEquals(102.5, storedSet.weightKg!!, 0.0)
        assertEquals(7, storedSet.actualReps)
        assertEquals(setId, storedSet.setId)
        val storedExercise = runBlocking {
            sessionRepository().getSessionExercises(session.sessionId).single()
        }
        assertEquals("Knees OK", storedExercise.notes)
        val storedSession = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals("Felt great", storedSession.notes)
        // The exit flush never touches the completion facts (required implementation §2).
        assertEquals(4_000_000L, storedSession.startedAt)
        assertEquals(4_300_000L, storedSession.completedAt)
        assertNull("Editing history must never create an active workout", runBlocking { sessionRepository().getInProgressSession() })
    }

    // ---- 2. Done immediately after typing notes flushes the notes ----

    @Test
    fun doneImmediatelyAfterTypingNotesPersistsTheNotes() {
        val exercise = saveExercise("T5Corr Notes ${uid()}")
        val session = seedCompletedSession(
            "T5Corr Notes target ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
        )

        openDetailFor(session.sessionId)
        openEditor()

        composeRule.scrollTagIntoView("exercise_notes_0")
        composeRule.setFieldText("exercise_notes_0", "Shoulders tight")
        composeRule.scrollTagIntoView("session_notes")
        composeRule.setFieldText("session_notes", "Late session")
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_notes_0")).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
        val storedExercise = runBlocking {
            sessionRepository().getSessionExercises(session.sessionId).single()
        }
        assertEquals("Shoulders tight", storedExercise.notes)
        assertEquals("Late session", runBlocking { sessionRepository().getSession(session.sessionId) }!!.notes)
        // Untouched set values survive the flush unchanged.
        val storedSet = runBlocking { sessionRepository().getSets(storedExercise.sessionExerciseId) }.single()
        assertEquals(70.0, storedSet.weightKg!!, 0.0)
        assertEquals(5, storedSet.actualReps)
    }

    // ---- 3. Back navigation (top bar AND system back) flushes pending edits ----

    @Test
    fun backNavigationImmediatelyAfterTypingPersistsPendingEdits() {
        val exercise = saveExercise("T5Corr Back ${uid()}")
        val session = seedCompletedSession(
            "T5Corr Back target ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
        )
        val setId = runBlocking {
            sessionRepository().getSets(firstSessionExerciseId(session.sessionId)).single().setId
        }

        // Route 1 — the system/gesture back must not bypass the flush (no unguarded route).
        // The OS delivers back (key event or gesture) to the activity's
        // OnBackPressedDispatcher — exactly what the screen's BackHandler registers with —
        // so invoking the dispatcher proves the system-back route reaches the same gate.
        // (A raw KEYCODE_BACK injection is not used: the focused field's IME consumes the
        // first back press to dismiss itself, which is device/IME-dependent behavior.)
        openDetailFor(session.sessionId)
        openEditor()
        composeRule.selectDropdownOption("reps_field_0_0", "9")
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("reps_field_0_0")).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(9, runBlocking { sessionRepository().getSet(setId) }!!.actualReps)

        // Route 2 — the top-bar back button follows the same safe behavior.
        openEditor()
        composeRule.setFieldText("weight_field_0_0", "88")
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("weight_field_0_0")).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
        val storedSet = runBlocking { sessionRepository().getSet(setId) }!!
        assertEquals(88.0, storedSet.weightKg!!, 0.0)
        // The reps edit from route 1 is still intact — no unrelated data changed.
        assertEquals(9, storedSet.actualReps)
    }

    // ---- 4. Invalid input blocks the exit and stays visible in the editor ----

    @Test
    fun invalidTextBlocksDoneAndStaysVisibleInEditor() {
        val exercise = saveExercise("T5Corr Invalid ${uid()}")
        val session = seedCompletedSession(
            "T5Corr Invalid target ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
        )
        val setId = runBlocking {
            sessionRepository().getSets(firstSessionExerciseId(session.sessionId)).single().setId
        }

        openDetailFor(session.sessionId)
        openEditor()

        // Uncommittable text in the weight buffer.
        composeRule.setFieldText("weight_field_0_0", "abc")
        composeRule.waitForIdle()
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()

        // The exit is blocked: the editor stays open, the field is marked inline, the invalid
        // buffer is NOT discarded, and nothing was written.
        composeRule.waitForIdle()
        assertTrue(
            "Done must be blocked while a field holds invalid text",
            composeRule.onAllNodes(hasTestTag("weight_field_0_0")).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            "The detail screen must not appear while the exit is blocked",
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isEmpty(),
        )
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_error_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("abc", composeRule.fieldText("weight_field_0_0"))
        assertEquals(70.0, runBlocking { sessionRepository().getSet(setId) }!!.weightKg!!, 0.0)

        // Correcting the field unblocks the exit, and the corrected value is what gets stored.
        composeRule.setFieldText("weight_field_0_0", "80")
        // KI-11 (Task 5): the blocked Done queued a snackbar and the debounced "abc" commit
        // queued another; they present back-to-back. A snackbar that is on screen intercepts the
        // test harness's click dispatch, so the corrected tap waits until neither snackbar text
        // remains — the established Task 4/5 pattern (Task4CorrectiveUiTest). Typing "80" clears
        // the inline field error, so the weight message is absent from both channels by now.
        val blockExitMsg = "Fix or clear the highlighted input before leaving"
        val weightErrMsg = "Weight must be a number, e.g. 70 or 72.5"
        composeRule.awaitCondition(timeoutMillis = 30_000) {
            composeRule.onAllNodes(hasText(blockExitMsg)).fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodes(hasText(weightErrMsg)).fetchSemanticsNodes().isEmpty()
        }
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(80.0, runBlocking { sessionRepository().getSet(setId) }!!.weightKg!!, 0.0)
    }

    // ---- 5. A persistence failure blocks the exit and keeps the editor open ----

    @Test
    fun persistenceFailureBlocksDoneAndKeepsTheEditorOpen() {
        val exercise = saveExercise("T5Corr Failure ${uid()}")
        val session = seedCompletedSession(
            "T5Corr Failure target ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
        )
        val setId = runBlocking {
            sessionRepository().getSets(firstSessionExerciseId(session.sessionId)).single().setId
        }

        openDetailFor(session.sessionId)
        openEditor()

        // Simulate a storage-level failure: the row the flush re-reads is gone, so the write
        // cannot succeed. (The flush re-reads stored rows, so a vanished row fails the exit
        // exactly like a failed write would.)
        runBlocking { sessionRepository().deleteSet(setId) }

        // A valid pending edit; the exit gate lets it through to the flush, which must fail.
        composeRule.setFieldText("weight_field_0_0", "88")
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()

        // Navigation is prevented: the editor stays open, the entered text is NOT discarded,
        // and no partial navigation happened.
        composeRule.waitForIdle()
        assertTrue(
            "A failed flush must keep the user in the editor",
            composeRule.onAllNodes(hasTestTag("weight_field_0_0")).fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            "The detail screen must not appear after a failed flush",
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isEmpty(),
        )
        assertEquals("88", composeRule.fieldText("weight_field_0_0"))
        assertNull(runBlocking { sessionRepository().getSet(setId) })
        // The session itself is untouched by the failed exit.
        val stored = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals(session.startedAt, stored.startedAt)
        assertEquals(session.completedAt, stored.completedAt)
        assertEquals(session.sessionName, stored.sessionName)
    }

    // ---- 6. The exit flush preserves identity, timestamps, and provenance ----

    @Test
    fun doneAfterEditingPreservesIdentityTimestampsAndProvenance() {
        val exercise = saveExercise("T5Corr Prov ${uid()}")
        val routineName = "T5Corr Prov routine ${uid()}"
        val routine = createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, 6 to 8)))

        val session = runBlocking {
            val started = sessionRepository().startWorkoutFromRoutine(routine.routineId, 5_000_000L)
            val sessionExercise = sessionRepository().getSessionExercises(started.sessionId).single()
            val set = sessionRepository().getSets(sessionExercise.sessionExerciseId).single()
            sessionRepository().saveSet(set.copy(weightKg = 60.0, actualReps = 6, isCompleted = true))
            sessionRepository().completeSession(started.sessionId, 5_400_000L)
            sessionRepository().getSession(started.sessionId)!!
        }
        val routineBefore = runBlocking {
            val routine = liftLogAppUnderTest().container.routineRepository.getRoutines().single { it.name == routineName }
            routine to liftLogAppUnderTest().container.routineRepository.getRoutineExercises(routine.routineId).single()
        }
        val sessionExerciseId = runBlocking {
            sessionRepository().getSessionExercises(session.sessionId).single().sessionExerciseId
        }
        val setId = runBlocking { sessionRepository().getSets(sessionExerciseId).single().setId }

        openDetailFor(session.sessionId)
        openEditor()
        composeRule.selectDropdownOption("reps_field_0_0", "9")
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }

        // Identity, lifecycle timestamps, and provenance are frozen through the exit flush.
        val after = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals(session.sessionId, after.sessionId)
        assertEquals(5_000_000L, after.startedAt)
        assertEquals(5_400_000L, after.completedAt)
        assertEquals(routineBefore.first.routineId, after.routineId)
        assertEquals(routineName, after.routineNameSnapshot)
        assertEquals(session.createdAt, after.createdAt)
        // Retained rows keep their identities and their copied target range (Task 4 guarantees).
        assertEquals(
            sessionExerciseId,
            runBlocking { sessionRepository().getSessionExercises(session.sessionId) }.single().sessionExerciseId,
        )
        val afterSet = runBlocking { sessionRepository().getSet(setId) }!!
        assertEquals(setId, afterSet.setId)
        assertEquals(9, afterSet.actualReps)
        assertEquals(6, afterSet.targetRepMin)
        assertEquals(8, afterSet.targetRepMax)
        assertEquals(60.0, afterSet.weightKg!!, 0.0)
        // The source routine is only read — its row and its slot defaults are untouched.
        val (routineAfter, slotAfter) = runBlocking {
            val routine = liftLogAppUnderTest().container.routineRepository.getRoutines().single { it.name == routineName }
            routine to liftLogAppUnderTest().container.routineRepository.getRoutineExercises(routine.routineId).single()
        }
        assertEquals(routineBefore.first, routineAfter)
        assertEquals(routineBefore.second.targetSets, slotAfter.targetSets)
        assertEquals(routineBefore.second.defaultRepMin, slotAfter.defaultRepMin)
        assertEquals(routineBefore.second.defaultRepMax, slotAfter.defaultRepMax)
        // And editing history never turns the session into an active workout.
        assertNull(runBlocking { sessionRepository().getInProgressSession() })
    }

    // ---- helpers ----

    /** Opens the completed session's editor from its History detail and waits for it to load. */
    private fun openEditor() {
        composeRule.scrollUntilVisible("detail_edit", "detail_list")
        composeRule.onNodeWithTag("detail_edit").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
    }

    /** Opens a session's detail from the History list and waits for it to load. */
    private fun openDetailFor(sessionId: String) {
        composeRule.onNodeWithText("History").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_row_$sessionId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("history_row_$sessionId").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** One exercise slot of a fixture session: [sets] sets, each one completed with values. */
    private data class SessionFixture(val exerciseId: String, val sets: Int)

    /** Creates a completed session with the given exercise slots; every set is completed with values. */
    private fun seedCompletedSession(
        name: String,
        fixtures: List<SessionFixture>,
        startedAt: Long = 1_000L,
        completedAt: Long = 2_000L,
    ) = runBlocking {
        val session = sessionRepository().startEmptyWorkout(name, startedAt)
        fixtures.forEach { fixture ->
            val sessionExercise = sessionRepository().addExercise(session.sessionId, fixture.exerciseId)
            repeat(fixture.sets) {
                val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
                sessionRepository().saveSet(
                    set.copy(weightKg = 70.0 + it, actualReps = 5, isCompleted = true),
                )
            }
        }
        sessionRepository().completeSession(session.sessionId, completedAt)
        sessionRepository().getSession(session.sessionId)!!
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

    private fun firstSessionExerciseId(sessionId: String) = runBlocking {
        sessionRepository().getSessionExercises(sessionId).sortedBy { it.exerciseOrder }.first().sessionExerciseId
    }

    /** The current text of an input field, verified through its editable-text semantics. */
    private fun ComposeTestRule.fieldText(tag: String): String =
        onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text

    /**
     * Scrolls the workout list until [tag] is displayed; [swipes] retries tolerate the
     * transient node-less window a debounced autosave reload can create (the established
     * Task 5 UI-test pattern).
     */
    private fun ComposeTestRule.scrollWorkoutListUntilVisible(tag: String, containerTag: String) {
        var lastError: Throwable? = null
        repeat(6) {
            runCatching { scrollUntilVisible(tag, containerTag) }
                .onSuccess { return }
                .onFailure { lastError = it }
            waitForIdle()
        }
        throw lastError ?: AssertionError("Could not scroll to '$tag' in '$containerTag'")
    }

    /**
     * Scrolls the workout list until [tag] is displayed; [downward] swipes back toward the top.
     * Both the display probe and the swipe tolerate a missing node/container so a transient
     * state swap cannot fail the test (the established Task 4 corrective pattern).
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
}