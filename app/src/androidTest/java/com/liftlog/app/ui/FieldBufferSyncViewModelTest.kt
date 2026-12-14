package com.liftlog.app.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level coverage of the field-buffer rule: a text buffer is preserved across a
 * reload ONLY while its field holds an uncommitted edit; otherwise it re-renders from the
 * stored value. Covers the prefill chip (same field and another exercise), the no-weights
 * switch in both directions, and the edit-completed-session path.
 *
 * Determinism model as the pending-weight lifecycle coverage: the real ViewModel and harness
 * database, bounded polls instead of sleeps, and the write-mutex seam to fully queue the
 * debounced commit behind the reload under test.
 */
@RunWith(AndroidJUnit4::class)
class FieldBufferSyncViewModelTest {

    private val vmRegistry = ManualViewModelRegistry()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("field_buffer_sync_vm")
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

    // ---- A. Prefill on the very field the user is editing ----

    @Test
    fun uncommittedEditIsNotClobberedByPrefillAndWinsWhenCommitted() {
        val exercise = saveExercise("FBSyncVM Same ${uid()}")
        val history = seedCompletedSession(exercise.exerciseId, weightKg = 80.0)
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = null)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId

        // Hold the write mutex, write the prefill straight to the database, queue the reload
        // FIRST and the typed edit's debounce SECOND, then release: the reload runs while the
        // "60" edit is genuinely uncommitted.
        assertTrue(vm.lockWriteMutexForTesting())
        runBlocking {
            val target = sessionRepository().getSessionExercises(session.sessionId).first()
            val source = sessionRepository().getSessionExercises(history.sessionId).first()
            sessionRepository().prefillFromPrevious(
                target.sessionExerciseId,
                sessionRepository().getSets(source.sessionExerciseId),
            )
        }
        vm.reload()
        vm.onWeightTextChange(0, 0, "60")
        Thread.sleep(800)
        vm.unlockWriteMutexForTesting()

        // The reload kept the uncommitted "60" (never the stored 80); the debounce then
        // commits it — the TYPED value wins over the prefilled suggestion, because an
        // uncommitted user edit is never overwritten and commits through its own entry.
        awaitSetWeight(session.sessionId, setId, 60.0)
        awaitBufferText(vm, 0, 0, "60")
        awaitPendingEmpty(vm)
    }

    // ---- B. Prefill on ANOTHER exercise keeps an uncommitted edit intact ----

    @Test
    fun uncommittedEditSurvivesPrefillOnAnotherExercise() {
        val exerciseA = saveExercise("FBSyncVM A ${uid()}")
        val exerciseB = saveExercise("FBSyncVM B ${uid()}")
        seedCompletedSession(exerciseB.exerciseId, weightKg = 75.0)
        val session = runBlocking {
            val s = sessionRepository().startEmptyWorkout("FBSyncVM two ${uid()}", 1_000_000L)
            val e0 = sessionRepository().addExercise(s.sessionId, exerciseA.exerciseId)
            val e1 = sessionRepository().addExercise(s.sessionId, exerciseB.exerciseId)
            sessionRepository().appendSet(e0.sessionExerciseId)
            sessionRepository().appendSet(e1.sessionExerciseId)
            sessionRepository().getSession(s.sessionId)!!
        }
        val vm = loadedViewModel(session.sessionId)
        val setA = vm.state.value.exercises[0].sets[0].setId

        // The typed edit on exercise A queues its debounce; the prefill on exercise B is
        // queued immediately, so its reload provably runs BEFORE the debounce commits.
        vm.onWeightTextChange(0, 0, "60")
        vm.prefillFromPrevious(1)
        awaitVmCondition(vm) { state ->
            state.exercises.getOrNull(1)?.sets?.firstOrNull()?.weightText == "75"
        }
        // The unrelated prefill's reload must not touch exercise A's uncommitted buffer.
        assertEquals("60", vm.state.value.exercises[0].sets[0].weightText)
        // The typed edit still commits on its own.
        awaitSetWeight(session.sessionId, setA, 60.0)
        awaitBufferText(vm, 0, 0, "60")
    }

    // ---- C. No-weights switch: on, then off again ----

    @Test
    fun noWeightsToggleRerendersWeightFieldFromStorage() {
        val exercise = saveExercise("FBSyncVM NoW ${uid()}")
        val session = seedSessionWithOneSet(exercise.exerciseId, weightKg = 60.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId
        awaitBufferText(vm, 0, 0, "60")

        // Switch ON: the stored weights clear and the field re-renders EMPTY.
        vm.setNoWeights(0, true)
        awaitNullSetWeight(session.sessionId, setId)
        awaitBufferText(vm, 0, 0, "")

        // Switch back OFF: the field stays empty and matches the database — never stale text.
        vm.setNoWeights(0, false)
        awaitBufferText(vm, 0, 0, "")
        awaitNullSetWeight(session.sessionId, setId)
    }

    // ---- D. The edit-completed-session path ----

    @Test
    fun noWeightsToggleOnCompletedSessionEditPathRerendersField() {
        val exercise = saveExercise("FBSyncVM Done ${uid()}")
        val session = seedCompletedSession(exercise.exerciseId, weightKg = 60.0)
        val vm = loadedViewModel(session.sessionId)
        val setId = vm.state.value.exercises[0].sets[0].setId
        awaitBufferText(vm, 0, 0, "60")

        vm.setNoWeights(0, true)
        awaitNullSetWeight(session.sessionId, setId)
        awaitBufferText(vm, 0, 0, "")

        // The historical-edit boundary stays frozen.
        val after = runBlocking { sessionRepository().getSession(session.sessionId) }!!
        assertEquals(session.completedAt, after.completedAt)
        assertNotNull(after.completedAt)
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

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

    private fun awaitBufferText(vm: ActiveWorkoutViewModel, e: Int, s: Int, expected: String) {
        awaitVmCondition(vm) {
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

    private fun awaitNullSetWeight(sessionId: String, setId: String) {
        val deadline = System.currentTimeMillis() + 30_000
        var saw = false
        while (System.currentTimeMillis() < deadline) {
            saw = runBlocking { sessionRepository().getSet(setId) }?.weightKg == null
            if (saw) return
            Thread.sleep(25)
        }
        throw AssertionError("Set $setId weight never became null")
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

    /** An in-progress session with one exercise and one set carrying [weightKg]. */
    private fun seedSessionWithOneSet(exerciseId: String, weightKg: Double?): WorkoutSession =
        runBlocking {
            val session = sessionRepository().startEmptyWorkout("FBSyncVM target ${uid()}", 1_000_000L)
            val e0 = sessionRepository().addExercise(session.sessionId, exerciseId)
            val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
            sessionRepository().saveSet(s0.copy(weightKg = weightKg, actualReps = 5, isCompleted = weightKg != null))
            sessionRepository().getSession(session.sessionId)!!
        }

    /** The same session, already COMPLETED — the prefilled weight is history, not today's. */
    private fun seedCompletedSession(exerciseId: String, weightKg: Double): WorkoutSession =
        runBlocking {
            val session = seedSessionWithOneSet(exerciseId, weightKg)
            sessionRepository().completeSession(session.sessionId, 2_000_000L)
            sessionRepository().getSession(session.sessionId)!!
        }
}