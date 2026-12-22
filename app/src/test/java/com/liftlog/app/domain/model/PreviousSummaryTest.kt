package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The compact "Previous" line: one summary of the previous session's working sets with en-dash
 * ranges where the sets disagree. Pure display logic — no UI, no storage.
 */
class PreviousSummaryTest {

    @Test
    fun identicalWorkingSetsCollapseToOneLine() {
        val sets = (1..4).map { set(setId = "s$it", weightKg = 90.0, actualReps = 5) }
        assertEquals("4 sets · 90 kg · 5 reps", previousSummary(sets))
    }

    @Test
    fun differingSetsUseEnDashRanges() {
        val sets = listOf(
            set(setId = "s1", weightKg = 80.0, actualReps = 5),
            set(setId = "s2", weightKg = 100.0, actualReps = 7),
        )
        assertEquals("2 sets · 80–100 kg · 5–7 reps", previousSummary(sets))
    }

    @Test
    fun poundsRangeShowsTheUnitExactlyOnce() {
        // 81.646626 kg ≈ 180 lb and 90.718474 kg ≈ 200 lb under the display conversion.
        val sets = listOf(
            set(setId = "s1", weightKg = 81.646626, actualReps = 5),
            set(setId = "s2", weightKg = 90.718474, actualReps = 5),
        )
        assertEquals("2 sets · 180–200 lb · 5 reps", previousSummary(sets, WeightUnit.LB))
    }

    @Test
    fun poundsSingleValueRoundsToOneDecimal() {
        val sets = listOf(set(setId = "s1", weightKg = 90.0, actualReps = 5))
        assertEquals("1 set · 198.4 lb · 5 reps", previousSummary(sets, WeightUnit.LB))
    }

    @Test
    fun warmUpSetsAreExcludedFromTheSummary() {
        val sets = listOf(
            set(setId = "w1", weightKg = 40.0, actualReps = 10, isWarmup = true),
            set(setId = "w2", weightKg = 60.0, actualReps = 8, isWarmup = true),
            set(setId = "s1", weightKg = 100.0, actualReps = 5),
            set(setId = "s2", weightKg = 100.0, actualReps = 5),
        )
        assertEquals("2 sets · 100 kg · 5 reps", previousSummary(sets))
    }

    @Test
    fun warmUpOnlySessionFallsBackToAllSets() {
        val sets = listOf(
            set(setId = "w1", weightKg = 40.0, actualReps = 10, isWarmup = true),
            set(setId = "w2", weightKg = 40.0, actualReps = 10, isWarmup = true),
        )
        assertEquals("2 sets · 40 kg · 10 reps", previousSummary(sets))
    }

    @Test
    fun durationSetsRenderSeconds() {
        val sets = (1..3).map { set(setId = "s$it", actualDurationSeconds = 45) }
        assertEquals("3 sets · 45 s", previousSummary(sets))
    }

    @Test
    fun durationRangeUsesEnDash() {
        val sets = listOf(
            set(setId = "s1", actualDurationSeconds = 30),
            set(setId = "s2", actualDurationSeconds = 45),
        )
        assertEquals("2 sets · 30 s–45 s", previousSummary(sets))
    }

    @Test
    fun repsAndDurationBothAppearInPartOrder() {
        val sets = listOf(set(setId = "s1", actualReps = 5, actualDurationSeconds = 45))
        assertEquals("1 set · 5 reps · 45 s", previousSummary(sets))
    }

    @Test
    fun setsWithoutWeightSkipTheWeightPart() {
        val sets = listOf(
            set(setId = "s1", weightKg = 100.0, actualReps = 5),
            set(setId = "s2", actualReps = 8),
        )
        // The weight part comes from the subset that has weight; reps range over both.
        assertEquals("2 sets · 100 kg · 5–8 reps", previousSummary(sets))
    }

    @Test
    fun singleSetIsSingular() {
        val sets = listOf(set(setId = "s1", weightKg = 70.0, actualReps = 6))
        assertEquals("1 set · 70 kg · 6 reps", previousSummary(sets))
    }

    @Test
    fun targetsAreNotPartOfTheCompactLine() {
        val sets = listOf(set(setId = "s1", weightKg = 70.0, actualReps = 6, targetMin = 6, targetMax = 8))
        assertEquals("1 set · 70 kg · 6 reps", previousSummary(sets))
    }

    @Test
    fun noDisplayableValuesReturnsNull() {
        val sets = listOf(set(setId = "s1"), set(setId = "s2"))
        assertNull(previousSummary(sets))
    }

    @Test
    fun valuelessSetsAreSkippedWithoutBreakingTheCount() {
        val sets = listOf(
            set(setId = "s1", weightKg = 100.0, actualReps = 5),
            set(setId = "s2"),
            set(setId = "s3", weightKg = 100.0, actualReps = 5),
        )
        assertEquals("2 sets · 100 kg · 5 reps", previousSummary(sets))
    }

    private fun set(
        setId: String,
        weightKg: Double? = null,
        actualReps: Int? = null,
        actualDurationSeconds: Int? = null,
        targetMin: Int? = null,
        targetMax: Int? = null,
        isWarmup: Boolean = false,
    ) = SetEntry(
        setId = setId,
        sessionExerciseId = "se-1",
        setNumber = 1,
        weightKg = weightKg,
        actualReps = actualReps,
        targetRepMin = targetMin,
        targetRepMax = targetMax,
        actualDurationSeconds = actualDurationSeconds,
        isWarmup = isWarmup,
        isCompleted = true,
        rir = null,
        createdAt = 0L,
        updatedAt = 0L,
    )
}