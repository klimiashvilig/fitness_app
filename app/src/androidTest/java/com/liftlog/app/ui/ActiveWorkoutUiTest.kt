package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 4 UI coverage for the active-workout experience (plan §7) against an isolated encrypted
 * test database (see [UiTestSupport]): start from a routine, start empty and add an exercise,
 * edit a set and complete it explicitly, add/remove/reorder sets, distinguish warm-ups, use
 * previous performance + prefill, finish to an honest summary with post-completion editing, and
 * detect/resume an unfinished workout.
 *
 * Durable assertions read the database back through the repository — the screen is a view over
 * persisted state, never the source of truth. Every test starts from an empty workspace so the
 * shared test database cannot leak routines, sessions, or an in-progress workout between tests.
 */
@RunWith(AndroidJUnit4::class)
class ActiveWorkoutUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_workout")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /**
     * Wipes routines and sessions between tests. LiftLog allows one in-progress workout, so a
     * leftover active session would otherwise block (by design) the next test's start action.
     */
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
    fun startFromRoutineShowsItsExercisesAndConfiguredSets() {
        val routineName = "UI Push ${UUID.randomUUID().toString().take(8)}"
        val bench = saveExercise("UI Bench Press ${UUID.randomUUID().toString().take(8)}")
        createRoutine(routineName, listOf(Triple(bench.exerciseId, 3, 6 to 8)))

        openTrain()
        composeRule.onNodeWithTag("start_routine_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)

        // The routine's exercise and configured set count are shown with their targets.
        composeRule.onNodeWithTag("exercise_name_0").assertIsDisplayed()
        composeRule.onNodeWithTag("set_row_0_0").assertIsDisplayed()
        composeRule.onNodeWithTag("set_row_0_1").assertIsDisplayed()
        composeRule.onNodeWithTag("set_row_0_2").performScrollTo()
        composeRule.onNodeWithTag("set_row_0_2").assertIsDisplayed()
        // The card's ONE aggregate line is the status line (the header aggregate is gone).
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_status_0")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "0 of 3 sets logged",
            composeRule.onNodeWithTag("exercise_status_0")
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .first()
                .text,
        )

        // The session is real, in progress, and carries the approved provenance snapshot.
        val session = inProgressSession()
        assertTrue("A routine start must persist an in-progress session", session != null)
        assertEquals(routineName, session!!.sessionName)
        assertEquals(routineName, session.routineNameSnapshot)
        assertEquals(routineIdFor(routineName), session.routineId)
        assertNull(session.completedAt)
    }

    @Test
    fun emptyWorkoutCanBeStartedAndAnExerciseAdded() {
        val exercise = saveExercise("UI Leg Press ${UUID.randomUUID().toString().take(8)}")

        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker(exercise.name.takeLast(8), exercise.name)
        // The picker routes the pick through the "Set up exercise" step: confirm one set.
        composeRule.confirmExerciseSetup(setCount = "1")

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
        // The setup step persists the confirmed set; "Add set" appends another.
        composeRule.awaitCondition {
            runBlocking {
                val sessionExercise = sessionRepository().getSessionExercises(inProgressSession()!!.sessionId)
                    .single()
                sessionRepository().getSets(sessionExercise.sessionExerciseId).size == 1
            }
        }
        composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        val session = inProgressSession()!!
        val sessionExercises = runBlocking { sessionRepository().getSessionExercises(session.sessionId) }
        assertEquals(1, sessionExercises.size)
        assertEquals(exercise.exerciseId, sessionExercises[0].exerciseId)
        assertEquals(2, runBlocking { sessionRepository().getSets(sessionExercises[0].sessionExerciseId) }.size)
    }

    @Test
    fun workoutPickerOffersTheBuiltInCatalogOnAFreshDatabase() {
        // The isolated test database has never opened the exercise library, so reaching the
        // picker from a workout must seed the frozen catalog itself (ARCHITECTURE.md §5.4).
        openTrain()
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("No exercises yet")
        composeRule.onNodeWithTag("add_exercise_button").performClick()
        composeRule.awaitText("Bench Press")

        // Picking it starts a real session exercise from the catalog — through the setup step.
        composeRule.onNodeWithText("Bench Press").performClick()
        composeRule.confirmExerciseSetup(setCount = "1")
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        val seeded = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository.getExercises(includeArchived = true)
        }
        assertTrue(
            "The catalog must be seeded from the workout path",
            seeded.any { it.name == "Bench Press" && !it.isCustom },
        )
    }

    @Test
    fun completionIsDerivedLiveFromTheLoggedChannels() {
        val exercise = saveExercise("UI Squat ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Legs ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 2, 5 to 8)))

        openWorkoutForRoutine()

        // Weight only: the set is NOT logged — the status indicator says so (never color-only).
        typeAndCommit("weight_field_0_0", "100")
        composeRule.awaitCondition { committedSets().first().weightKg == 100.0 }
        composeRule.awaitContentDescriptionContains("set_status_0_0", "not logged")

        // Reps complete the required channels: logged immediately, no manual control involved.
        composeRule.selectDropdownOption("reps_field_0_0", "6")
        composeRule.awaitCondition { committedSets().first().actualReps == 6 }
        composeRule.awaitCondition {
            committedSets().first().isCompleted && !committedSets()[1].isCompleted
        }
        composeRule.awaitContentDescriptionContains("set_status_0_0", "logged, met target")

        // Override the target range above the logged reps through the details sheet:
        // the live status flips to FAILED (below target) — still logged, still performed.
        composeRule.onNodeWithTag("set_details_0_0").performClick()
        composeRule.awaitText("Set 1 details")
        composeRule.setFieldText("set_target_min_0_0", "7")
        composeRule.setFieldText("set_target_max_0_0", "8")
        composeRule.onNodeWithTag("set_details_apply").performClick()
        composeRule.awaitCondition {
            val set = committedSets().first()
            set.targetRepMin == 7 && set.targetRepMax == 8
        }
        composeRule.awaitContentDescriptionContains("set_status_0_0", "failed: below target")

        // Clearing a required value un-logs the set.
        composeRule.selectDropdownOption("reps_field_0_0", "none")
        composeRule.awaitCondition { !committedSets().first().isCompleted }
        composeRule.awaitContentDescriptionContains("set_status_0_0", "not logged")
    }

    @Test
    fun noWeightsToggleConfirmsThenClearsLoggedWeightsAndKeepsReps() {
        val exercise = saveExercise("UI Noweight ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI NW routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, null to null)))

        openWorkoutForRoutine()
        typeAndCommit("weight_field_0_0", "80")
        composeRule.selectDropdownOption("reps_field_0_0", "5")
        composeRule.awaitCondition {
            val set = committedSets().first()
            set.weightKg == 80.0 && set.actualReps == 5
        }

        // The per-exercise "No weights" switch now lives in the Adjust sheet: flipping it on
        // clears stored weights — the sheet confirms first and names how many sets are affected.
        composeRule.onNodeWithTag("exercise_adjust_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_adjust_sheet").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("adjust_no_weights").performClick()
        composeRule.onNodeWithTag("adjust_apply").performClick()
        composeRule.awaitText("Turn off weights?")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText(
                "This clears the logged weights of 1 set in this exercise.",
                substring = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("adjust_no_weights_confirm").performClick()

        // The session exercise snapshots NO_EXTERNAL_LOAD and the stored weights are gone —
        // reps survive.
        composeRule.awaitCondition {
            committedExercises().single().loadMode == LoadMode.NO_EXTERNAL_LOAD
        }
        composeRule.awaitCondition {
            val set = committedSets().first()
            set.weightKg == null && set.actualReps == 5
        }
        // The status stays honest: with weight no longer required, the logged reps make the
        // set LOGGED (no target configured → COMPLETED).
        composeRule.onNodeWithTag("set_status_0_0")
            .assertContentDescriptionContains("logged, met target", substring = true)
    }

    @Test
    fun setsCanBeAddedAndRemoved() {
        val exercise = saveExercise("UI Row ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Rows ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 2, null to null)))

        openWorkoutForRoutine()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_1")).fetchSemanticsNodes().isNotEmpty()
        }

        // Add a third set and give it its own weight.
        scrollIntoView("exercise_add_set_0")
        composeRule.onNodeWithTag("exercise_add_set_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_2")).fetchSemanticsNodes().isNotEmpty()
        }
        typeAndCommit("weight_field_0_2", "55")
        composeRule.awaitCondition { committedSets().getOrNull(2)?.weightKg == 55.0 }

        // Sets keep their own values and order (reordering arrows are gone by design).
        composeRule.awaitCondition {
            val sets = committedSets()
            sets.size == 3 && sets[2].weightKg == 55.0 && sets.map { it.setNumber } == listOf(1, 2, 3)
        }

        // Remove a set behind a confirmation; the rest renumber 1..n.
        scrollIntoView("set_details_0_2")
        composeRule.onNodeWithTag("set_details_0_2").performClick()
        composeRule.awaitText("Set 3 details")
        composeRule.onNodeWithTag("set_remove_button").performClick()
        composeRule.awaitText("Remove set 3?")
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.awaitCondition {
            val sets = committedSets()
            sets.size == 2 && sets.map { it.setNumber } == listOf(1, 2)
        }
    }

    @Test
    fun warmUpSetsAreVisuallyDistinguishable() {
        val exercise = saveExercise("UI Warmup ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Warmup routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 2, null to null)))

        openWorkoutForRoutine()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_label_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("Set 1", setLabel(0, 0))

        // "Add warm-up set" inserts BEFORE the first working set and the labels renumber:
        // the new set is Warm-up 1, the working sets stay Set 1 / Set 2.
        listOf("exercise_row_0", "exercise_name_0", "exercise_remove_0", "exercise_add_warmup_0").forEach { tg ->
            runCatching {
                println("DBG-noorder $tg bounds=" +
                    composeRule.onNodeWithTag(tg).fetchSemanticsNode().boundsInRoot)
            }.onFailure { println("DBG-noorder $tg missing") }
        }
        scrollIntoView("exercise_add_warmup_0")
        composeRule.onNodeWithTag("exercise_add_warmup_0").performClick()
        composeRule.awaitCondition {
            committedSets().size == 3 && committedSets().first().isWarmup
        }
        assertEquals("Warm-up 1", setLabel(0, 0))
        assertEquals("Set 1", setLabel(0, 1))
        assertEquals("Set 2", setLabel(0, 2))
        assertFalse(committedSets()[1].isWarmup)
        assertFalse(committedSets()[2].isWarmup)
    }

    @Test
    fun exercisesCanBeRemovedAndReorderedInsideTheSession() {
        val first = saveExercise("UI First ${UUID.randomUUID().toString().take(8)}")
        val second = saveExercise("UI Second ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Order ${UUID.randomUUID().toString().take(8)}"
        createRoutine(
            routineName,
            listOf(
                Triple(first.exerciseId, 1, null to null),
                Triple(second.exerciseId, 1, null to null),
            ),
        )

        openWorkoutForRoutine()
        // The no-weights row makes each exercise card taller, so the second exercise can sit
        // below the fold on the small API 24 viewport: scroll it in first (the established
        // retry pattern tolerates the transient node-less window of an autosave reload).
        repeat(6) {
            runCatching { composeRule.scrollUntilVisible("exercise_row_1", "workout_list") }
            composeRule.waitForIdle()
            if (composeRule.onAllNodes(hasTestTag("exercise_row_1"))
                    .fetchSemanticsNodes().isNotEmpty()) return@repeat
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_1")).fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(second.exerciseId, committedExercises()[1].exerciseId)

        // Move the second exercise above the first. The click retries until the reorder lands
        // (a click injected mid-settle on the slow API 24 emulator can miss); the order check
        // guards against a retry double-firing the move.
        repeat(5) {
            if (committedExercises().map { it.exerciseId } ==
                listOf(second.exerciseId, first.exerciseId)
            ) {
                return@repeat
            }
            scrollIntoView("exercise_move_up_1")
            composeRule.onNodeWithTag("exercise_move_up_1").performClick()
            composeRule.waitForIdle()
        }
        composeRule.awaitCondition {
            committedExercises().map { it.exerciseId } == listOf(second.exerciseId, first.exerciseId)
        }

        // Remove an exercise: it leaves the workout but stays in the library.
        // The reorder above ends in a list reload, and right after that settle the recycled
        // rows can report stale bounds (a coordinate tap then lands elsewhere). A real scroll
        // pass back to the top forces fresh layout before the tap.
        repeat(4) {
            composeRule.onNodeWithTag("workout_list").performTouchInput { swipeDown() }
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithTag("exercise_remove_0").performClick()
        composeRule.awaitText("Remove ${exerciseName(second.exerciseId)}?")
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.awaitCondition { committedExercises().size == 1 }
        assertEquals(listOf(first.exerciseId), committedExercises().map { it.exerciseId })
        val stillInLibrary = runBlocking {
            liftLogAppUnderTest().container.exerciseRepository.getExercise(second.exerciseId)
        }
        assertTrue("Removing from a workout must not delete the exercise", stillInLibrary != null)
    }

    @Test
    fun previousPerformanceIsShownAndPrefillIsOptIn() {
        val exercise = saveExercise("UI Prefill ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Prefill routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 2, 6 to 8)))

        // History fixture: a finished session with one logged, completed set.
        val historySessionId = logAndFinishHistory(routineName, weightKg = 80.0, reps = 8)

        openTrain()
        composeRule.awaitText("No workout in progress")
        composeRule.onNodeWithTag("start_routine_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_prefill_0")).fetchSemanticsNodes().isNotEmpty()
        }

        // The history line shows the compact previous summary: sets · weight · reps
        // (targets belong to the plan, not to this line).
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("1 set · 80 kg · 8 reps", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The new session's sets start empty: previous reps are history, not today's values.
        assertNull(committedSets().first().weightKg)
        assertNull(committedSets().first().actualReps)

        composeRule.onNodeWithTag("exercise_prefill_0").performClick()
        composeRule.awaitCondition { committedSets().first().weightKg == 80.0 }
        val prefilled = committedSets()
        assertEquals(80.0, prefilled[0].weightKg!!, 0.0)
        assertFalse("Prefill must not complete a set", prefilled[0].isCompleted)
        assertNull("Prefill must not copy previous reps", prefilled[0].actualReps)
        assertNotEquals(historySessionId, inProgressSession()!!.sessionId)
        // The history session is untouched.
        val historySets = runBlocking {
            val exercises = sessionRepository().getSessionExercises(historySessionId)
            sessionRepository().getSets(exercises[0].sessionExerciseId)
        }
        assertEquals(80.0, historySets[0].weightKg!!, 0.0)
        assertTrue(historySets[0].isCompleted)
    }

    @Test
    fun finishShowsAnHonestSummaryAndAllowsEditingAfterwards() {
        val exercise = saveExercise("UI Finish ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Finish routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 2, 5 to 6)))

        openWorkoutForRoutine()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_1")).fetchSemanticsNodes().isNotEmpty()
        }
        // Log set 1 by entering its channels — completion is derived, never toggled.
        typeAndCommit("weight_field_0_0", "80")
        composeRule.awaitCondition { committedSets().first().weightKg == 80.0 }
        composeRule.selectDropdownOption("reps_field_0_0", "6")
        composeRule.awaitCondition { committedSets().first().isCompleted }
        val sessionId = inProgressSession()!!.sessionId

        composeRule.scrollUntilVisible("finish_workout", "workout_list")
        composeRule.onNodeWithTag("finish_workout").performClick()
        composeRule.awaitText("Workout finished")
        // KI-11 (Task 5): "Workout finished" is now also the snackbar text, so awaitText can be
        // satisfied by the snackbar alone — before the summary's lazy list has placed
        // summary_counts. Poll for the displayed state (the established Task 5 pattern) instead
        // of asserting once at an arbitrary moment of the first frame.
        composeRule.awaitCondition {
            runCatching { composeRule.onNodeWithTag("summary_counts").assertIsDisplayed() }.isSuccess
        }
        // The honest counts: set 1 logged (completed), set 2 not logged — never claimed as
        // logged work.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("2 sets · 1 completed · 0 failed", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("1 not logged", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        val session = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertTrue("Finishing must store completed_at", session.completedAt != null)

        // Post-completion editing keeps identity and the completion timestamp. The finish
        // snackbar can still be on screen here, and a snackbar on screen intercepts the test
        // harness's click dispatch; the summary header shares the snackbar's text, so the
        // dismissal is observed by node count (header alone = dismissed).
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("Workout finished")).fetchSemanticsNodes().size <= 1
        }
        val completedAt = session.completedAt
        composeRule.onNodeWithTag("summary_edit").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_row_0_1")).fetchSemanticsNodes().isNotEmpty()
        }
        // The toggle row added above the list can leave the second row clipped after the
        // re-entry: scroll it into view before opening its dropdown.
        scrollIntoView("reps_field_0_1")
        composeRule.selectDropdownOption("reps_field_0_1", "6")
        composeRule.awaitCondition { setsOf(sessionId)[1].actualReps == 6 }
        composeRule.onNodeWithContentDescription("Back").performClick()

        val after = runBlocking { sessionRepository().getSession(sessionId) }!!
        assertEquals(sessionId, after.sessionId)
        assertEquals(completedAt, after.completedAt)
        assertEquals(6, setsOf(sessionId)[1].actualReps)
        // Editing a completed session never reopens it, and Train shows no resume action.
        assertNull(runBlocking { sessionRepository().getInProgressSession() })
        composeRule.awaitText("No workout in progress")
    }

    @Test
    fun unfinishedWorkoutIsDetectedAndResumedInsteadOfDuplicated() {
        val exercise = saveExercise("UI Resume ${UUID.randomUUID().toString().take(8)}")
        val routineName = "UI Resume routine ${UUID.randomUUID().toString().take(8)}"
        createRoutine(routineName, listOf(Triple(exercise.exerciseId, 1, null to null)))

        openWorkoutForRoutine()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("weight_field_0_0")).fetchSemanticsNodes().isNotEmpty()
        }
        typeAndCommit("weight_field_0_0", "65")
        composeRule.awaitCondition { committedSets().first().weightKg == 65.0 }
        val activeSessionId = inProgressSession()!!.sessionId

        // Leaving and returning: the Train tab offers the resume action, not a new session.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("resume_workout")).fetchSemanticsNodes().isNotEmpty()
        }
        // Starting something else is refused with an explicit prompt (never silent).
        composeRule.onNodeWithTag("start_empty_workout").performClick()
        composeRule.confirmWorkoutNameDialog()
        composeRule.awaitText("Workout already in progress")
        composeRule.onNodeWithText("Not now").performClick()
        assertEquals(1, runBlocking { sessionRepository().getSessions() }.size)

        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
        // The resumed session is the same record with its value intact.
        assertEquals(activeSessionId, inProgressSession()!!.sessionId)
        assertEquals(65.0, committedSets().first().weightKg!!, 0.0)
        assertEquals(1, runBlocking { sessionRepository().getSessions() }.size)
    }

    @Test
    fun pushUpIsBodyweightOnlyInWorkout() {
        // Fresh installs seed the built-in Push-up bodyweight-only. Start a workout with it
        // through the repository, open it from the train resume card, and check the block:
        // reps offered, NO weight field (bodyweight-only, no weight convention).
        runBlocking {
            val sessions = sessionRepository()
            val session = sessions.startEmptyWorkout("Push-up check", System.currentTimeMillis())
            val pushUp = liftLogAppUnderTest().container.exerciseRepository
                .getExercises().first { it.name == "Push-up" }
            assertEquals(LoadMode.BODYWEIGHT_ONLY, pushUp.loadMode)
            sessions.addExerciseWithSets(
                session.sessionId,
                pushUp.exerciseId,
                ExerciseSetupPlan(setCount = 3, targetRepMin = null, targetRepMax = null, targetDurationMinSeconds = null, targetDurationMaxSeconds = null),
            )
        }

        openTrain()
        composeRule.onNodeWithTag("resume_workout").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("exercise_reps_all_0").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(
            "Bodyweight-only push-ups must not offer a weight field",
            0,
            composeRule.onAllNodesWithTag("exercise_weight_all_0").fetchSemanticsNodes().size,
        )
        assertEquals(
            "Bodyweight-only push-ups must not offer a duration field",
            0,
            composeRule.onAllNodesWithTag("exercise_duration_all_0").fetchSemanticsNodes().size,
        )
    }

    // ---- helpers ----

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    /** Starts the workspace's only routine from the Train tab and waits for its set rows. */
    /**
     * Scrolls the tagged control into view before tapping it. A tap on a composed-but-clipped
     * node is a silent no-op, and the taller set cards (status icon, unit selector,
     * no-weights row) push lower controls below the fold on the small API 24 viewport.
     */
    private fun scrollIntoView(tag: String) {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag(tag).performScrollTo()
        composeRule.waitForIdle()
    }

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

    private fun committedSets() = runBlocking {
        val session = inProgressSession() ?: error("No in-progress session")
        sessionRepository().getSessionExercises(session.sessionId)
            .flatMap { sessionRepository().getSets(it.sessionExerciseId) }
    }

    private fun committedExercises() = runBlocking {
        val session = inProgressSession() ?: error("No in-progress session")
        sessionRepository().getSessionExercises(session.sessionId)
    }

    private fun inProgressSession() = runBlocking { sessionRepository().getInProgressSession() }

    /** Sets of one specific session — used after finishing, when nothing is in progress. */
    private fun setsOf(sessionId: String) = runBlocking {
        sessionRepository().getSessionExercises(sessionId)
            .flatMap { sessionRepository().getSets(it.sessionExerciseId) }
    }

    private fun routineIdFor(name: String): String = runBlocking {
        liftLogAppUnderTest().container.routineRepository.getRoutines().first { it.name == name }.routineId
    }

    private fun exerciseName(exerciseId: String): String = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.getExercise(exerciseId)!!.name
    }

    /** Types into a field and commits it the way a user does (IME done action). */
    private fun typeAndCommit(tag: String, value: String) {
        composeRule.setFieldText(tag, value)
        composeRule.onNodeWithTag(tag).performImeAction()
        composeRule.waitForIdle()
    }

    private fun setLabel(exerciseIndex: Int, setIndex: Int): String {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("set_label_${exerciseIndex}_$setIndex"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        return composeRule.onNodeWithTag("set_label_${exerciseIndex}_$setIndex")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .first()
            .text
    }

    /** Creates a finished session from [routineName] with one completed set (history fixture). */
    private fun logAndFinishHistory(routineName: String, weightKg: Double, reps: Int): String = runBlocking {
        val routine = liftLogAppUnderTest().container.routineRepository
            .getRoutines().first { it.name == routineName }
        val session = liftLogAppUnderTest().container.sessionRepository
            .startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis() - 3_600_000L)
        val sessionExercise = sessionRepository().getSessionExercises(session.sessionId).first()
        val set = sessionRepository().getSets(sessionExercise.sessionExerciseId).first()
        sessionRepository().saveSet(set.copy(weightKg = weightKg, actualReps = reps, isCompleted = true))
        sessionRepository().completeSession(session.sessionId, System.currentTimeMillis() - 3_000_000L)
        session.sessionId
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