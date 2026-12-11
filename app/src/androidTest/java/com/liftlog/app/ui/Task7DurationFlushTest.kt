package com.liftlog.app.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * ViewModel-level regression coverage for the duration-entry flush behavior: finish and safe
 * exit must persist the LATEST typed duration edit before navigation (the cancelled debounce
 * can never drop it), and nothing may remain pending afterwards.
 *
 * Determinism: the real ViewModel and the harness database; the flush serializes behind any
 * in-flight write on the SAME mutex, and every post-flush assertion is a bounded poll onto a
 * deterministic convergence point — no timing assumption.
 */
@RunWith(AndroidJUnit4::class)
class Task7DurationFlushTest {

    private val vmRegistry = ManualViewModelRegistry()
    private val snackbarScopes = mutableListOf<CoroutineScope>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("task7_duration_flush")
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
        snackbarScopes.forEach { it.cancel() }
        snackbarScopes.clear()
        vmRegistry.releaseAll()
        runBlocking { settingsRepository().setWeightUnit(WeightUnit.KG) }
    }

    // ---- Finish/exit flushes the latest edit ----

    /**
     * A plain pending duration edit ("45", debounce still pending) with an immediate finish: the
     * finish flush must persist the LATEST typed value — the cancelled debounce can never drop
     * it — and nothing may remain pending afterwards.
     */
    @Test
    fun finishFlushesTheLatestPendingDurationEdit() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        vm.onDurationTextChange(0, 0, "45")
        vm.finish()
        awaitVmCondition(vm) { it.showSummary }

        awaitSetDuration(session.sessionId, setId, 45)
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
    }

    /**
     * The safe-exit mirror: exiting with a pending duration edit ("45") flushes it before
     * navigation — on an in-progress session, exit must persist the latest typed value and
     * then run the navigation callback.
     */
    @Test
    fun exitFlushesTheLatestPendingDurationEdit() {
        val (session, setId) = seededDurationSet(30)
        val vm = loadedViewModel(session.sessionId)

        vm.onDurationTextChange(0, 0, "45")
        val exited = java.util.concurrent.atomic.AtomicBoolean(false)
        vm.requestExit { exited.set(true) }
        awaitCondition("Safe exit must complete after the flush") { exited.get() }

        awaitSetDuration(session.sessionId, setId, 45)
        assertTrue(vm.pendingDurationSecondsForTesting().isEmpty())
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
        awaitCondition("ViewModel state condition never met", timeoutMillis) {
            condition(vm.state.value)
        }
    }

    private fun awaitCondition(
        message: String,
        timeoutMillis: Long = 30_000,
        condition: () -> Boolean,
    ) {
        var last: String? = null
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            last = "not yet"
            Thread.sleep(25)
        }
        throw AssertionError("$message ($last)")
    }

    private fun awaitSetDuration(sessionId: String, setId: String, expectedSeconds: Int) {
        awaitCondition("Set $setId duration never reached $expectedSeconds") {
            runBlocking { sessionRepository().getSet(setId) }?.actualDurationSeconds == expectedSeconds
        }
    }

    /**
     * A DURATION-measurement session with one set whose stored actual duration is
     * [storedSeconds] — the seed every test in this class builds on.
     */
    private fun seededDurationSet(storedSeconds: Int): Pair<WorkoutSession, String> = runBlocking {
        val exercise = saveTimedExercise("T7DurStepper ${uid()}")
        val session = sessionRepository().startEmptyWorkout("T7DurStepper target ${uid()}", 1_000_000L)
        val e0 = sessionRepository().addExercise(session.sessionId, exercise.exerciseId)
        val s0 = sessionRepository().appendSet(e0.sessionExerciseId)
        sessionRepository().saveSet(s0.copy(actualDurationSeconds = storedSeconds, isCompleted = true))
        val reloaded = sessionRepository().getSession(session.sessionId)!!
        reloaded to sessionRepository().getSets(e0.sessionExerciseId).first().setId
    }

    private fun saveTimedExercise(name: String): Exercise = runBlocking {
        liftLogAppUnderTest().container.exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = name,
                category = ExerciseCategory.OTHER,
                equipment = null,
                exerciseType = LoadMode.EXTERNAL_WEIGHT.legacyExerciseTypeAlias,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.DURATION,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = null,
                defaultRepMax = null,
                defaultDurationMinSeconds = 30,
                defaultDurationMaxSeconds = 45,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )
    }
}