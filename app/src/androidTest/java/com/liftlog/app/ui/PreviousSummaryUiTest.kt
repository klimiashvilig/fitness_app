package com.liftlog.app.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.WeightUnit
import kotlinx.coroutines.runBlocking
import org.junit.AfterClass
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The in-workout "Previous" reference is ONE compact line — a single summary of the previous
 * session's working sets ("4 sets · 100 kg · 5 reps"), warm-up sets excluded — not a stacked
 * per-set list. This test wires the pure [com.liftlog.app.domain.model.previousSummary] into
 * the screen with real stored data.
 */
@RunWith(AndroidJUnit4::class)
class PreviousSummaryUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_previous_summary")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    /** LiftLog allows one in-progress workout at a time — start every test clean. */
    @Before
    fun resetWorkspace() {
        runBlocking {
            sessionRepository().getSessions().forEach { sessionRepository().deleteSession(it.sessionId) }
        }
    }

    @Test
    fun previousLineIsOneCompactSummaryOfWorkingSets() {
        // A completed previous session: one warm-up plus four identical working sets.
        runBlocking {
            // The catalog seeds lazily with the first screen that needs it — this test asks
            // for an exercise before opening any screen, so seed it explicitly.
            exerciseRepository().ensureCatalogSeeded()
            val session = sessionRepository().startEmptyWorkout("Previous legs", System.currentTimeMillis())
            val benchPress = exerciseRepository().getExercises().first { it.name == "Bench Press" }
            val sessionExercise = sessionRepository().addExercise(session.sessionId, benchPress.exerciseId)
            seedSet(sessionExercise.sessionExerciseId, setNumber = 1, weightKg = 60.0, reps = 10, warmup = true)
            repeat(4) { index ->
                seedSet(sessionExercise.sessionExerciseId, setNumber = index + 2, weightKg = 100.0, reps = 5, warmup = false)
            }
            sessionRepository().completeSession(session.sessionId, System.currentTimeMillis())
        }

        // A fresh in-progress workout with the same exercise shows the compact reference.
        runBlocking {
            val current = sessionRepository().startEmptyWorkout("Today", System.currentTimeMillis())
            val benchPress = exerciseRepository().getExercises().first { it.name == "Bench Press" }
            sessionRepository().addExercise(current.sessionId, benchPress.exerciseId)
        }
        openWorkout()

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasText("4 sets · 100 kg · 5 reps", substring = true))
                .fetchSemanticsNodes().isNotEmpty()
        }
        // The warm-up set is left out of the summary — its weight appears nowhere.
        composeRule.onAllNodes(hasText("60 kg", substring = true)).fetchSemanticsNodes().isEmpty()
    }

    // ---- helpers ----

    private fun exerciseRepository() = liftLogAppUnderTest().container.exerciseRepository

    private fun sessionRepository() = liftLogAppUnderTest().container.sessionRepository

    private fun seedSet(
        sessionExerciseId: String,
        setNumber: Int,
        weightKg: Double?,
        reps: Int?,
        warmup: Boolean,
    ) = runBlocking {
        val set = sessionRepository().appendSet(sessionExerciseId)
        sessionRepository().saveSet(
            set.copy(
                setNumber = setNumber,
                isWarmup = warmup,
                weightKg = weightKg,
                weightUnit = weightKg?.let { WeightUnit.KG },
                actualReps = reps,
            ),
        )
    }

    private fun openWorkout() {
        composeRule.onNodeWithText("Train").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("resume_workout").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("resume_workout").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodesWithTag("workout_list").fetchSemanticsNodes().isNotEmpty()
        }
    }
}