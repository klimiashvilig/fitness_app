package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The exercise-level summary rules: uniform vs mixed per channel (empty counts as a value,
 * differing units count as mixed), working-set-only scope (warm-ups excluded), counts incl.
 * failed, common target detection, and the default-expansion rule.
 */
class ExerciseSummaryRulesTest {

    private fun set(
        weightText: String = "",
        repsText: String = "",
        durationText: String = "",
        unit: WeightUnit = WeightUnit.KG,
        targetRepMin: Int? = null,
        targetRepMax: Int? = null,
        targetDurationMin: Int? = null,
        targetDurationMax: Int? = null,
        outcome: SetOutcome = SetOutcome.NOT_LOGGED,
        isWarmup: Boolean = false,
        number: Int = 1,
    ) = WorkoutSetUi(
        setId = "s$number",
        setNumber = number,
        label = if (isWarmup) "Warm-up $number" else "Set $number",
        weightText = weightText,
        repsText = repsText,
        durationText = durationText,
        targetMinText = "",
        targetMaxText = "",
        targetDurationMinText = "",
        targetDurationMaxText = "",
        rirText = "",
        weightKg = null,
        weightUnit = unit,
        displayUnit = unit,
        actualReps = null,
        targetRepMin = targetRepMin,
        targetRepMax = targetRepMax,
        actualDurationSeconds = null,
        targetDurationMinSeconds = targetDurationMin,
        targetDurationMaxSeconds = targetDurationMax,
        rir = null,
        isWarmup = isWarmup,
        outcome = outcome,
        allowsWeight = true,
        showsReps = true,
        showsDuration = false,
        weightLabel = "Total",
        inputError = null,
    )

    @Test
    fun uniformWeightAndUnitAcrossWorkingSets() {
        val summary = summarizeWorkingSets(
            listOf(set(weightText = "40", unit = WeightUnit.KG), set(weightText = "40"), set(weightText = "40", number = 3)),
        )
        assertEquals(ChannelSummary(ChannelState.UNIFORM, "40"), summary.weight)
        assertEquals(WeightUnit.KG, summary.weightUnit)
        assertEquals(3, summary.workingSetCount)
    }

    @Test
    fun emptyBufferCountsAsAUniformValue() {
        val summary = summarizeWorkingSets(listOf(set(), set(number = 2), set(number = 3)))
        assertEquals(ChannelSummary(ChannelState.UNIFORM, null), summary.weight)
        assertEquals(ChannelSummary(ChannelState.UNIFORM, null), summary.reps)
    }

    @Test
    fun oneDifferentValueMakesTheChannelMixed() {
        val summary = summarizeWorkingSets(
            listOf(set(weightText = "40"), set(weightText = "40", number = 2), set(weightText = "", number = 3)),
        )
        assertEquals(ChannelState.MIXED, summary.weight.state)
        assertNull(summary.weightUnit)
    }

    @Test
    fun differingUnitsCountAsMixedEvenWithTheSameDigits() {
        val summary = summarizeWorkingSets(
            listOf(
                set(weightText = "40", unit = WeightUnit.KG),
                set(weightText = "40", unit = WeightUnit.LB, number = 2),
            ),
        )
        assertEquals(ChannelState.MIXED, summary.weight.state)
        assertNull(summary.weightUnit)
    }

    @Test
    fun repsAndDurationChannelsAreIndependent() {
        val summary = summarizeWorkingSets(
            listOf(
                set(repsText = "8", durationText = "30"),
                set(repsText = "8", durationText = "45", number = 2),
            ),
        )
        assertEquals(ChannelSummary(ChannelState.UNIFORM, "8"), summary.reps)
        assertEquals(ChannelState.MIXED, summary.duration.state)
    }

    @Test
    fun warmUpsAreNeverPartOfTheSummary() {
        val summary = summarizeWorkingSets(
            listOf(
                set(weightText = "20", isWarmup = true),
                set(weightText = "40", outcome = SetOutcome.COMPLETED),
                set(weightText = "40", outcome = SetOutcome.COMPLETED, number = 3),
            ),
        )
        assertEquals(2, summary.workingSetCount)
        assertEquals(ChannelSummary(ChannelState.UNIFORM, "40"), summary.weight)
        assertEquals(2, summary.loggedCount)
        assertEquals(2, summary.completedCount)
        assertEquals(0, summary.failedCount)
    }

    @Test
    fun countsIncludeFailedSets() {
        val summary = summarizeWorkingSets(
            listOf(
                set(repsText = "8", outcome = SetOutcome.COMPLETED),
                set(repsText = "4", outcome = SetOutcome.FAILED, number = 2),
                set(number = 3),
            ),
        )
        assertEquals(3, summary.workingSetCount)
        assertEquals(2, summary.loggedCount)
        assertEquals(1, summary.completedCount)
        assertEquals(1, summary.failedCount)
        assertEquals("2 of 3 sets logged · 1 below target", summaryStatusText(summary))
        assertEquals(SummaryStatusIcon.SOME_FAILED, summaryStatusIcon(summary))
        val notLogged = summarizeWorkingSets(listOf(set(), set(number = 2)))
        assertEquals("0 of 2 sets logged", summaryStatusText(notLogged))
        assertEquals(SummaryStatusIcon.NOT_LOGGED, summaryStatusIcon(notLogged))
        val allMet = summarizeWorkingSets(
            listOf(set(repsText = "8", outcome = SetOutcome.COMPLETED), set(repsText = "8", outcome = SetOutcome.COMPLETED, number = 2)),
        )
        assertEquals("2 of 2 sets logged", summaryStatusText(allMet))
        assertEquals(SummaryStatusIcon.ALL_MET, summaryStatusIcon(allMet))
    }

    @Test
    fun commonTargetOnlyWhenEveryWorkingSetAgrees() {
        val shared = summarizeWorkingSets(
            listOf(set(targetRepMin = 8, targetRepMax = 12), set(targetRepMin = 8, targetRepMax = 12, number = 2)),
        )
        assertEquals(SummaryTarget(8, 12), shared.commonRepTarget)
        assertEquals("Target 8–12 reps", formatCommonRepTarget(shared.commonRepTarget))
        val differing = summarizeWorkingSets(
            listOf(set(targetRepMin = 8, targetRepMax = 12), set(targetRepMin = 5, targetRepMax = 10, number = 2)),
        )
        assertNull(differing.commonRepTarget)
        val none = summarizeWorkingSets(listOf(set(), set(number = 2)))
        assertNull(none.commonRepTarget)
        assertNull(formatCommonRepTarget(null))
        assertEquals("Target 8+ reps", formatCommonRepTarget(SummaryTarget(8, null)))
        val sharedDuration = summarizeWorkingSets(
            listOf(set(targetDurationMin = 30, targetDurationMax = 60), set(targetDurationMin = 30, targetDurationMax = 60, number = 2)),
        )
        assertEquals(SummaryTarget(30, 60), sharedDuration.commonDurationTarget)
        assertEquals("Target 30–60 s", formatCommonDurationTarget(sharedDuration.commonDurationTarget))
    }

    @Test
    fun initialSetsExpandedFalseWhenEveryShownChannelIsUniform() {
        val uniform = listOf(set(weightText = "40", repsText = "8"), set(weightText = "40", repsText = "8", number = 2))
        assertFalse(initialSetsExpanded(uniform, showsWeight = true, showsReps = true, showsDuration = false))
        // An empty uniform session is uniform too.
        assertFalse(initialSetsExpanded(listOf(set(), set(number = 2)), showsWeight = true, showsReps = true, showsDuration = false))
    }

    @Test
    fun initialSetsExpandedTrueWhenAShownChannelIsMixed() {
        val mixedWeight = listOf(set(weightText = "40"), set(weightText = "60", number = 2))
        assertTrue(initialSetsExpanded(mixedWeight, showsWeight = true, showsReps = true, showsDuration = false))
        val mixedReps = listOf(set(repsText = "8"), set(repsText = "10", number = 2))
        assertTrue(initialSetsExpanded(mixedReps, showsWeight = false, showsReps = true, showsDuration = false))
        // A channel the exercise does not show never forces expansion.
        assertFalse(initialSetsExpanded(mixedWeight, showsWeight = false, showsReps = false, showsDuration = false))
        // Warm-up differences never force expansion (warm-ups are not shown channels).
        val mixedWarmUps = listOf(set(weightText = "20", isWarmup = true), set(weightText = "40"), set(weightText = "40", number = 3))
        assertFalse(initialSetsExpanded(mixedWarmUps, showsWeight = true, showsReps = true, showsDuration = false))
    }
}