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
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level regression coverage for the Task 6 FINAL corrective pass (pending workout
 * weight lifecycle): `pendingWeightKg` must represent only a VALID, GENUINELY UNCOMMITTED text
 * edit. A successful commit, the weight stepper, and the finish/exit flush must each retire the
 * entries they consume, so a stale canonical value can never override a newer value written
 * through another path — while a FAILED write keeps the edit, and an older commit can never
 * clear a NEWER edit's pending value.
 *
 * The failure mode these tests pin down (source review, Task 6 corrective review): entering
 * "80 kg", letting the commit persist it, then stepping to 82.5 kg left `pendingWeightKg[setId]
 * = 80` behind; a later unit transition re-rendered the buffer from the stale entry and a
 * finish/exit flush could restore the stale value over the stepper's persisted one.
 *
 * Same determinism model as [Task6WeightUnitTransitionTest]: the real ViewModel, the real
 * DataStore settings flow, and the harness database; bounded polls instead of sleeps for
 * convergence (the one sleep in the older-commit test only waits for a job to SUSPEND on the
 * write mutex, which makes the race fully queued, never sampled).
 */
@RunWith(AndroidJUnit4::class)
class Task6PendingWeightLifecycleTest {

    private val vmRegistry = ManualViewModelRegistry()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task6_pending_lifecycle")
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
            settingsRepository().setWeightUnit(WeightUnit.KG)
        }
    }

    @After
    fun releaseViewModelsAndResetUnit() {
        vmRegistry.releaseAll()
        runBlocking { settingsRepository().setWeightUnit(WeightUnit.KG) }
    }

    // ---- A. Commit followed by stepper update ----

    @Test
    fun committedTextEditFollowedByStepperUpdateSurvivesUnitSwitch() {
        val exercise = saveExercise("T6Pending E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        // A valid text edit, committed by the debounce.
        vm.onWeightTextChange(0, 0, "80")
        awaitSetWeight(session.sessionId, setId, 80.0)

        // The successful commit RETIRES its pending entry — nothing is pending anymore.
        awaitPendingEmpty(vm)

        // The stepper writes a NEWER value through another path.
        vm.adjustWeight(0, 0, 2.5)
        awaitSetWeight(session.sessionId, setId, 82.5)
        awaitBufferText(vm, 0, 0, "82.5")
        assertTrue(
            "The stepper write must not leave a pending canonical value behind",
            vm.pendingWeightKgForTesting().isEmpty(),
        )

        // kg → lb: the buffer must be re-rendered from the STEPPER value (82.5 kg = "181.88"
        // lb), never from the stale committed 80 kg ("176.37"), and the stored value untouched.
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitBufferText(vm, 0, 0, "181.88")
        assertSetWeightUnchanged(session.sessionId, setId, 82.5)

        // And back to kilograms: still the stepper value, database unchanged.
        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }
        awaitBufferText(vm, 0, 0, "82.5")
        assertSetWeightUnchanged(session.sessionId, setId, 82.5)
        awaitPendingEmpty(vm)
    }

    // ---- B. Stepper update followed by finish ----

    @Test
    fun stepperUpdateSurvivesFinish() {
        val exercise = saveExercise("T6Pending E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        vm.onWeightTextChange(0, 0, "80")
        awaitSetWeight(session.sessionId, setId, 80.0)
        vm.adjustWeight(0, 0, 2.5)
        awaitSetWeight(session.sessionId, setId, 82.5)

        // Finish flushes every buffer: the completed session must retain the stepper value —
        // the stale pending/absorbed text value (80) can never be restored over it.
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        val stored = runBlocking { sessionRepository().getSet(setId) }
        assertNotNull(stored)
        assertEquals("Finish must retain the stepper value, not stale text", 82.5, stored!!.weightKg!!, 0.0)
        val completed = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertNotNull("The session must be completed", completed.completedAt)
        awaitPendingEmpty(vm)
    }

    // ---- C. Stepper update followed by safe exit (and the historical-edit path) ----

    @Test
    fun stepperUpdateSurvivesSafeExitFlush() {
        val exercise = saveExercise("T6Pending E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        vm.onWeightTextChange(0, 0, "80")
        awaitSetWeight(session.sessionId, setId, 80.0)
        vm.adjustWeight(0, 0, 2.5)
        awaitSetWeight(session.sessionId, setId, 82.5)

        // Safe exit flushes through the same buffer-apply path as finish: the exit must not
        // overwrite the stepper value with the stale absorbed text, and navigation must run.
        val exited = AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        val deadline = System.currentTimeMillis() + 30_000
        while (!exited.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
        }
        assertTrue("Safe exit must complete after the flush", exited.get())
        assertSetWeightUnchanged(session.sessionId, setId, 82.5)
    }

    @Test
    fun stepperUpdateOnCompletedSessionSurvivesHistoricalEditFlush() {
        val exercise = saveExercise("T6Pending E1 ${uid()}")
        val session = seedCompletedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        // Edit a COMPLETED session's weight with the stepper, then leave: the flush must keep
        // the newer value and the historical-edit boundary must stay frozen (identity and
        // timestamps untouched, session still completed).
        vm.adjustWeight(0, 0, 2.5)
        awaitSetWeight(session.sessionId, setId, 102.5)

        val exited = AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        val deadline = System.currentTimeMillis() + 30_000
        while (!exited.get() && System.currentTimeMillis() < deadline) {
            Thread.sleep(25)
        }
        assertTrue("Safe exit must complete after the flush", exited.get())

        assertSetWeightUnchanged(session.sessionId, setId, 102.5)
        val after = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals("completed_at must stay frozen", session.completedAt, after.completedAt)
        assertEquals(session.startedAt, after.startedAt)
        assertEquals(session.sessionId, after.sessionId)
        assertEquals(session.routineId, after.routineId)
        assertEquals(session.routineNameSnapshot, after.routineNameSnapshot)
    }

    // ---- D. Older commit versus newer edit ----

    @Test
    fun olderCommitFinishingAfterNewerEditCannotClearNewerPendingValue() {
        val exercise = saveExercise("T6Pending E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        // Hold the write mutex, then enter "80": its debounce job passes the 450 ms delay and
        // SUSPENDS on the mutex — the "older commit" is in flight and fully queued (this sleep
        // only waits for a deterministic suspension point, never samples a race).
        assertTrue(vm.lockWriteMutexForTesting())
        vm.onWeightTextChange(0, 0, "80")
        Thread.sleep(800)
        assertEquals(mapOf(setId to 80.0), vm.pendingWeightKgForTesting())

        // A NEWER edit lands while the older commit is still queued. Its canonical value must
        // survive — the older commit can only ever retire its OWN edit identity, never this.
        vm.onWeightTextChange(0, 0, "85")
        assertEquals(
            "The newer pending canonical value must survive the queued older commit",
            85.0,
            vm.pendingWeightKgForTesting()[setId],
        )

        // Release: both the queued older job and the newer debounce eventually run, and both
        // read live state — the system converges on the NEWER value with the pending entry
        // retired exactly once (no crash, no stale 80 anywhere).
        vm.unlockWriteMutexForTesting()
        awaitSetWeight(session.sessionId, setId, 85.0)
        awaitBufferText(vm, 0, 0, "85")
        awaitPendingEmpty(vm)
        assertSetWeightUnchanged(session.sessionId, setId, 85.0)
    }

    // ---- E. The exact canonical kg value stays authoritative through a unit transition ----

    @Test
    fun exactCanonicalValueRidesThroughUnitTransitionAfterCommitRetirement() {
        setWeightUnit(WeightUnit.LB)
        val exercise = saveExercise("T6Pending E1 ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 100.0)
        val vm = loadedViewModel(session.sessionId)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        val setId = vm.state.value.exercises[0].sets[0].setId

        // "250" lb = 113.398… kg — never a round number. The pending edit commits its EXACT
        // canonical value even though the buffer may be re-rendered (and re-parsed) in between.
        vm.onWeightTextChange(0, 0, "250")
        awaitSetWeight(session.sessionId, setId, 250.0 / POUNDS_PER_KILOGRAM)
        val expectedKg = 250.0 / POUNDS_PER_KILOGRAM
        val stored = runBlocking { sessionRepository().getSet(setId) }!!.weightKg!!
        assertEquals("The canonical kilogram value must be bit-exact", expectedKg, stored, 0.0)

        // The entry is retired by the commit; a later transition re-renders from the STORED
        // value — which is that same exact canonical value, so nothing is lost or re-rounded.
        awaitPendingEmpty(vm)
        setWeightUnit(WeightUnit.KG)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.KG }
        awaitBufferText(vm, 0, 0, "113.4")
        assertSetWeightUnchanged(session.sessionId, setId, expectedKg)

        // Back to pounds: still exact, still untouched.
        setWeightUnit(WeightUnit.LB)
        awaitVmCondition(vm) { it.weightUnit == WeightUnit.LB }
        awaitBufferText(vm, 0, 0, "250")
        assertSetWeightUnchanged(session.sessionId, setId, expectedKg)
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

    private fun awaitPendingEmpty(vm: ActiveWorkoutViewModel) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Map<String, Double>? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.pendingWeightKgForTesting()
            if (last.isEmpty()) return
            Thread.sleep(25)
        }
        throw AssertionError("Pending canonical weights were never retired (last: $last)")
    }

    private fun awaitSetWeight(sessionId: String, setId: String, expectedKg: Double) {
        val deadline = System.currentTimeMillis() + 30_000
        var last: Double? = null
        while (System.currentTimeMillis() < deadline) {
            last = runBlocking { sessionRepository().getSet(setId) }?.weightKg
            if (last != null && Math.abs(last - expectedKg) < 1e-9) return
            Thread.sleep(25)
        }
        throw AssertionError("Set $setId weight never reached $expectedKg (last: $last)")
    }

    private fun assertSetWeightUnchanged(sessionId: String, setId: String, expectedKg: Double) {
        val stored = runBlocking { sessionRepository().getSet(setId) }
        assertNotNull(stored)
        assertEquals(expectedKg, stored!!.weightKg!!, 0.0)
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

    private fun seedSessionWithOneSet(exerciseId: String, weightKg: Double?): WorkoutSession =
        runBlocking {
            val session = sessionRepository().startEmptyWorkout("T6Pending target ${uid()}", 1_000_000L)
            val e0 = sessionRepository().addExercise(session.sessionId, exerciseId)
            val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
            sessionRepository().saveSet(s0.copy(weightKg = weightKg, actualReps = 5, isCompleted = true))
            sessionRepository().getSession(session.sessionId)!!
        }

    /** The same session, but already COMPLETED (the historical-edit path). */
    private fun seedCompletedSessionWithOneSet(
        exerciseId: String,
        weightKg: Double?,
    ): WorkoutSession = runBlocking {
        val session = seedSessionWithOneSet(exerciseId, weightKg)
        sessionRepository().completeSession(session.sessionId, 2_000_000L)
        sessionRepository().getSession(session.sessionId)!!
    }
}