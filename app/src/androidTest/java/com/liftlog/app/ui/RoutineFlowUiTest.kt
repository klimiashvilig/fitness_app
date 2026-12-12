package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.LoadMode
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 3 UI coverage for the routine/template flows (plan §5.2/§6.3) against an isolated
 * encrypted test database (see [UiTestSupport]): create a routine with exercises picked
 * from the library, configure slot defaults with validation feedback, reorder slots,
 * persist through the repository, duplicate as an independent copy, and delete behind a
 * confirmation dialog.
 */
@RunWith(AndroidJUnit4::class)
class RoutineFlowUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_routines")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Test
    fun createRoutineWithExercisesDefaultsAndReorderPersists() {
        val name = "UI Push ${UUID.randomUUID().toString().take(8)}"

        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)

        // Add Bench Press, then Squat, via the picker (search + row tap).
        addExerciseFromPicker("bench", "Bench Press")
        composeRule.awaitText("3 sets")
        addExerciseFromPicker("squat", "Squat")
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Squat").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("Bench Press", slotName(0))
        assertEquals("Squat", slotName(1))

        // Reorder: move Squat (index 1) up.
        composeRule.onNodeWithTag("slot_move_up_1").performClick()
        assertEquals("Squat", slotName(0))
        assertEquals("Bench Press", slotName(1))

        // Configure the Bench Press slot (now index 1): 5 sets, 6–8 reps, 90 s rest.
        // The sheet's content scrolls internally on small screens: each lower control is
        // scrolled into view before it is touched (composed-but-clipped nodes take no taps).
        composeRule.onNodeWithTag("slot_tune_1").performClick()
        composeRule.awaitText("Exercise defaults")
        composeRule.setFieldText("slot_sets", "5")
        composeRule.setFieldText("slot_rep_min", "6")
        composeRule.setFieldText("slot_rep_max", "8")
        composeRule.scrollUntilVisible("slot_rest", "slot_defaults_sheet")
        composeRule.setFieldText("slot_rest", "90")
        composeRule.scrollUntilVisible("sheet_apply", "slot_defaults_sheet")
        composeRule.onNodeWithTag("sheet_apply").performClick()
        composeRule.awaitText("5 sets × 6–8 · 90 s rest")

        // Saving returns to the screen that opened the editor and confirms once there.
        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()
        composeRule.awaitText("Routine created")

        // The real routine list shows the persisted routine.
        composeRule.awaitText(name)

        // Persistence proof through the repository (the database is the source of truth).
        val routine = runBlocking {
            liftLogAppUnderTest().container.routineRepository
                .getRoutines()
                .first { it.name == name }
        }
        val slots = runBlocking {
            liftLogAppUnderTest().container.routineRepository.getRoutineExercises(routine.routineId)
        }
        assertEquals(listOf("Squat", "Bench Press"), slots.map { slotNameForExercise(it.exerciseId) })
        assertEquals(listOf(1, 2), slots.map { it.exerciseOrder })
        val benchSlot = slots.first { slotNameForExercise(it.exerciseId) == "Bench Press" }
        assertEquals(5, benchSlot.targetSets)
        assertEquals(6, benchSlot.defaultRepMin)
        assertEquals(8, benchSlot.defaultRepMax)
        assertEquals(90, benchSlot.defaultRestSeconds)
    }

    @Test
    fun slotNoWeightsTogglePersistsAndSnapshotsAtWorkoutStart() {
        val name = "UI Noweight ${UUID.randomUUID().toString().take(8)}"

        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        addExerciseFromPicker("bench", "Bench Press")
        composeRule.awaitText("3 sets")

        // The slot's "No weights" flag is set in the defaults sheet (offered because the
        // exercise's base load mode records external weight).
        composeRule.onNodeWithTag("slot_tune_0").performClick()
        composeRule.awaitText("Exercise defaults")
        composeRule.scrollUntilVisible("slot_no_weights", "slot_defaults_sheet")
        composeRule.onNodeWithTag("slot_no_weights").performClick()
        composeRule.scrollUntilVisible("sheet_apply", "slot_defaults_sheet")
        composeRule.onNodeWithTag("sheet_apply").performClick()
        composeRule.awaitText("3 sets · no weights")

        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()
        composeRule.awaitText("Routine created")
        composeRule.awaitText(name)

        // Persisted on the routine slot itself.
        val routine = runBlocking {
            liftLogAppUnderTest().container.routineRepository
                .getRoutines().first { it.name == name }
        }
        val slot = runBlocking {
            liftLogAppUnderTest().container.routineRepository
                .getRoutineExercises(routine.routineId).single()
        }
        assertTrue("The flag must persist on the routine slot", slot.noWeights)

        // And snapshotted into the session exercise when a workout starts from the routine:
        // an external-weight exercise under "No weights" records NO_EXTERNAL_LOAD. Started
        // through the repository (the class shares one database across tests, so the session
        // is deleted again afterwards — later tests must see a clean Train screen).
        val started = runBlocking {
            liftLogAppUnderTest().container.sessionRepository
                .startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis())
        }
        val sessionExercise = runBlocking {
            liftLogAppUnderTest().container.sessionRepository
                .getSessionExercises(started.sessionId).single()
        }
        assertEquals(LoadMode.NO_EXTERNAL_LOAD, sessionExercise.loadMode)
        runBlocking {
            liftLogAppUnderTest().container.sessionRepository.deleteSession(started.sessionId)
        }
    }

    @Test
    fun slotDefaultsValidationBlocksInvertedRanges() {
        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", "UI Validate ${UUID.randomUUID().toString().take(8)}")
        addExerciseFromPicker("squat", "Squat")

        composeRule.onNodeWithTag("slot_tune_0").performClick()
        composeRule.awaitText("Exercise defaults")

        // Inverted range -> inline error + Apply disabled (repository boundary re-checks).
        composeRule.setFieldText("slot_rep_min", "9")
        composeRule.setFieldText("slot_rep_max", "2")
        composeRule.awaitText("Minimum must not exceed maximum")
        composeRule.onNodeWithText("Apply").assertIsNotEnabled()

        // Half-specified range -> also blocked (clear only the min, keep max = 2).
        composeRule.setFieldText("slot_rep_min", "")
        composeRule.awaitText("Enter both bounds or leave both empty")
        composeRule.onNodeWithText("Apply").assertIsNotEnabled()

        // A valid range re-enables Apply and lands in the slot summary. (Apply may sit below
        // the sheet's viewport on small screens — scroll it into view before clicking.)
        composeRule.setFieldText("slot_rep_min", "2")
        composeRule.setFieldText("slot_rep_max", "9")
        composeRule.scrollUntilVisible("sheet_apply", "slot_defaults_sheet")
        composeRule.onNodeWithTag("sheet_apply").performClick()
        composeRule.awaitText("3 sets × 2–9")
    }

    @Test
    fun duplicateCreatesIndependentRoutineCopy() {
        val name = "UI Dup ${UUID.randomUUID().toString().take(8)}"

        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        addExerciseFromPicker("squat", "Squat")
        // Checkpoint 1: the picked slot is in the editor draft.
        composeRule.awaitText("3 sets")
        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()
        composeRule.awaitText("Routine created")
        // Saving returns to the Train list; reopen the routine's editor from its row.
        composeRule.onNodeWithText(name).performClick()
        composeRule.awaitText("Edit routine")
        // Wait until the loaded content is composed (edit mode) before scrolling the list.
        composeRule.awaitText("Save changes")
        // Checkpoint 2: the create flow persisted the slot.
        val createdSlots = runBlocking {
            val created = liftLogAppUnderTest().container.routineRepository
                .getRoutines().first { it.name == name }
            liftLogAppUnderTest().container.routineRepository
                .getRoutineExercises(created.routineId)
        }
        assertEquals("Create flow must persist the picked exercise", 1, createdSlots.size)

        // Duplicate -> the copy's editor opens (pushed on the stack). The copy's name field
        // must contain "(copy)"; hasText checks Text/InputText/EditableText, so the check
        // does not depend on which semantics property carries the field value.
        composeRule.scrollToText("Duplicate routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Duplicate routine").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(
                hasTestTag("routine_name") and hasText("(copy)", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        // Checkpoint 3: the duplicate carried the source's slots into the database.
        val copySlotsAtDuplicate = runBlocking {
            val copy = liftLogAppUnderTest().container.routineRepository
                .getRoutines().first { it.name == "$name (copy)" }
            liftLogAppUnderTest().container.routineRepository
                .getRoutineExercises(copy.routineId)
        }
        assertEquals("Duplicate must copy the source slots", 1, copySlotsAtDuplicate.size)
        // The copy carries the same exercise slots…
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText("Squat").fetchSemanticsNodes().isNotEmpty()
        }
        // …Back returns to the original editor; Back again reaches the Train list with
        // both routines.
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("Edit routine")
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.awaitText("$name (copy)")
        composeRule.onNodeWithText(name).assertIsDisplayed()

        val routines = runBlocking {
            liftLogAppUnderTest().container.routineRepository.getRoutines()
        }
        val original = routines.first { it.name == name }
        val copy = routines.first { it.name == "$name (copy)" }
        assertNotEquals(original.routineId, copy.routineId)
        val originalSlots = runBlocking {
            liftLogAppUnderTest().container.routineRepository.getRoutineExercises(original.routineId)
        }
        val copySlots = runBlocking {
            liftLogAppUnderTest().container.routineRepository.getRoutineExercises(copy.routineId)
        }
        assertEquals(originalSlots.map { it.exerciseId }, copySlots.map { it.exerciseId })
        // Independent identities: the copy's slots are new rows — same exercises, but never
        // shared routine_exercise ids with the source.
        val originalRowIds = originalSlots.map { it.routineExerciseId }.toSet()
        val copyRowIds = copySlots.map { it.routineExerciseId }.toSet()
        assertEquals("The copy must carry one slot row per source slot", originalRowIds.size, copyRowIds.size)
        assertEquals(
            "Duplicate slot rows must be independent (no shared routine_exercise ids)",
            emptySet<String>(),
            originalRowIds.intersect(copyRowIds),
        )
    }

    @Test
    fun deleteRoutineRequiresConfirmation() {
        val name = "UI Del ${UUID.randomUUID().toString().take(8)}"

        openTrain()
        composeRule.onNodeWithText("New routine").performClick()
        composeRule.awaitText("Routine name")
        composeRule.setFieldText("routine_name", name)
        composeRule.scrollToText("Create routine", containerTag = "routine_editor_list")
        composeRule.onNodeWithText("Create routine").performClick()
        composeRule.awaitText("Routine created")
        // Saving returns to the Train list; reopen the routine's editor from its row.
        composeRule.onNodeWithText(name).performClick()
        composeRule.awaitText("Edit routine")
        // Wait until the loaded content is composed (edit mode) before scrolling the list.
        composeRule.awaitText("Save changes")

        // Cancel keeps the routine. Scroll by SCROLL SEMANTICS (deterministic) rather than
        // injected swipe gestures: the gesture path proved unreliable here right after the
        // create→return flow on the small viewport.
        composeRule.onNodeWithTag("routine_editor_list")
            .performScrollToNode(hasText("Delete routine"))
        composeRule.onNodeWithText("Delete routine").performClick()
        composeRule.awaitText("Delete routine?")
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Edit routine").assertIsDisplayed()

        // Confirm deletes it and pops back to the Train list.
        composeRule.onNodeWithText("Delete routine").performClick()
        composeRule.awaitText("Delete routine?")
        composeRule.onNodeWithText("Delete").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithText(name).fetchSemanticsNodes().isEmpty()
        }

        val routines = runBlocking {
            liftLogAppUnderTest().container.routineRepository.getRoutines()
        }
        assertNull(routines.firstOrNull { it.name == name })
    }

    // ---- helpers ----

    private fun openTrain() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitText("New routine")
    }

    /** Opens the picker, searches, and taps the exercise row with [rowText]. */
    private fun addExerciseFromPicker(query: String, rowText: String) {
        composeRule.onNodeWithText("Add exercise").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.pickExerciseFromOpenPicker(query, rowText)
        // Sheet dismissed; back on the editor.
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("picker_search")).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun slotName(index: Int): String {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("slot_name_$index")).fetchSemanticsNodes().isNotEmpty()
        }
        return composeRule.onNodeWithTag("slot_name_$index")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .first()
            .text
    }

    /** Resolves an exercise id to its name through the persisted repository. */
    private fun slotNameForExercise(exerciseId: String): String = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository
            .getExercises(includeArchived = true)
            .first { it.exerciseId == exerciseId }
            .name
    }
}