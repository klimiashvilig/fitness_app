package com.liftlog.app.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Task 6 records/1RM fixtures (ARCHITECTURE.md §8.2, plan §9.2): highest working-set weight
 * per bucket and per actual-reps, warm-up/incomplete exclusion, the Epley formula, the
 * best-set-per-bucket rule for estimates, missing/invalid repetition handling, and the
 * deterministic tie rules.
 */
class RecordsAnalyzerTest {

    private val tz = TimeZone.getTimeZone("UTC")

    private fun day(dayOfMonth: Int): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.MARCH, dayOfMonth, 10, 0, 0)
        }.timeInMillis

    private fun row(
        setId: String,
        weightKg: Double,
        reps: Int? = 5,
        min: Int? = 4,
        max: Int? = 6,
        warmup: Boolean = false,
        completed: Boolean = true,
        updatedAt: Long = 1_000L,
        day: Long = day(1),
    ) = ChartSetRow(
        setId = setId,
        startedAt = day,
        weightKg = weightKg,
        actualReps = reps,
        targetRepMin = min,
        targetRepMax = max,
        isWarmup = warmup,
        isCompleted = completed,
        updatedAt = updatedAt,
    )

    @Test
    fun bestPerBucketTakesTheHighestCompletedWorkingSetWeight() {
        val records = RecordsAnalyzer.bestPerBucket(
            listOf(
                row("warm", 120.0, warmup = true),
                row("incomplete", 150.0, completed = false),
                row("a", 70.0),
                row("b", 85.0, day = day(5)),
                row("c", 60.0, min = 8, max = 10),
            ),
        )
        assertEquals(2, records.size)
        val bucket46 = records.first { it.bucket == RepRangeBucket(4, 6) }
        assertEquals(85.0, bucket46.weightKg, 0.0)
        assertEquals(day(5), bucket46.startedAt)
        val bucket810 = records.first { it.bucket == RepRangeBucket(8, 10) }
        assertEquals(60.0, bucket810.weightKg, 0.0)
    }

    @Test
    fun bestPerBucketTieResolutionIsUpdatedAtThenSetId() {
        val records = RecordsAnalyzer.bestPerBucket(
            listOf(
                row("older", 85.0, updatedAt = 100L),
                row("newer", 85.0, updatedAt = 900L),
            ),
        )
        assertEquals(1, records.size)
        assertEquals(85.0, records.single().weightKg, 0.0)
        // Greatest updated_at wins the representative identity.
        assertEquals("newer", records.single().sourceSetId)

        // Equal updated_at → lexicographically smallest id wins.
        val tied = RecordsAnalyzer.bestPerBucket(
            listOf(
                row("zzz", 85.0, updatedAt = 100L),
                row("aaa", 85.0, updatedAt = 100L),
            ),
        )
        assertEquals(85.0, tied.single().weightKg, 0.0)
        assertEquals("aaa", tied.single().sourceSetId)
    }

    @Test
    fun bestPerRepCountKeepsOneRecordPerMeaningfulRepCountOnly() {
        val records = RecordsAnalyzer.bestPerRepCount(
            listOf(
                row("r5a", 70.0, reps = 5),
                row("r5b", 75.0, reps = 5),
                row("r10", 60.0, reps = 10),
                row("warm", 200.0, reps = 5, warmup = true),
                row("zero", 90.0, reps = 0), // not meaningful — skipped
                row("null", 95.0, reps = null), // skipped
            ),
        )
        assertEquals(2, records.size)
        assertEquals(5, records[0].actualReps)
        assertEquals(75.0, records[0].weightKg, 0.0)
        assertEquals(10, records[1].actualReps)
        assertEquals(60.0, records[1].weightKg, 0.0)
    }

    @Test
    fun epleyEstimateFollowsTheApprovedFormula() {
        // 1RM ≈ weight × (1 + reps / 30)
        assertEquals(100.0, RecordsAnalyzer.epleyEstimateKg(100.0, 0), 1e-9)
        assertEquals(110.0, RecordsAnalyzer.epleyEstimateKg(100.0, 3), 1e-9)
        assertEquals(105.0, RecordsAnalyzer.epleyEstimateKg(90.0, 5), 1e-9)
    }

    @Test
    fun estimatePerBucketUsesTheBestSetForTheEstimateNotJustTheHeaviest() {
        val estimates = RecordsAnalyzer.estimatedOneRepMaxPerBucket(
            listOf(
                row("heavy", 100.0, reps = 3), // estimate 110
                row("endurance", 90.0, reps = 8), // estimate 114 → wins
            ),
        )
        assertEquals(1, estimates.size)
        val estimate = estimates.single()
        assertEquals(114.0, estimate.estimateKg, 1e-9)
        assertEquals(90.0, estimate.sourceWeightKg, 0.0)
        assertEquals(8, estimate.sourceReps)
    }

    @Test
    fun estimateSkipsRowsWithMissingOrInvalidRepetitionData() {
        val estimates = RecordsAnalyzer.estimatedOneRepMaxPerBucket(
            listOf(
                row("no-reps", 100.0, reps = null),
                row("zero-reps", 120.0, reps = 0),
                row("incomplete", 200.0, reps = 5, completed = false),
                row("warmup", 210.0, reps = 5, warmup = true),
                row("valid", 80.0, reps = 5),
            ),
        )
        assertEquals(1, estimates.size)
        assertEquals(80.0 * (1 + 5.0 / 30), estimates.single().estimateKg, 1e-9)
    }

    @Test
    fun estimateTieResolutionIsDeterministic() {
        // Genuinely equal Epley estimates under exact binary arithmetic:
        // 44 × (1 + 15/30) = 66.0 and 33 × (1 + 30/30) = 66.0.
        val equal = RecordsAnalyzer.estimatedOneRepMaxPerBucket(
            listOf(
                row("aaa", 44.0, reps = 15),
                row("bbb", 33.0, reps = 30),
            ),
        )
        assertEquals(1, equal.size)
        assertEquals(66.0, equal.single().estimateKg, 1e-9)
        // Heavier source weight wins the tie (44 > 33).
        assertEquals(44.0, equal.single().sourceWeightKg, 0.0)
        assertEquals("aaa", equal.single().sourceSetId)
    }

    @Test
    fun estimateTieOnEstimateAndWeightFallsBackToUpdateAtThenSetId() {
        // Identical weight AND reps → identical estimate; the documented fallback chain
        // (greatest updated_at, then smallest set_id) picks the representative.
        val byUpdate = RecordsAnalyzer.estimatedOneRepMaxPerBucket(
            listOf(
                row("older", 100.0, reps = 3, updatedAt = 100L),
                row("newer", 100.0, reps = 3, updatedAt = 900L),
            ),
        )
        assertEquals("newer", byUpdate.single().sourceSetId)

        val byId = RecordsAnalyzer.estimatedOneRepMaxPerBucket(
            listOf(
                row("zzz", 100.0, reps = 3, updatedAt = 100L),
                row("aaa", 100.0, reps = 3, updatedAt = 100L),
            ),
        )
        assertEquals("aaa", byId.single().sourceSetId)
    }

    @Test
    fun emptyInputYieldsNoRecords() {
        assertTrue(RecordsAnalyzer.bestPerBucket(emptyList()).isEmpty())
        assertTrue(RecordsAnalyzer.bestPerRepCount(emptyList()).isEmpty())
        assertTrue(RecordsAnalyzer.estimatedOneRepMaxPerBucket(emptyList()).isEmpty())
    }
}
