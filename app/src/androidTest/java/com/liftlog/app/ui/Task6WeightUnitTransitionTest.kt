package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.POUNDS_PER_KILOGRAM
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level regression coverage for the Task 6 CORRECTIVE pass (preserve pending workout
 * weights during unit changes): the kg/lb preference switch must never discard a valid pending
 * weight edit, never silently discard invalid/incomplete input, and never let a pending debounce
 * job reinterpret old-unit text as new-unit text. Storage stays canonical, unrounded kilograms
 * in every scenario, and set identity, repetitions, targets, RIR, completion/warm-up flags,
 * timestamps, and unrelated session data are untouched by the transition.
 *
 * No Compose rule is needed: the test drives the ViewModel's public state and the real
 * DataStore-backed settings repository (the same flow the Settings screen writes), matching the
 * project's instrumentation pattern for ViewModel behavior (there is no JVM seam for
 * AndroidViewModels — ARCHITECTURE.md §7.8). Every assertion runs through the ACTUAL ViewModel
 * transition and persistence behavior — the settings flow reaches the ViewModel's collector,
 * buffers are converted by [ActiveWorkoutViewModel.applyWeightUnit], and commits land in the
 * harness database.
 *
 * Determinism: state observations are bounded polls (never sleeps that create the race), and
 * every scenario is written so that BOTH legal interleavings of the debounce job and the unit
 * transition produce the SAME observable outcome — the tests assert that converged outcome:
 * - the exact canonical kilograms captured at entry time ride along with the buffer
 *   ([pendingWeightKg]), so a job firing before OR after the transition persists the identical
 *   unrounded kilogram value;
 * - the transition holds the write mutex, so no callback can ever pair old-unit text with the
 *   new unit;
 * - rapid consecutive preference changes converge on the latest value regardless of whether the
 *   DataStore flow delivers or conflates intermediate values.
 *
 * Display-text expectations are hardcoded from the architecture's fixed conversion factor
 * (POUNDS_PER_KILOGRAM, two-decimal input precision) — never recomputed with production code —
 * so the tests would fail if the conversion or rounding policy drifted.
 */
@RunWith(AndroidJUnit4::class)
class Task6WeightUnitTransitionTest {

    private val vmRegistry = ManualViewModelRegistry()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task6_unit_transition")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /**
     * Wipes sessions and pins the DataStore preference back to kilograms BEFORE each test: the
     * DataStore is a per-context singleton shared across container replacements, so a leftover
     * pounds value from a previous test (or class) would be emitted to the next ViewModel's
     * collector after its first load and mislabel freshly formatted buffers.
     */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
            settingsRepository().setWeightUnit(WeightUnit.KG)
        }
    }

    /** Cancels manually created ViewModels first, then restores the kilograms default. */
    @After
    fun releaseViewModelsAndResetUnit() {
        vmRegistry.releaseAll()
        runBlocking { settingsRepository().setWeightUnit(WeightUnit.KG) }
    }

    // ---- 1. Valid pending edit during kg → lb ----

    @Test
    fun validPendingEditSurvivesKgToLbTransitionAndPersistsCanonicalKilograms() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val set = vm.state.value.exercises[0].sets[0]

        // A valid uncommitted edit inside the 450 ms debounce window: "120" kg.
        vm.onWeightTextChange(0, 0, "120")
        assertEquals("120", vm.state.value.exercises[0].sets[0].weightText)

        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }

        // The pending edit survives the transition — converted, never replaced by the stored
        // value (100 kg would render "220.46"; 120 kg is "264.55"). Whether the debounce job
        // fired before or after the transition, the exact typed kilograms are persisted.
        awaitBufferText(vm, 0, 0, "264.55")
        awaitSetWeight(session.sessionId, set.setId, 120.0)
        assertNotEquals("220.46", bufferText(vm, 0, 0))
    }

    // ---- 2. Valid pending edit during lb → kg ----

    @Test
    fun validPendingEditSurvivesLbToKgTransitionAndPersistsCanonicalKilograms() {
        setWeightUnit(WeightUnit.LB)
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        val set = vm.state.value.exercises[0].sets[0]
        assertEquals("220.46", set.weightText)

        // A valid uncommitted edit in POUNDS: "250" lb = 113.398… kg (never a round number).
        vm.onWeightTextChange(0, 0, "250")

        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }

        // The buffer is re-rendered from the EXACT canonical value captured at entry — not from
        // display-rounded text — and the commit persists that exact value.
        awaitBufferText(vm, 0, 0, "113.4")
        val expectedKg = 250.0 / POUNDS_PER_KILOGRAM
        awaitSetWeight(session.sessionId, set.setId, expectedKg)
        val stored = runBlocking { sessionRepository().getSet(set.setId) }!!.weightKg!!
        assertEquals("The canonical kilogram value must be bit-exact", expectedKg, stored, 0.0)
    }

    // ---- 3. Invalid/incomplete buffer during a unit change ----

    @Test
    fun invalidBufferKeepsTextAndValidationStateAcrossUnitChanges() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val set = vm.state.value.exercises[0].sets[0]

        vm.onWeightTextChange(0, 0, "abc")
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }

        // The invalid buffer is NEVER replaced by the stored value ("100" / "220.46") — the text
        // survives the transition verbatim, in either interleaving.
        assertEquals("abc", bufferText(vm, 0, 0))

        // The debounced commit marks the inline error; the transition never clears or replaces
        // the buffer's validation state.
        awaitVmCondition(vm) { it.exercises[0].sets[0].inputError != null }
        assertSetWeightUnchanged(session.sessionId, set.setId, 100.0)

        // And a second transition back to kilograms changes nothing about the invalid buffer.
        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }
        assertEquals("abc", bufferText(vm, 0, 0))
        assertNotNull(vm.state.value.exercises[0].sets[0].inputError)
        assertSetWeightUnchanged(session.sessionId, set.setId, 100.0)
    }

    @Test
    fun emptyBufferSurvivesUnitChangesAndCommitsNull() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val set = vm.state.value.exercises[0].sets[0]

        // An intentionally cleared buffer (the explicit discard path) is unit-independent.
        vm.onWeightTextChange(0, 0, "")
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        assertEquals("", bufferText(vm, 0, 0))
        awaitSetWeight(session.sessionId, set.setId, null)

        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }
        assertEquals("", bufferText(vm, 0, 0))
        assertSetWeightUnchanged(session.sessionId, set.setId, null)
    }

    // ---- 4. Debounce callback racing with a unit change ----

    @Test
    fun debounceCommitRacingUnitChangeConvergesOnTheTypedKilograms() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)

        // Hold the write mutex so the typed edit stays pending: the debounce job suspends on the
        // mutex when its delay elapses, and the unit transition suspends behind it — the race is
        // fully queued, never sampled with a sleep.
        assertTrue(vm.lockWriteMutexForTesting())
        vm.onWeightTextChange(0, 0, "80")
        setWeightUnit(WeightUnit.LB)

        // Nothing may run while the mutex is held: the buffer keeps its old-unit text and the
        // state keeps the old unit — no callback can pair them inconsistently.
        assertEquals("80", bufferText(vm, 0, 0))
        assertEquals(WeightUnit.KG, vm.state.value.weightUnit)

        vm.unlockWriteMutexForTesting()

        // Either interleaving converges on the SAME outcome: the exact 80 kg persists and the
        // buffer renders 80 kg in pounds ("176.37") — the job can never persist the old-unit
        // text reinterpreted as pounds (which would have stored 36.29 kg).
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitBufferText(vm, 0, 0, "176.37")
        awaitSetWeight(session.sessionId, vm.state.value.exercises[0].sets[0].setId, 80.0)
    }

    // ---- 5. Rapid consecutive unit changes ----

    @Test
    fun rapidConsecutiveUnitChangesConvergeDeterministically() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0, secondSetKg = 33.333)
        val vm = loadedViewModel(session.sessionId)
        val sets = vm.state.value.exercises[0].sets
        assertEquals("33.33", sets[1].weightText)

        // A valid pending edit, then KG→LB→KG fired back-to-back without waiting. Whether the
        // DataStore flow delivers both changes or conflates them, the system must converge on
        // the latest preference with the pending edit intact.
        vm.onWeightTextChange(0, 0, "120")
        runBlocking {
            settingsRepository().setWeightUnit(WeightUnit.LB)
            settingsRepository().setWeightUnit(WeightUnit.KG)
        }

        // Pending edit back in kilograms, untouched buffer back at its stored rendering, and
        // both stored values untouched (33.333 kg is NOT rounded into the database).
        awaitBufferText(vm, 0, 0, "120")
        awaitBufferText(vm, 0, 1, "33.33")
        awaitSetWeight(session.sessionId, sets[0].setId, 120.0)
        assertSetWeightUnchanged(session.sessionId, sets[1].setId, 33.333)

        // The transition machinery is provably alive and exact after the rapid pair: one more
        // KG→LB renders both buffers in pounds from the stored/pending values.
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitBufferText(vm, 0, 0, "264.55")
        awaitBufferText(vm, 0, 1, "73.49")
        assertSetWeightUnchanged(session.sessionId, sets[0].setId, 120.0)
        assertSetWeightUnchanged(session.sessionId, sets[1].setId, 33.333)
    }

    // ---- 6. Canonical kilograms + unrelated data untouched by the transition itself ----

    @Test
    fun transitionAltersNoStoredValueAndNoUnrelatedSetOrSessionFields() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedRichSession(exercise.exerciseId)
        val before = dbSnapshot(session.sessionId)
        val vm = loadedViewModel(session.sessionId)

        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }

        // The transition is display-only: not one database byte changes — every stored kilogram
        // value (including the unrounded 73.4693877551 and the null), every timestamp, identity,
        // repetition, target, RIR, warm-up/completion flag, and all session/exercise data is
        // bit-identical after the switch.
        assertEquals(before, dbSnapshot(session.sessionId))

        // The UI renders the same stored values in pounds; buffers of untouched sets carry the
        // converted representation and every unrelated field stays exactly as loaded.
        val after = vm.state.value
        val sets = after.exercises[0].sets
        assertEquals("161.97", sets[0].weightText) // 73.4693877551 kg
        assertEquals("", sets[1].weightText) // null weight stays empty
        assertEquals("135.03", after.exercises[1].sets[0].weightText) // 61.25 kg
        assertEquals(setOf("Total load (lb)"), after.exercises.map { it.weightLabel }.toSet())
        assertEquals(before.sets.first { it.setId == sets[0].setId }.actualReps, sets[0].actualReps)
        assertEquals(before.sets.first { it.setId == sets[0].setId }.targetRepMin, sets[0].targetRepMin)
        assertEquals(before.sets.first { it.setId == sets[0].setId }.targetRepMax, sets[0].targetRepMax)
        assertEquals(before.sets.first { it.setId == sets[0].setId }.rir, sets[0].rir)
        assertEquals(SetOutcome.COMPLETED, sets[0].outcome)
        assertTrue(sets[0].isWarmup)
        assertEquals("6", sets[0].repsText)
        assertEquals("4", sets[0].targetMinText)
        assertEquals("6", sets[0].targetMaxText)
        assertEquals("2", sets[0].rirText)
        assertNull(after.completedAt)
        assertEquals(before.session.sessionName, after.sessionName)
        assertEquals(before.exercises.map { it.notes }, after.exercises.map { it.notesText })
        assertEquals(before.session.notes.orEmpty(), after.sessionNotesText)
    }

    // ---- 7. A pending edit + transition leave every unrelated field untouched ----

    @Test
    fun pendingEditPlusTransitionChangeNothingButTheTypedWeight() {
        val exercise = saveExercise("T6Unit E1 ${uid()}")
        val session = seedRichSession(exercise.exerciseId)
        val before = dbSnapshot(session.sessionId)
        val vm = loadedViewModel(session.sessionId)
        val editedSetId = vm.state.value.exercises[0].sets[0].setId

        vm.onWeightTextChange(0, 0, "120")
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitSetWeight(session.sessionId, editedSetId, 120.0)

        val after = dbSnapshot(session.sessionId)
        // The session, both exercise rows, and every unrelated set field — identity, order,
        // repetitions, targets, RIR, warm-up/completion flags, createdAt, and updatedAt — are
        // untouched. Only the edited row changes, and only in weightKg (120) and its own
        // updatedAt (the user's own edit being written through).
        assertEquals(before.session, after.session)
        assertEquals(before.exercises, after.exercises)
        assertEquals(before.sets.size, after.sets.size)
        before.sets.forEachIndexed { index, row ->
            val updated = after.sets[index]
            assertEquals(row.setId, updated.setId)
            assertEquals(row.setNumber, updated.setNumber)
            assertEquals(row.actualReps, updated.actualReps)
            assertEquals(row.targetRepMin, updated.targetRepMin)
            assertEquals(row.targetRepMax, updated.targetRepMax)
            assertEquals(row.rir, updated.rir)
            assertEquals(row.isWarmup, updated.isWarmup)
            assertEquals(row.isCompleted, updated.isCompleted)
            assertEquals(row.createdAt, updated.createdAt)
            if (row.setId == editedSetId) {
                assertEquals(120.0, updated.weightKg!!, 0.0)
            } else {
                assertEquals(row.weightKg, updated.weightKg)
                assertEquals(row.updatedAt, updated.updatedAt)
            }
        }
        // UI state: the pending edit rides through the transition into pounds; every other
        // buffer, flag, and text is exactly as before.
        val state = vm.state.value
        assertEquals("264.55", state.exercises[0].sets[0].weightText)
        assertEquals("6", state.exercises[0].sets[0].repsText)
        assertEquals("4", state.exercises[0].sets[0].targetMinText)
        assertEquals("6", state.exercises[0].sets[0].targetMaxText)
        assertEquals("2", state.exercises[0].sets[0].rirText)
        assertEquals(SetOutcome.COMPLETED, state.exercises[0].sets[0].outcome)
        assertTrue(state.exercises[0].sets[0].isWarmup)
        assertEquals("", state.exercises[0].sets[1].weightText) // null weight stays empty
        assertEquals("8", state.exercises[0].sets[1].repsText)
        assertEquals("135.03", state.exercises[1].sets[0].weightText) // 61.25 kg
        assertEquals("ex note 0", state.exercises[0].notesText)
        assertEquals("session note", state.sessionNotesText)
        assertFalse(state.isExiting)
        assertFalse(state.showSummary)
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    private fun bufferText(vm: ActiveWorkoutViewModel, e: Int, s: Int): String =
        vm.state.value.exercises[e].sets[s].weightText

    private fun setWeightUnit(unit: WeightUnit) {
        runBlocking { settingsRepository().setWeightUnit(unit) }
    }

    /** Creates a ViewModel, loads the session, and waits until the first load is on screen. */
    private fun loadedViewModel(sessionId: String): ActiveWorkoutViewModel {
        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        vm.load(sessionId)
        awaitVmCondition(vm) { state ->
            !state.isLoading &&
                state.sessionId == sessionId &&
                state.exercises.isNotEmpty() &&
                state.exercises.all { it.sets.isNotEmpty() }
        }
        return vm
    }

    /** Polls the ViewModel state until [condition] holds (deterministic, bounded). */
    private fun awaitVmCondition(
        vm: ActiveWorkoutViewModel,
        timeoutMillis: Long = 30_000,
        condition: (ActiveWorkoutUiState) -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last: ActiveWorkoutUiState? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.state.value
            if (condition(last)) return
            Thread.sleep(25)
        }
        throw AssertionError("ViewModel state condition never met (last: $last)")
    }

    private fun awaitBufferText(
        vm: ActiveWorkoutViewModel,
        e: Int,
        s: Int,
        expected: String,
        timeoutMillis: Long = 30_000,
    ) {
        awaitVmCondition(vm, timeoutMillis) {
            runCatching { it.exercises[e].sets[s].weightText == expected }.getOrDefault(false)
        }
    }

    /** Polls the stored row until [setId] holds [expectedKg] (null allowed; exact comparison). */
    private fun awaitSetWeight(sessionId: String, setId: String, expectedKg: Double?) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Double? = null
        while (System.currentTimeMillis() < deadline) {
            last = runBlocking { sessionRepository().getSet(setId) }?.weightKg
            if (last == expectedKg) return
            Thread.sleep(25)
        }
        throw AssertionError("Set $setId weight never reached $expectedKg (last: $last)")
    }

    private fun assertSetWeightUnchanged(sessionId: String, setId: String, expectedKg: Double?) {
        val stored = runBlocking { sessionRepository().getSet(setId) }
        assertNotNull(stored)
        assertEquals(expectedKg, stored!!.weightKg)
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

    /**
     * An in-progress session with ONE exercise. [secondSetKg] adds a second, untouched set (used
     * by the rapid-change test to prove stored values are never rounded or rewritten).
     */
    private fun seedSessionWithOneSet(
        exerciseId: String,
        weightKg: Double?,
        secondSetKg: Double? = null,
    ): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T6Unit target ${uid()}", 1_000_000L)
        val e0 = sessionRepository().addExercise(session.sessionId, exerciseId)
        val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(
            s0.copy(weightKg = weightKg, actualReps = 5, isCompleted = true),
        )
        if (secondSetKg != null) {
            val s1 = sessionRepository().appendSet(e0.sessionExerciseId)
            sessionRepository().saveSet(s1.copy(weightKg = secondSetKg, actualReps = 8))
        }
        sessionRepository().getSession(session.sessionId)!!
    }

    /**
     * An in-progress session with TWO exercises and rich per-set data: exercise 0 carries a set
     * with an unrounded weight (73.4693877551 kg), reps 6, target 4–6, RIR 2, warm-up AND
     * completed flags, plus a second set with a null weight and reps 8; exercise 1 carries a
     * completed 61.25 kg set. Both exercises carry notes and the session carries notes.
     */
    private fun seedRichSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout(
            "T6Unit rich ${uid()}", 1_000_000L,
        )
        sessionRepository().saveSession(
            sessionRepository().getSession(session.sessionId)!!.copy(notes = "session note"),
        )
        val e0 = sessionRepository().addExercise(session.sessionId, exerciseId)
        sessionRepository().saveSessionExercise(e0.copy(notes = "ex note 0"))
        val s00 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(
            s00.copy(
                weightKg = 73.4693877551,
                actualReps = 6,
                targetRepMin = 4,
                targetRepMax = 6,
                rir = 2,
                isWarmup = true,
                isCompleted = true,
            ),
        )
        val s01 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(s01.copy(weightKg = null, actualReps = 8))
        val e1 = sessionRepository().addExercise(session.sessionId, exerciseId)
        sessionRepository().saveSessionExercise(e1.copy(notes = "ex note 1"))
        val s10 = sessionRepository().appendSet(e1.sessionExerciseId)
        sessionRepository().saveSet(s10.copy(weightKg = 61.25, actualReps = 10, isCompleted = true))
        sessionRepository().getSession(session.sessionId)!!
    }

    /** Everything a unit transition must never change, as data classes (Task 5 pattern). */
    private data class DbSnapshot(
        val session: WorkoutSession,
        val exercises: List<SessionExercise>,
        val sets: List<SetEntry>,
    )

    private fun dbSnapshot(sessionId: String): DbSnapshot = runBlocking {
        val session = sessionRepository().getSession(sessionId)!!
        val exercises = sessionRepository().getSessionExercises(sessionId).sortedBy { it.exerciseOrder }
        val sets = exercises.flatMap { sessionRepository().getSets(it.sessionExerciseId) }
            .sortedBy { it.setId }
        DbSnapshot(session, exercises, sets)
    }
}