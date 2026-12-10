package com.liftlog.app.domain.analytics

import com.liftlog.app.ui.progress.durationTooltipForPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Task 7 duration analytics (plan §8.4/§9.2, ARCHITECTURE.md §20.5): the weight-chart rules
 * mirrored per channel — eligibility, exact-pair buckets with an explicit Unspecified series,
 * local-day grouping, MAX duration values (never summed), the deterministic tie representative,
 * and the duration records. Channels never mix: the aggregator only ever reads duration rows.
 */
class DurationAnalyticsTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private fun dayStart(day: Int): Long = Calendar.getInstance(utc).apply {
        clear()
        set(2026, Calendar.MARCH, day, 0, 0, 0)
    }.timeInMillis

    private fun row(
        setId: String,
        day: Int,
        seconds: Int?,
        min: Int? = null,
        max: Int? = null,
        warmup: Boolean = false,
        completed: Boolean = true,
        updatedAt: Long = 1_000L,
    ) = DurationSetRow(
        setId = setId,
        startedAt = dayStart(day),
        actualDurationSeconds = seconds,
        targetDurationMinSeconds = min,
        targetDurationMaxSeconds = max,
        isWarmup = warmup,
        isCompleted = completed,
        updatedAt = updatedAt,
    )

    @Test
    fun eligibilityExcludesWarmupIncompleteAndNullDuration() {
        assertTrue(DurationChartAggregator.isEligible(row("a", 1, 30)))
        assertFalse(DurationChartAggregator.isEligible(row("b", 1, 30, warmup = true)))
        assertFalse(DurationChartAggregator.isEligible(row("c", 1, 30, completed = false)))
        // A null duration is not a duration record — the channel filter is structural.
        assertFalse(DurationChartAggregator.isEligible(row("d", 1, null)))
        val chart = DurationChartAggregator.aggregate(
            listOf(
                row("a", 1, 30),
                row("b", 1, 60, warmup = true),
                row("c", 1, 90, completed = false),
                row("d", 1, null),
            ),
            utc,
        )
        // Only the fully eligible row "a" reaches the chart.
        assertTrue(chart.hasData)
        assertEquals(30, chart.series.single().points.single().durationSeconds)
    }

    @Test
    fun bucketsAreExactPairsAndUnspecifiedIsItsOwnSeries() {
        val chart = DurationChartAggregator.aggregate(
            listOf(
                row("a", 1, 38, min = 30, max = 45),
                row("b", 1, 50), // Unspecified
            ),
            utc,
        )
        val labels = chart.series.map { it.bucket.label() }
        assertEquals(listOf("30–45 s", "Unspecified"), labels)
        // Different pairs are never merged; Unspecified is never merged into a range.
        assertEquals(1, chart.series.first { it.bucket.isUnspecified }.points.size)
        assertEquals(1, chart.series.first { !it.bucket.isUnspecified }.points.size)
    }

    @Test
    fun valueIsTheMaximumDurationNeverTheSum() {
        val chart = DurationChartAggregator.aggregate(
            listOf(
                row("a", 1, 38, min = 30, max = 45),
                row("b", 1, 42, min = 30, max = 45),
                row("c", 1, 35, min = 30, max = 45),
            ),
            utc,
        )
        // Spanish-squat example: sets 38/42/35 s — the chart plots the max (42), never 115.
        val point = chart.series.single().points.single()
        assertEquals(42, point.durationSeconds)
        assertEquals(1, point.tiedSetCount)
        assertEquals("b", point.setId)
    }

    @Test
    fun tieRepresentativeIsGreatestUpdatedAtThenSmallestIdWithTieCount() {
        val chart = DurationChartAggregator.aggregate(
            listOf(
                row("set-a", 1, 42, updatedAt = 1_000L),
                row("set-b", 1, 42, updatedAt = 2_000L),
                row("set-c", 1, 42, updatedAt = 2_000L),
            ),
            utc,
        )
        val point = chart.series.single().points.single()
        assertEquals(42, point.durationSeconds)
        assertEquals(3, point.tiedSetCount)
        // Greatest updated_at (b and c tie at 2000), tie-broken by lexicographically smallest
        // setId → "set-b".
        assertEquals("set-b", point.setId)
    }

    @Test
    fun pointsGroupByLocalDayAndSortChronologically() {
        val chart = DurationChartAggregator.aggregate(
            listOf(
                row("a", 3, 40, min = 30, max = 45),
                row("b", 1, 35, min = 30, max = 45),
                row("c", 2, 41, min = 30, max = 45),
            ),
            utc,
        )
        val days = chart.series.single().points.map { it.dayStartMillis }
        assertEquals(listOf(dayStart(1), dayStart(2), dayStart(3)), days)
    }

    @Test
    fun recordsPickTheLongestPerBucketAndPerDurationWithDeterministicTies() {
        val records = DurationRecordsAnalyzer.bestPerBucket(
            listOf(
                row("a", 1, 38, min = 30, max = 45),
                row("b", 2, 42, min = 30, max = 45),
                row("c", 3, 55, warmup = true), // warm-up never counts
                row("d", 4, 99, completed = false), // incomplete never counts
            ),
        )
        assertEquals(1, records.size)
        assertEquals(42, records[0].durationSeconds)
        assertEquals(DurationBucket(30, 45), records[0].bucket)
        assertEquals("b", records[0].sourceSetId)

        val perSeconds = DurationRecordsAnalyzer.bestPerDurationSeconds(
            listOf(row("a", 1, 42), row("b", 2, 42, updatedAt = 5_000L)),
        )
        assertEquals(1, perSeconds.size)
        assertEquals(42, perSeconds[0].durationSeconds)
        assertEquals("b", perSeconds[0].sourceSetId)
    }

    @Test
    fun durationTooltipMirrorsBucketDurationAndTiedCount() {
        val chart = DurationChart(
            series = listOf(
                DurationChartSeries(
                    bucket = DurationBucket(30, 45),
                    points = listOf(
                        DurationChartPoint(dayStart(), 42, "s1", tiedSetCount = 2),
                    ),
                ),
            ),
        )
        val text = durationTooltipForPoint(chart, DurationBucket(30, 45), dayStart())!!
        assertTrue(text.contains("42 s"))
        assertTrue(text.contains("30–45 s"))
        assertTrue(text.contains("(+1 tied sets)"))
        assertNull(durationTooltipForPoint(chart, DurationBucket(null, null), dayStart()))
    }

    private fun dayStart(): Long = dayStart(1)
}