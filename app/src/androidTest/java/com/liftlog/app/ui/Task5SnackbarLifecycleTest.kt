package com.liftlog.app.ui
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.AppContainer
import com.liftlog.app.DebugTestHostActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.ui.workout.ActiveWorkoutScreen
import com.liftlog.app.ui.workout.ActiveWorkoutViewModel
import com.liftlog.app.ui.workout.ActiveWorkoutUiState
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Regression coverage for the Task 5 FINAL CORRECTIVE PASS — the snackbar event stream is now
 * lifecycle-correct. The first KI-11 fix (Task 5 final polish) buffered one-shot messages in an
 * unlimited `Channel<String>` presented by one screen-level collector. That fixed the
 * consume-before-show cancellation defect but outlived the screen: the app uses a single
 * NavHost, and switching tabs keeps the Workout destination's ViewModel on the back stack while
 * its composable is gone — messages emitted in that window stayed queued in the channel and
 * could resurface when the user returned.
 *
 * The stream is now a `MutableSharedFlow(replay = 0, extraBufferCapacity = SNACKBAR_BUFFER,
 * onBufferOverflow = SUSPEND)` and the screen collects it inside
 * `repeatOnLifecycle(Lifecycle.State.STARTED)`. The behavior these tests pin down:
 *
 * A. an event emitted while NO collector is active is discarded — it can never appear later
 *    (the channel's stale-message defect);
 * B. while a collector is active, events are buffered and presented in order even when the
 *    presentation suspends the collector (a suspended `showSnackbar`), and a burst larger than
 *    the buffer backs the producers up (SUSPEND) instead of silently dropping events;
 * C. the screen's collection actually follows the lifecycle: it stops when the owner falls
 *    below STARTED (an in-flight presentation is cancelled), resumes when it returns, and
 *    events emitted while stopped are never replayed.
 *
 * Determinism: tests A/B own their collectors on `Dispatchers.Main` — the same dispatcher the
 * ViewModel emits from — so subscribe/unsubscribe/emit order is a single FIFO queue and every
 * active/inactive boundary is exact (no sleeps create the race; the only bounded waits are
 * deadline polls). Test C drives a fake [LifecycleOwner] through a real [LifecycleRegistry] on
 * the main thread and verifies ACTUAL snackbar presentation, not the flow configuration.
 *
 * Requirement D (exit-validation messages, finish confirmation, exit-failure/retry, inline
 * validation visibility) stays covered by the existing suites: `Task5SnackbarUiTest`,
 * `Task5ExitLockUiTest`, and `Task5ExitLockViewModelTest`.
 */
@RunWith(AndroidJUnit4::class)
class Task5SnackbarLifecycleTest {

    private val vmRegistry = ManualViewModelRegistry()

    /** Cancels any manually created ViewModel's scope while the harness DB still exists. */
    @After
    fun releaseManuallyCreatedViewModels() {
        vmRegistry.releaseAll()
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<DebugTestHostActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_task5_snackbar_lifecycle")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** Wipes sessions between tests (isolated fixtures only). */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
        }
    }

    // ---- A. An event emitted while no collector is active is discarded for good ----

    @Test
    fun eventEmittedWhileNoCollectorIsActiveIsDiscarded() {
        val exercise = saveExercise("T5SnackLife A ${uid()}")
        val historyName = "T5SnackLife history ${uid()}"
        seedCompletedHistory(exercise.exerciseId, historyName)
        val session = seedActiveEmptySet(exercise.exerciseId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        vm.load(session.sessionId)
        awaitLoaded(vm, session.sessionId)

        val received = Collections.synchronizedList(mutableListOf<String>())
        val scope = CoroutineScope(Dispatchers.Main)

        // Collector 1. The baseline event below is only delivered while this collector is
        // subscribed, which proves the subscription is live before the deactivation step.
        val collector = scope.launch {
            vm.snackbarMessages.collect { received += it }
        }

        // E1 while active: the invalid buffer blocks finish() and emits the gate message.
        vm.onWeightTextChange(0, 0, "abc")
        vm.finish()
        val finishMessage = "Fix or clear the highlighted input before finishing"
        awaitReceived(received, finishMessage)

        // Deactivate — the exact staleness boundary of the old channel design: the ViewModel
        // stays alive (its nav entry does) but the collector is gone. cancel() resumes the
        // suspended collector on Dispatchers.Main, so every later main-thread task (E2's
        // emission, collector 2's subscription) is queued behind the unsubscribe.
        collector.cancel()

        // E2 while inactive: the exit gate emits a DIFFERENT message. With replay = 0 and no
        // subscriber it is not retained — the old unlimited channel would have queued it.
        vm.requestExit { }
        val exitMessage = "Fix or clear the highlighted input before leaving"

        // Re-collect ("the user returns") and emit a third, distinct event. If E2 had survived,
        // it would be delivered before E3 — the exact-order assertion below catches it.
        val collector2 = scope.launch {
            vm.snackbarMessages.collect { received += it }
        }
        vm.prefillFromPrevious(0)
        val prefillMessage = "Prefilled from $historyName"
        awaitReceived(received, prefillMessage)
        collector2.cancel()
        scope.cancel()

        assertEquals(
            "Only the events emitted while a collector was active may be delivered",
            listOf(finishMessage, prefillMessage),
            synchronized(received) { received.toList() },
        )
        assertFalse("An event emitted while inactive must never resurface", received.contains(exitMessage))
    }

    // ---- B. While a collector is active, events are buffered and presented in order ----

    @Test
    fun eventsEmittedWhileCollectorIsBusyAreBufferedInOrder() {
        val exercise = saveExercise("T5SnackLife B ${uid()}")
        val session = seedActiveEmptySet(exercise.exerciseId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        vm.load(session.sessionId)
        awaitLoaded(vm, session.sessionId)

        val received = Collections.synchronizedList(mutableListOf<String>())
        val scope = CoroutineScope(Dispatchers.Main)
        // A collector that suspends between events — the test-level stand-in for the real
        // `showSnackbar`, which suspends the screen's collector until the snackbar dismisses.
        val collector = scope.launch {
            vm.snackbarMessages.collect {
                received += it
                delay(150)
            }
        }

        // E1 (baseline: proves the subscription is live), then E2 and E3 fired back-to-back
        // while the collector is mid-suspension. They must queue in order, never drop.
        vm.onWeightTextChange(0, 0, "abc")
        vm.finish()
        val finishMessage = "Fix or clear the highlighted input before finishing"
        awaitReceived(received, finishMessage)

        vm.requestExit { }
        val exitMessage = "Fix or clear the highlighted input before leaving"
        vm.finish()

        awaitReceived(received, exitMessage)
        // E3 re-emits the finish-gate message once the buffer is still invalid — wait until
        // BOTH have arrived, then assert the exact order (E1, E2, E3).
        awaitCondition(30_000) { synchronized(received) { received.toList() }.size == 3 }
        collector.cancel()
        scope.cancel()

        assertEquals(
            "Consecutive events must be presented in their original order",
            listOf(finishMessage, exitMessage, finishMessage),
            synchronized(received) { received.toList() },
        )
    }

    @Test
    fun burstLargerThanTheBufferIsNeverSilentlyDropped() {
        val exercise = saveExercise("T5SnackLife B2 ${uid()}")
        val session = seedActiveEmptySet(exercise.exerciseId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        vm.load(session.sessionId)
        awaitLoaded(vm, session.sessionId)

        val received = Collections.synchronizedList(mutableListOf<String>())
        val scope = CoroutineScope(Dispatchers.Main)
        val collector = scope.launch {
            vm.snackbarMessages.collect {
                received += it
                delay(50)
            }
        }

        // An invalid buffer keeps finish() on the gate path — the buffer stays invalid for every
        // call, so no call can complete the session (a completed session would make the
        // `completedAt` guard reject the rest, which is finish()'s job, not this test's).
        vm.onWeightTextChange(0, 0, "abc")

        // 12 gate events fired back-to-back — more than the stream's extraBufferCapacity (8).
        // The SUSPEND overflow policy must back the producers up instead of dropping: with the
        // rejected tryEmit approach the excess would vanish silently and the count would fall
        // short. Every one of the 12 must arrive.
        repeat(12) { vm.finish() }

        awaitCondition(60_000) { synchronized(received) { received.size } == 12 }
        collector.cancel()
        scope.cancel()

        assertEquals(12, synchronized(received) { received.size })
        assertTrue(synchronized(received) { received }.all { it.startsWith("Fix or clear") })
    }

    // ---- C. The screen's collection follows the lifecycle; stopped-window events never replay ----

    @Test
    fun snackbarCollectionFollowsLifecycleAndDropsEventsEmittedWhileStopped() {
        val exercise = saveExercise("T5SnackLife C ${uid()}")
        val session = seedActiveSession(exercise.exerciseId)
        val set = singleSet(session.sessionId)

        val vm = vmRegistry.create { ActiveWorkoutViewModel(liftLogAppUnderTest()) }
        // A controllable lifecycle owner stands in for the activity's: the screen reads it via
        // LocalLifecycleOwner, so repeatOnLifecycle(STARTED) and collectAsStateWithLifecycle
        // both follow the states driven below.
        val owner = TestLifecycleOwner()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            owner.registry.currentState = Lifecycle.State.RESUMED
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                ActiveWorkoutScreen(
                    sessionId = session.sessionId,
                    onBack = { },
                    viewModel = vm,
                )
            }
        }
        awaitEditorLoaded()

        // Storage-level failure injection (the established pattern): the stored set row is
        // gone, so a unit switch fails at the repository boundary and emits.
        runBlocking { sessionRepository().deleteSet(set.setId) }

        // E1 while RESUMED (collector active): presented as a real snackbar.
        vm.onSetWeightUnitSelected(0, 0, com.liftlog.app.domain.model.WeightUnit.LB)
        val first = "Could not save the unit: Set no longer exists"
        composeRule.awaitText(first)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(first).assertIsDisplayed()

        // Fall below STARTED: repeatOnLifecycle cancels the collector — the in-flight
        // presentation is cancelled with it (material3 removes the snackbar when its caller is
        // cancelled, the exact behavior the KI-11 fix relies on).
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            owner.registry.currentState = Lifecycle.State.CREATED
        }
        assertEquals(Lifecycle.State.CREATED, owner.registry.currentState)
        composeRule.waitForIdle()
        composeRule.awaitCondition(10_000) { !composeRule.textPresent(first) }

        // E2 while stopped: another failing mutation emits a DIFFERENT message — removing the
        // session exercise makes the no-weights switch fail too. No subscriber exists, so with
        // replay = 0 it is discarded — never queued for the return. Watch a bounded window
        // while STILL stopped: if the collector were still subscribed, E2 would be presented
        // right now (a snackbar does not wait for the lifecycle to return).
        runBlocking {
            sessionRepository()
                .getSessionExercises(session.sessionId)
                .forEach { sessionRepository().deleteExercise(it.sessionExerciseId) }
        }
        vm.setNoWeights(0, true)
        val dropped = "Could not update the weights setting: Session exercise"
        val stoppedDeadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < stoppedDeadline) {
            assertFalse(
                "The collector must stop while the lifecycle is below STARTED — " +
                    "E2 must not be presented while the screen is stopped",
                composeRule.textPresent(dropped),
            )
            Thread.sleep(100)
        }

        // Return to RESUMED: collection must resume. A replaying stream would present E2 now —
        // watch a bounded window in which it must NEVER appear.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            owner.registry.currentState = Lifecycle.State.RESUMED
        }
        composeRule.waitForIdle()
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            assertFalse("Events emitted while stopped must never be replayed", composeRule.textPresent(dropped))
            Thread.sleep(100)
        }

        // E3 after resume: delivery works again — the same failing mutation as E2. (E1's
        // snackbar was cancelled with the collector above, so its text must stay absent.)
        vm.setNoWeights(0, true)
        composeRule.awaitTextSubstring(dropped)
        composeRule.waitForIdle()
        composeRule.onNode(androidx.compose.ui.test.hasText(dropped, substring = true)).assertIsDisplayed()
        assertFalse("The pre-stop event must still be absent", composeRule.textPresent(first))
    }

    // ---- helpers ----

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun uid() = UUID.randomUUID().toString().take(8)

    /** Polls the ViewModel's public state until the session load has completed (bounded). */
    private fun awaitLoaded(vm: ActiveWorkoutViewModel, sessionId: String, timeoutMillis: Long = 30_000) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last: ActiveWorkoutUiState? = null
        while (System.currentTimeMillis() < deadline) {
            last = vm.state.value
            if (!last.isLoading && last.sessionId == sessionId && last.exercises.size == 1) return
            Thread.sleep(25)
        }
        throw AssertionError("ViewModel load never completed (last: $last)")
    }

    /** Waits until [message] has been delivered to the collector (bounded deadline poll). */
    private fun awaitReceived(received: List<String>, message: String, timeoutMillis: Long = 30_000) {
        awaitCondition(timeoutMillis) { synchronized(received) { message in received } }
    }

    private fun awaitCondition(timeoutMillis: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        throw AssertionError("Condition never met within ${timeoutMillis} ms")
    }

    /** Waits for the editor's first set field to be composed (the load has completed). */
    private fun awaitEditorLoaded() {
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("exercise_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.expandSets(0)
    }

    // Snackbar texts may carry a dynamic suffix (the failed row's id); match by substring.
    private fun ComposeTestRule.textPresent(text: String): Boolean =
        onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeTestRule.awaitTextSubstring(text: String, timeoutMillis: Long = 30_000) {
        waitUntil(timeoutMillis = timeoutMillis) { textPresent(text) }
    }

    /** One exercise + one EMPTY set, IN PROGRESS, with a completed history for prefill (A, B). */
    private fun seedActiveEmptySet(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5SnackLife active ${uid()}", 5_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().getSession(session.sessionId)!!
    }

    /** One exercise + one populated set, IN PROGRESS (C, B2 fixture). */
    private fun seedActiveSession(exerciseId: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout("T5SnackLife target ${uid()}", 1_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 70.0, actualReps = 5))
        sessionRepository().getSession(session.sessionId)!!
    }

    /** A COMPLETED session with one logged, completed set — the prefill source (test A). */
    private fun seedCompletedHistory(exerciseId: String, name: String): WorkoutSession = runBlocking {
        val session = sessionRepository().startEmptyWorkout(name, 4_000_000L)
        val sessionExercise = sessionRepository().addExercise(session.sessionId, exerciseId)
        val set = sessionRepository().appendSet(sessionExercise.sessionExerciseId)
        sessionRepository().saveSet(set.copy(weightKg = 80.0, actualReps = 8, isCompleted = true))
        sessionRepository().completeSession(session.sessionId, 4_300_000L)
        sessionRepository().getSession(session.sessionId)!!
    }

    /** The single set of a one-exercise fixture session. */
    private fun singleSet(sessionId: String): SetEntry = runBlocking {
        val sessionExercise = sessionRepository().getSessionExercises(sessionId).single()
        sessionRepository().getSets(sessionExercise.sessionExerciseId).single()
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
     * A [LifecycleOwner] whose state the test drives directly through a real [LifecycleRegistry]
     * (always on the main thread — the registry's main-thread requirement). Provided as
     * [LocalLifecycleOwner] around the screen so `repeatOnLifecycle(STARTED)` and
     * `collectAsStateWithLifecycle` follow the driven states exactly like the activity's.
     */
    private class TestLifecycleOwner : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }
}