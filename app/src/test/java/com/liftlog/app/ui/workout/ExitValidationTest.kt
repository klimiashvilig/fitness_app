package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The finish/exit validation gate (Task 4 corrective Finding B; Task 5 corrective pass):
 * [collectInvalidBuffers] is the single rule set that decides whether [ActiveWorkoutViewModel]
 * may finish a session or navigate away. A buffer holding text that cannot be committed must
 * block the gate with an actionable, located message; empty buffers are valid (they commit
 * null). Pure function over the UI state — JVM-unit-testable (ARCHITECTURE.md §16.1); the
 * navigation/flush behaviour around it is covered by `Task5CorrectiveUiTest`.
 */
class ExitValidationTest {

    @Test
    fun allCommittableBuffersPassTheGate() {
        val state = stateWith(
            setUi(weightText = "72.5", repsText = "8", targetMinText = "6", targetMaxText = "8", rirText = "2"),
        )
        assertEquals(emptyList<InvalidBuffer>(), collectInvalidBuffers(state))
    }

    @Test
    fun emptyBuffersAreValidBecauseTheyCommitNull() {
        // Clearing a field on purpose is the explicit discard path — never an error.
        val state = stateWith(
            setUi(weightText = "", repsText = "", targetMinText = "", targetMaxText = "", rirText = ""),
        )
        assertEquals(emptyList<InvalidBuffer>(), collectInvalidBuffers(state))
    }

    @Test
    fun unparsableWeightOrRepsBlocksTheGate() {
        val badWeight = stateWith(setUi(weightText = "abc", repsText = "8"))
        val weightProblems = collectInvalidBuffers(badWeight)
        assertEquals(1, weightProblems.size)
        assertEquals(0 to 0, weightProblems[0].exerciseIndex to weightProblems[0].setIndex)
        assertTrue(weightProblems[0].message.contains("Bench Press"))
        assertTrue(weightProblems[0].message.contains("Set 1"))
        assertTrue(weightProblems[0].message.contains("Weight must be a number"))

        val badReps = stateWith(setUi(weightText = "70", repsText = "8.5"))
        assertEquals(1, collectInvalidBuffers(badReps).size)
        val negativeReps = stateWith(setUi(weightText = "70", repsText = "-1"))
        assertEquals(1, collectInvalidBuffers(negativeReps).size)
    }

    @Test
    fun targetRangeIsAllOrNothingNonNegativeAndOrdered() {
        // One bound alone is not committable.
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(targetMinText = "6", targetMaxText = ""))).size)
        // Whole numbers only.
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(targetMinText = "6.5", targetMaxText = "8"))).size)
        // Non-negative.
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(targetMinText = "-1", targetMaxText = "8"))).size)
        // min <= max.
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(targetMinText = "9", targetMaxText = "8"))).size)
        // A valid pair passes.
        assertEquals(
            emptyList<InvalidBuffer>(),
            collectInvalidBuffers(stateWith(setUi(targetMinText = "6", targetMaxText = "6"))),
        )
    }

    @Test
    fun rirMustBeAWholeNumberWithinRange() {
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(rirText = "11"))).size)
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(rirText = "abc"))).size)
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(rirText = "-1"))).size)
        // The bounds themselves are valid.
        assertEquals(
            emptyList<InvalidBuffer>(),
            collectInvalidBuffers(stateWith(setUi(rirText = "0"))),
        )
        assertEquals(
            emptyList<InvalidBuffer>(),
            collectInvalidBuffers(stateWith(setUi(rirText = "$MAX_RIR"))),
        )
    }

    @Test
    fun problemsAreLocatedByExerciseAndSetIndex() {
        val state = stateWith(
            setUi(weightText = "70", repsText = "8"),
            setUi(weightText = "nonsense", repsText = "8"),
            secondExercise = listOf(setUi(weightText = "70", repsText = "8")),
        )
        val problems = collectInvalidBuffers(state)
        assertEquals(1, problems.size)
        assertEquals(0, problems[0].exerciseIndex)
        assertEquals(1, problems[0].setIndex)
    }

    @Test
    fun notesOnlyStateIsCommittableBecauseNotesAreFreeText() {
        // An exercise without sets (notes still editable) never blocks the gate.
        val state = ActiveWorkoutUiState(
            exercises = listOf(
                exerciseUi(name = "Plank", sets = emptyList()),
            ),
        )
        assertEquals(emptyList<InvalidBuffer>(), collectInvalidBuffers(state))
    }

    @Test
    fun durationBuffersFollowTheSameAllOrNothingBand() {
        // Task 7: the duration buffer and target duration range go through the same gate rules
        // as the rep fields — empty is valid, malformed/out-of-band text blocks.
        assertEquals(
            emptyList<InvalidBuffer>(),
            collectInvalidBuffers(stateWith(setUi(durationText = "45", targetDurationMinText = "30", targetDurationMaxText = "45"))),
        )
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(durationText = "abc"))).size)
        assertEquals(1, collectInvalidBuffers(stateWith(setUi(durationText = "0"))).size)
        assertEquals(
            1,
            collectInvalidBuffers(stateWith(setUi(durationText = "86401"))).size,
        )
        // Target duration range: one bound alone, malformed, or inverted all block.
        assertEquals(
            1,
            collectInvalidBuffers(stateWith(setUi(targetDurationMinText = "30", targetDurationMaxText = ""))).size,
        )
        assertEquals(
            1,
            collectInvalidBuffers(stateWith(setUi(targetDurationMinText = "45", targetDurationMaxText = "30"))).size,
        )
    }

    // ---- helpers ----

    private fun stateWith(vararg sets: WorkoutSetUi, secondExercise: List<WorkoutSetUi> = emptyList()) =
        ActiveWorkoutUiState(
            exercises = listOf(
                exerciseUi(name = "Bench Press", sets = sets.toList()),
            ) + if (secondExercise.isEmpty()) emptyList() else listOf(
                exerciseUi(name = "Squat", sets = secondExercise),
            ),
        )

    private fun setUi(
        weightText: String = "",
        repsText: String = "",
        targetMinText: String = "",
        targetMaxText: String = "",
        rirText: String = "",
        durationText: String = "",
        targetDurationMinText: String = "",
        targetDurationMaxText: String = "",
    ) = WorkoutSetUi(
        setId = "set-$weightText-$repsText-$targetMinText-$targetMaxText-$rirText-$durationText",
        setNumber = 1,
        label = "Set 1",
        weightText = weightText,
        repsText = repsText,
        durationText = durationText,
        targetMinText = targetMinText,
        targetMaxText = targetMaxText,
        targetDurationMinText = targetDurationMinText,
        targetDurationMaxText = targetDurationMaxText,
        rirText = rirText,
        weightKg = null,
        weightUnit = null,
        displayUnit = WeightUnit.KG,
        actualReps = null,
        targetRepMin = null,
        targetRepMax = null,
        actualDurationSeconds = null,
        targetDurationMinSeconds = null,
        targetDurationMaxSeconds = null,
        rir = null,
        isWarmup = false,
        outcome = SetOutcome.NOT_LOGGED,
        allowsWeight = true,
        showsReps = true,
        showsDuration = true,
        weightLabel = "Total weight",
        inputError = null,
    )

    private fun exerciseUi(name: String, sets: List<WorkoutSetUi>) = WorkoutExerciseUi(
        sessionExerciseId = "se-$name",
        exerciseId = "ex-$name",
        name = name,
        isArchived = false,
        notesText = "",
        sets = sets,
        previous = null,
        measurementMode = MeasurementMode.REPS_AND_DURATION,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        weightConvention = WeightConvention.COMBINED_TOTAL,
        baseAllowsWeight = true,
        noWeightsOn = false,
        allowsWeight = true,
        showsReps = true,
        showsDuration = true,
        restSeconds = null,
        weightLabel = "Total weight",
    )
}