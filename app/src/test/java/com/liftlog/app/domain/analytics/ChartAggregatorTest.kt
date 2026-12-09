package com.liftlog.app.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Task 6 required fixtures for the exercise-progression aggregation (ARCHITECTURE.md §8.1,
 * plan §24): several dates with one range, multiple ranges on the same date, differing
 * weights/reps within one range, warm-ups heavier than working sets, incomplete sets,
 * unspecified ranges, tied maxima with the deterministic representative rule, defensive
 * eligibility re-checks, deterministic bucket order, and local-date grouping.
 *
 * All tests pin the time zone explicitly so they are host-independent.
 */
class ChartAggregatorTest {

    private val tz = TimeZone.getTimeZone("UTC")

    private fun day(epochDay: Int, hour: Int = 12): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.MARCH, epochDay, hour, 0, 0)
        }.timeInMillis

    private fun row(
        setId: String,
        day: Long,
        weightKg: Double,
        reps: Int? = 5,
        min: Int? = 4,
        max: Int? = 6,
        warmup: Boolean = false,
        completed: Boolean = true,
        updatedAt: Long = 1_000L,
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
    fun severalDatesWithOneRangePlotOnePointPerDateWithTheMaxWeight() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("a", day(1), 70.0),
                row("b", day(1), 72.5), // same date, heavier — wins the day
                row("c", day(8), 75.0),
                row("d", day(15), 75.0, reps = 6),
            ),
            tz,
        )
        assertEquals(1, chart.series.size)
        val series = chart.series.single()
        assertEquals(RepRangeBucket(4, 6), series.bucket)
        assertEquals(3, series.points.size)
        assertEquals(72.5, series.points[0].weightKg, 0.0)
        assertEquals("b", series.points[0].setId)
        assertEquals(75.0, series.points[1].weightKg, 0.0)
        assertEquals(6, series.points[2].actualReps)
        // Chronological order.
        assertTrue(series.points[0].dayStartMillis < series.points[1].dayStartMillis)
    }

    @Test
    fun multipleRangesOnTheSameDateAreSeparateSeriesAndNeverMerged() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("a", day(3), 70.0, min = 4, max = 6),
                row("b", day(3), 65.0, min = 6, max = 8),
                // A DIFFERENT pair is a different bucket — never merged with (4,6).
                row("c", day(3), 68.0, min = 4, max = 8),
            ),
            tz,
        )
        assertEquals(3, chart.series.size)
        // Stable order: (4,6) then (4,8) then (6,8).
        assertEquals(listOf(RepRangeBucket(4, 6), RepRangeBucket(4, 8), RepRangeBucket(6, 8)),
            chart.series.map { it.bucket })
        assertEquals(70.0, chart.series[0].points.single().weightKg, 0.0)
        assertEquals(68.0, chart.series[1].points.single().weightKg, 0.0)
        assertEquals(65.0, chart.series[2].points.single().weightKg, 0.0)
    }

    @Test
    fun warmUpSetsHeavierThanAllWorkingSetsAreExcluded() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("warm", day(2), 200.0, warmup = true),
                row("w1", day(2), 70.0),
                row("w2", day(2), 80.0),
            ),
            tz,
        )
        val point = chart.series.single().points.single()
        assertEquals(80.0, point.weightKg, 0.0)
        assertEquals("w2", point.setId)
        assertEquals(1, point.tiedSetCount)
    }

    @Test
    fun incompleteSetsAreExcluded() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("done", day(2), 70.0),
                row("notDone", day(2), 300.0, completed = false),
            ),
            tz,
        )
        assertEquals(70.0, chart.series.single().points.single().weightKg, 0.0)
    }

    @Test
    fun eligibilityIsReCheckedDefensivelyEvenIfFlagsArriveUnfiltered() {
        // The SQL boundary filters eligibility; the pure aggregator must re-check the flags
        // so the rule holds even for unfiltered input (and is unit-testable on raw fixtures).
        assertTrue(ChartAggregator.isEligible(row("ok", day(1), 70.0)))
        assertFalse(ChartAggregator.isEligible(row("w", day(1), 70.0, warmup = true)))
        assertFalse(ChartAggregator.isEligible(row("i", day(1), 70.0, completed = false)))
    }

    @Test
    fun unspecifiedRangeIsAnExplicitSeparateSeries() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("d1", day(1), 70.0, min = 4, max = 6),
                row("u1", day(1), 60.0, min = null, max = null),
                row("u2", day(5), 62.0, min = null, max = null),
            ),
            tz,
        )
        assertEquals(2, chart.series.size)
        val defined = chart.series.first { it.bucket == RepRangeBucket(4, 6) }
        val unspecified = chart.series.last { it.bucket.isUnspecified }
        assertEquals("Unspecified", unspecified.bucket.label())
        assertEquals(1, defined.points.size)
        assertEquals(2, unspecified.points.size)
        // Unspecified is never merged into a defined range, and sorts last.
        assertTrue(chart.series.last().bucket.isUnspecified)
    }

    @Test
    fun tiedMaximaKeepTheDeterministicRepresentativeAndTheTieCount() {
        val chart = ChartAggregator.aggregate(
            listOf(
                // Two sets tie at 80 kg on the same date and bucket.
                row("set-a", day(1), 80.0, reps = 5, updatedAt = 500L),
                row("set-b", day(1), 80.0, reps = 6, updatedAt = 900L),
            ),
            tz,
        )
        val point = chart.series.single().points.single()
        assertEquals(80.0, point.weightKg, 0.0)
        assertEquals(2, point.tiedSetCount)
        // Greatest updated_at wins the representative.
        assertEquals("set-b", point.setId)
        assertEquals(6, point.actualReps)
    }

    @Test
    fun tieOnUpdatedAtFallsBackToTheLexicographicallySmallestSetId() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("zzz", day(1), 80.0, updatedAt = 500L),
                row("aaa", day(1), 80.0, updatedAt = 500L),
            ),
            tz,
        )
        val point = chart.series.single().points.single()
        assertEquals(2, point.tiedSetCount)
        assertEquals("aaa", point.setId)
    }

    @Test
    fun bucketOrderIsDeterministicSortedByMinMaxWithUnspecifiedLast() {
        val ordered = RepRangeBucket.stableOrder(
            listOf(
                RepRangeBucket(null, null),
                RepRangeBucket(6, 8),
                RepRangeBucket(4, 6),
                RepRangeBucket(4, 8),
            ),
        )
        assertEquals(
            listOf(
                RepRangeBucket(4, 6),
                RepRangeBucket(4, 8),
                RepRangeBucket(6, 8),
                RepRangeBucket(null, null),
            ),
            ordered,
        )
    }

    @Test
    fun sessionsOnTheSameLocalDateGroupIntoOnePointAcrossTimesOfDay() {
        val chart = ChartAggregator.aggregate(
            listOf(
                row("morning", day(7, hour = 6), 70.0),
                row("evening", day(7, hour = 21), 75.0),
            ),
            tz,
        )
        assertEquals(1, chart.series.single().points.size)
        assertEquals(75.0, chart.series.single().points.single().weightKg, 0.0)
    }

    @Test
    fun localDateGroupingUsesTheGivenTimeZoneNotUtc() {
        // 2026-03-07 23:30 UTC is already 2026-03-08 in New York — the local date bucket
        // follows the device zone at query time (documented §8.1 limitation).
        val ny = TimeZone.getTimeZone("America/New_York")
        val lateUtcInstant = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.MARCH, 7, 23, 30, 0)
        }.timeInMillis
        val earlyUtcInstant = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.MARCH, 8, 2, 0, 0)
        }.timeInMillis
        val chart = ChartAggregator.aggregate(
            listOf(row("a", lateUtcInstant, 70.0), row("b", earlyUtcInstant, 71.0)),
            ny,
        )
        // Both instants are the SAME local day in New York → one point.
        assertEquals(1, chart.series.single().points.size)
        assertEquals(71.0, chart.series.single().points.single().weightKg, 0.0)
    }

    @Test
    fun emptyInputYieldsAnEmptyChartNeverAFakeZero() {
        val chart = ChartAggregator.aggregate(emptyList(), tz)
        assertFalse(chart.hasData)
        assertTrue(chart.series.isEmpty())
    }

    @Test
    fun dayStartIsLocalMidnightOfTheSessionsDate() {
        val instant = day(10, hour = 15)
        val midnight = ChartAggregator.localDayStart(instant, tz)
        val calendar = Calendar.getInstance(tz).apply { timeInMillis = midnight }
        assertEquals(0, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, calendar.get(Calendar.MINUTE))
        assertEquals(10, calendar.get(Calendar.DAY_OF_MONTH))
    }
}
