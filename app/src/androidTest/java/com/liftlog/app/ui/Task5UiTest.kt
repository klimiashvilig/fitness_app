package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.ui.bodyweight.localDateTimeToUtcMillis
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI coverage for Task 5 (`LIFTLOG_TASK5_PROMPT.md` §8) on an isolated encrypted
 * test database: the real History list, the historical detail, editing a completed session
 * from History (KI-10), scoped deletion with confirmation, the bodyweight section (CRUD +
 * latest/previous summary), the Home summaries with both navigation targets, and
 * persistence across activity recreation.
 *
 * Fixtures are written through the repositories (the database is the only source of truth),
 * and every "persisted" assertion re-reads the repository after the UI action.
 */
@RunWith(AndroidJUnit4::class)
class Task5UiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_task5")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** Wipes sessions, routines, and measurements between tests (isolated fixtures only). */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
            liftLogAppUnderTest().container.routineRepository
                .getRoutines().forEach { liftLogAppUnderTest().container.routineRepository.deleteRoutine(it.routineId) }
            bodyweightRepository().getMeasurements()
                .forEach { bodyweightRepository().deleteMeasurement(it.measurementId) }
        }
    }

    // ---- 1. History empty state ----

    @Test
    fun historyEmptyStateOffersStartingAWorkout() {
        openHistory()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_empty")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("history_start_workout").performClick()
        // The empty state routes to the Train tab, where workouts are started (plan §5.2).
        composeRule.awaitText("New routine")
    }

    // ---- 2. Completed sessions shown; unfinished absent ----

    @Test
    fun historyShowsCompletedSessionsAndNeverUnfinishedOnes() {
        val exercise = saveExercise("T5 List ${uid()}")
        val completed = seedCompletedSession(
            "T5 Shown ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
        )
        seedUnfinishedSession("T5 Unfinished ${uid()}", listOf(SessionFixture(exercise.exerciseId, sets = 1)))

        openHistory()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_row_${completed.sessionId}")).fetchSemanticsNodes().isNotEmpty()
        }
        // The unfinished session must never masquerade as completed history (plan §7.2).
        composeRule.waitForIdle()
        assertTrue(
            "Unfinished sessions must not appear in History",
            composeRule.onAllNodesWithText("T5 Unfinished", substring = true).fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- 3. Detail shows every persisted value ----

    @Test
    fun detailShowsExercisesSetsTargetsWarmUpAndCompletion() {
        val bench = saveExercise("T5 Bench ${uid()}")
        val squat = saveExercise("T5 Squat ${uid()}")
        val session = seedCompletedSession(
            "T5 Detail ${uid()}",
            listOf(
                SessionFixture(bench.exerciseId, sets = 2),
                SessionFixture(squat.exerciseId, sets = 0),
            ),
            sessionNotes = "T5 session note",
            firstExerciseNotes = "T5 exercise note",
            startedAt = 1_000_000L,
            completedAt = 1_060_000L,
        )
        val exercises = runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
        val benchSets = runBlocking { sessionRepository().getSets(exercises[0].sessionExerciseId) }
        runBlocking {
            sessionRepository().saveSet(
                benchSets[0].copy(weightKg = 60.0, actualReps = 8, targetRepMin = 6, targetRepMax = 8, isWarmup = true, isCompleted = true, rir = 2),
            )
            // Set 2 keeps every value absent: weight/reps/RIR null, target unspecified,
            // incomplete — the seeding fills sets by default, so clear it explicitly.
            sessionRepository().saveSet(
                benchSets[1].copy(
                    weightKg = null,
                    actualReps = null,
                    targetRepMin = null,
                    targetRepMax = null,
                    isWarmup = false,
                    isCompleted = false,
                    rir = null,
                ),
            )
        }

        openHistory()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_row_${session.sessionId}")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("history_row_${session.sessionId}").performClick()

        // Header facts: duration derived from the stored timestamps, never negative.
        composeRule.awaitText("Duration 1 min")
        // The screen renders the note with its "Notes: " prefix — scrollToText matches exactly.
        composeRule.scrollToText("Notes: T5 session note", containerTag = "detail_list")
        // The warm-up completed set with its explicit target range and RIR.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Warm-up 1 · 60 kg · 8 reps · target 6–8 · RIR 2 · completed", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The empty set stays visibly absent: no invented weight/reps, explicit unspecified
        // target. Its status is derived — a set with nothing logged reads "not logged". The
        // set line is one merged Text node, so substring assertions run on the row scrolled
        // into view by its tag.
        composeRule.scrollUntilVisible("detail_set_0_1", "detail_list")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("target unspecified", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("not logged", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        // Exercise and session notes; the second exercise honestly has no sets.
        composeRule.scrollToText("Notes: T5 exercise note", containerTag = "detail_list")
        composeRule.scrollToText("No sets logged for this exercise.", containerTag = "detail_list")
    }

    // ---- 4. Edit a completed session from History; result persists in detail ----

    @Test
    fun editingACompletedSessionFromHistoryPersistsWithoutReopening() {
        val exercise = saveExercise("T5 Edit ${uid()}")
        val session = seedCompletedSession(
            "T5 Edit target ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
            startedAt = 2_000_000L,
            completedAt = 2_600_000L,
        )
        val completedAtBefore = runBlocking { sessionRepository().getSession(session.sessionId) }!!.completedAt

        openDetailFor(session.sessionId)
        // The edit button can sit below the fold on the detail list — scroll it into view.
        composeRule.scrollUntilVisible("detail_edit", "detail_list")
        composeRule.onNodeWithTag("detail_edit").performClick()
        composeRule.expandSets(0)

        // The completed-session editor: autosave is stated explicitly; nothing to finish.
        // The notice is the list's LAST item — scroll it into view before asserting (lazy
        // items below the fold are not composed).
        composeRule.scrollWorkoutListUntilVisible("completed_edit_notice", "workout_list")
        // The notice is the list's last item — the reps field is now far above the fold, and
        // a tap on a clipped node is a silent no-op: scroll back UP with real input (the
        // down-only scroll helpers can't move the content back) before opening the dropdown.
        repeat(6) {
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
        }
        composeRule.selectDropdownOption("reps_field_0_0", "7")
        composeRule.awaitCondition {
            runBlocking { sessionRepository().getSets(firstSessionExerciseId(session.sessionId)).single() }
                .actualReps == 7
        }
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()

        // Back on the detail: the persisted edit is shown, identity/timestamps unchanged.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("7 reps", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val after = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals(session.sessionId, after.sessionId)
        assertEquals(completedAtBefore, after.completedAt)
        assertEquals(2_000_000L, after.startedAt)
        assertNull("Editing history must never create an active workout", runBlocking { sessionRepository().getInProgressSession() })
    }

    // ---- 5. Delete dialog: cancel preserves; confirm deletes only the selected session ----

    @Test
    fun deleteDialogCancelPreservesAndConfirmDeletesOnlyTheSelectedSession() {
        val exercise = saveExercise("T5 Delete ${uid()}")
        val doomed = seedCompletedSession("T5 Doomed ${uid()}", listOf(SessionFixture(exercise.exerciseId, sets = 1)))
        val keeper = seedCompletedSession("T5 Keeper ${uid()}", listOf(SessionFixture(exercise.exerciseId, sets = 1)))

        openDetailFor(doomed.sessionId)
        composeRule.onNodeWithTag("detail_delete").performClick()
        composeRule.awaitText("Delete this workout?")
        // Cancel performs no write.
        composeRule.onNodeWithTag("detail_delete_cancel").performClick()
        composeRule.waitForIdle()
        assertNotNull(runBlocking { sessionRepository().getSession(doomed.sessionId) })

        // Confirm deletes exactly the selected session and its owned rows.
        composeRule.onNodeWithTag("detail_delete").performClick()
        composeRule.awaitText("Delete this workout?")
        composeRule.onNodeWithTag("detail_delete_confirm").performClick()
        // Navigation returns to History, refreshed reactively (the list query re-emits).
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_row_${keeper.sessionId}")).fetchSemanticsNodes().isNotEmpty()
        }
        assertNull(runBlocking { sessionRepository().getSession(doomed.sessionId) })
        assertEquals(0, runBlocking { sessionRepository().getSessionExercises(doomed.sessionId) }.size)
        assertNotNull(runBlocking { sessionRepository().getSession(keeper.sessionId) })
        assertTrue(
            "The deleted session must be gone from the list",
            composeRule.onAllNodes(hasTestTag("history_row_${doomed.sessionId}")).fetchSemanticsNodes().isEmpty(),
        )
    }

    // ---- 6. Bodyweight empty state and add flow ----

    @Test
    fun bodyweightEmptyStateAndAddFlow() {
        openProgress()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_empty")).fetchSemanticsNodes().isNotEmpty()
        }
        // The bodyweight section sits below the demo chart card — scroll before tapping
        // (clipped nodes cannot receive taps).
        composeRule.scrollUntilVisible("bodyweight_add", "progress_list")
        composeRule.onNodeWithTag("bodyweight_add").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_editor")).fetchSemanticsNodes().isNotEmpty()
        }

        // A new measurement defaults to the current local date/time; the test overrides all
        // fields with an unambiguous, verifiable instant — the date via the year/month/day
        // dropdowns, the time typed.
        composeRule.setFieldText("bodyweight_weight_input", "82.5")
        composeRule.selectDropdownOption("bodyweight_year", "2026")
        composeRule.selectDropdownOption("bodyweight_month", "12")
        composeRule.selectDropdownOption("bodyweight_day", "1")
        composeRule.setFieldText("bodyweight_time_input", "07:15")
        composeRule.setFieldText("bodyweight_notes_input", "T5 morning weigh-in")
        // The sheet is taller now (three date dropdowns) — scroll Save above the keyboard.
        composeRule.onNodeWithTag("bodyweight_editor")
            .performScrollToNode(hasTestTag("bodyweight_save"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bodyweight_save").performClick()

        // The row and the summary reflect the persisted record.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            // Poll the node list instead of fetching directly: fetchSemanticsNode() throws
            // (escaping waitUntil) during transient recomposition windows after the sheet
            // dismisses — observed once on the API 31 emulator. Same assertion, flake-proof.
            composeRule.onAllNodes(hasTestTag("bodyweight_latest"))
                .fetchSemanticsNodes()
                .any { node ->
                    node.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                        .any { it.text == "82.5 kg" }
                }
        }
        // One measurement: the difference is "First measurement", never a fake zero.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_delta"))
                .fetchSemanticsNodes()
                .any { node ->
                    node.config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                        .any { it.text == "First measurement" }
                }
        }
        val stored = runBlocking { bodyweightRepository().getMeasurements() }.single()
        assertEquals(82.5, stored.weightKg, 0.0)
        assertEquals("T5 morning weigh-in", stored.notes)
        assertEquals(
            requireNotNull(localDateTimeToUtcMillis("2026-12-01", "07:15")),
            stored.measuredAt,
        )
    }

    // ---- 7. Edit a measurement: timestamp, weight, and note all update ----

    @Test
    fun editingAMeasurementUpdatesTimestampWeightAndNote() {
        val originalInstant = requireNotNull(localDateTimeToUtcMillis("2026-11-20", "06:00"))
        val seeded = runBlocking {
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", originalInstant, 80.0, null, "old note", 0L, 0L),
            )
        }
        openProgress()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_edit_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.scrollUntilVisible("bodyweight_edit_0", "progress_list")
        composeRule.onNodeWithTag("bodyweight_edit_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_editor")).fetchSemanticsNodes().isNotEmpty()
        }
        // The edit sheet is prepopulated from the stored instant (local date/time).
        composeRule.awaitCondition { fieldText("bodyweight_weight_input") == "80" }

        composeRule.setFieldText("bodyweight_weight_input", "81.5")
        composeRule.selectDropdownOption("bodyweight_year", "2026")
        composeRule.selectDropdownOption("bodyweight_month", "12")
        composeRule.selectDropdownOption("bodyweight_day", "2")
        composeRule.setFieldText("bodyweight_time_input", "08:45")
        composeRule.setFieldText("bodyweight_notes_input", "T5 edited note")
        composeRule.onNodeWithTag("bodyweight_editor")
            .performScrollToNode(hasTestTag("bodyweight_save"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bodyweight_save").performClick()

        composeRule.awaitCondition {
            runBlocking { bodyweightRepository().getMeasurement(seeded.measurementId) }?.weightKg == 81.5
        }
        val edited = runBlocking { bodyweightRepository().getMeasurement(seeded.measurementId) }!!
        // Same row identity; the stored instant is exactly the edited local date/time.
        assertEquals(seeded.measurementId, edited.measurementId)
        assertEquals(requireNotNull(localDateTimeToUtcMillis("2026-12-02", "08:45")), edited.measuredAt)
        assertEquals("T5 edited note", edited.notes)
    }

    // ---- 8. Bodyweight delete confirmation and summary recalculation ----

    @Test
    fun deletingTheLatestMeasurementRecalculatesTheSummary() {
        val older = runBlocking {
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", requireNotNull(localDateTimeToUtcMillis("2026-11-01", "07:00")), 82.0, null, null, 0L, 0L),
            )
        }
        val newest = runBlocking {
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", requireNotNull(localDateTimeToUtcMillis("2026-11-08", "07:00")), 80.5, null, null, 0L, 0L),
            )
        }
        openProgress()
        // The summary shows the latest minus previous: 80.5 − 82.0 = −1.5 kg.
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("-1.5 kg vs previous measurement", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Cancel leaves the record unchanged.
        composeRule.scrollUntilVisible("bodyweight_delete_0", "progress_list")
        composeRule.onNodeWithTag("bodyweight_delete_0").performClick()
        composeRule.awaitText("Delete this measurement?")
        composeRule.onNodeWithTag("bodyweight_delete_cancel").performClick()
        composeRule.waitForIdle()
        assertNotNull(runBlocking { bodyweightRepository().getMeasurement(newest.measurementId) })

        // Confirm deletes the newest; latest/previous recalculate from what remains.
        composeRule.scrollUntilVisible("bodyweight_delete_0", "progress_list")
        composeRule.onNodeWithTag("bodyweight_delete_0").performClick()
        composeRule.awaitText("Delete this measurement?")
        composeRule.onNodeWithTag("bodyweight_delete_confirm").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_row_0")).fetchSemanticsNodes().isNotEmpty() &&
                runBlocking { bodyweightRepository().getMeasurement(newest.measurementId) } == null
        }
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("First measurement").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(older.measurementId, runBlocking { bodyweightRepository().getLatestMeasurement() }!!.measurementId)
    }

    // ---- 9. Home summaries and both navigation targets ----

    @Test
    fun homeShowsSummariesAndNavigatesToDetailAndProgress() {
        val exercise = saveExercise("T5 Home ${uid()}")
        val session = seedCompletedSession(
            "T5 Home workout ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
            startedAt = 3_000_000L,
            completedAt = 3_540_000L, // 9 minutes
        )
        runBlocking {
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", requireNotNull(localDateTimeToUtcMillis("2026-11-01", "07:00")), 82.0, null, null, 0L, 0L),
            )
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", requireNotNull(localDateTimeToUtcMillis("2026-11-05", "07:30")), 81.6, null, null, 0L, 0L),
            )
        }

        // Home is the start destination: both summaries are already composed.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("home_last_workout")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_last_workout").performClick()
        // Tap target 1: the session's History detail.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("Back").performClick()

        // Tap target 2: the Progress tab's bodyweight section (latest − previous = −0.4 kg).
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("home_bodyweight")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_bodyweight").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("-0.4 kg vs previous measurement", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        openHistory()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_row_${session.sessionId}")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // ---- 10. Persistence across activity recreation ----

    @Test
    fun historicalEditAndMeasurementSurviveActivityRecreation() {
        val exercise = saveExercise("T5 Recreate ${uid()}")
        val session = seedCompletedSession(
            "T5 Recreate workout ${uid()}",
            listOf(SessionFixture(exercise.exerciseId, sets = 1)),
        )
        runBlocking {
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", requireNotNull(localDateTimeToUtcMillis("2026-10-10", "09:15")), 79.9, null, "recreate note", 0L, 0L),
            )
        }

        // A historical edit through the editor…
        openDetailFor(session.sessionId)
        composeRule.scrollUntilVisible("detail_edit", "detail_list")
        composeRule.onNodeWithTag("detail_edit").performClick()
        composeRule.expandSets(0)
        composeRule.scrollWorkoutListUntilVisible("completed_edit_notice", "workout_list")
        composeRule.setFieldText("weight_field_0_0", "88")
        composeRule.awaitCondition {
            runBlocking { sessionRepository().getSets(firstSessionExerciseId(session.sessionId)).single() }
                .weightKg == 88.0
        }
        composeRule.scrollWorkoutListUntilVisible("completed_edit_done", "workout_list")
        composeRule.onNodeWithTag("completed_edit_done").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }

        // …and a measurement, both re-read from the database after the activity is recreated.
        composeRule.runOnUiThread { composeRule.activity.recreate() }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_list")).fetchSemanticsNodes().isNotEmpty()
        }
        // The edited weight is re-read from the database into the set line (substring of the
        // merged row text — the row sits near the top, no scrolling needed).
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("88 kg", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        openProgress()
        // The bodyweight section sits below the demo chart card — scroll it into view.
        composeRule.scrollUntilVisible("bodyweight_row_0", "progress_list")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("79.9 kg").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bodyweight_row_notes_0").assertIsDisplayed()
    }

    // ---- helpers ----

    /**
     * [scrollUntilVisible] against the workout list, with retries: the debounced autosave
     * commit ends with an in-place reload, and touch injection can race that recomposition
     * (the list's container node is transiently unqueryable). Retrying until the list is
     * stable keeps the completed-session edit flow deterministic on the slow emulators.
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

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun bodyweightRepository() = liftLogAppUnderTest().container.bodyweightRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** One exercise slot of a fixture session: [sets] sets, each one completed with values. */
    private data class SessionFixture(val exerciseId: String, val sets: Int)

    private fun openHistory() {
        composeRule.onNodeWithText("History").performClick()
    }

    private fun openProgress() {
        composeRule.onNodeWithText("Progress").performClick()
    }

    /** Opens a session's detail from the History list and waits for it to load. */
    private fun openDetailFor(sessionId: String) {
        openHistory()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("history_row_$sessionId")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("history_row_$sessionId").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("detail_duration")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun firstSessionExerciseId(sessionId: String) = runBlocking {
        sessionRepository().getSessionExercises(sessionId).sortedBy { it.exerciseOrder }.first().sessionExerciseId
    }

    /** Creates a completed session with the given exercise slots; every set is completed with values. */
    private fun seedCompletedSession(
        name: String,
        fixtures: List<SessionFixture>,
        sessionNotes: String? = null,
        firstExerciseNotes: String? = null,
        startedAt: Long = 1_000L,
        completedAt: Long = 2_000L,
    ) = runBlocking {
        val session = sessionRepository().startEmptyWorkout(name, startedAt)
        fixtures.forEachIndexed { index, fixture ->
            val sessionExercise = sessionRepository().addExercise(session.sessionId, fixture.exerciseId)
            if (index == 0 && firstExerciseNotes != null) {
                sessionRepository().saveSessionExercise(sessionExercise.copy(notes = firstExerciseNotes))
            }
            repeat(fixture.sets) {
                val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
                sessionRepository().saveSet(
                    set.copy(weightKg = 70.0 + it, actualReps = 5, isCompleted = true),
                )
            }
        }
        if (sessionNotes != null) {
            sessionRepository().saveSession(sessionRepository().getSession(session.sessionId)!!.copy(notes = sessionNotes))
        }
        sessionRepository().completeSession(session.sessionId, completedAt)
        sessionRepository().getSession(session.sessionId)!!
    }

    private fun seedUnfinishedSession(name: String, fixtures: List<SessionFixture>) = runBlocking {
        val session = sessionRepository().startEmptyWorkout(name, System.currentTimeMillis())
        fixtures.forEach { fixture ->
            sessionRepository().addExercise(session.sessionId, fixture.exerciseId)
        }
        session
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

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text
}