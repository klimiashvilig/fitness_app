package com.liftlog.app.domain.analytics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Task 6 date-filter fixtures (plan §8/§24): calendar boundaries, never fixed-day
 * approximations; ALL has no bound; the filter keeps the boundary day inclusive. The time
 * zone is pinned so the tests are host-independent.
 */
class DateRangeFilterTest {

    private val tz = TimeZone.getTimeZone("UTC")

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 10): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    private fun localMidnightOf(year: Int, month: Int, day: Int): Long = millis(year, month, day, 0)

    @Test
    fun allRangeHasNoWindowStart() {
        assertNull(DateRangeFilter.windowStartMillis(ChartDateRange.ALL, millis(2026, 3, 15), tz))
    }

    @Test
    fun oneMonthIsACalendarMonthNotThirtyDays() {
        // Reference: 2026-05-31. One calendar month back is 2026-04-30 (31 days); a fixed
        // 30-day approximation would wrongly start at 2026-05-01.
        val start = DateRangeFilter.windowStartMillis(ChartDateRange.ONE_MONTH, millis(2026, 5, 31), tz)
        assertEquals(localMidnightOf(2026, 4, 30), start)
    }

    @Test
    fun monthArithmeticClampsToEndOfShorterMonths() {
        // Platform calendar semantics: 2026-03-31 minus one month clamps to 2026-02-28.
        val start = DateRangeFilter.windowStartMillis(ChartDateRange.ONE_MONTH, millis(2026, 3, 31), tz)
        assertEquals(localMidnightOf(2026, 2, 28), start)
        // Leap year: 2024-03-31 minus one month → 2024-02-29.
        val leap = DateRangeFilter.windowStartMillis(ChartDateRange.ONE_MONTH, millis(2024, 3, 31), tz)
        assertEquals(localMidnightOf(2024, 2, 29), leap)
    }

    @Test
    fun threeSixAndTwelveMonthRanges() {
        val reference = millis(2026, 12, 9)
        assertEquals(
            localMidnightOf(2026, 9, 9),
            DateRangeFilter.windowStartMillis(ChartDateRange.THREE_MONTHS, reference, tz),
        )
        assertEquals(
            localMidnightOf(2026, 6, 9),
            DateRangeFilter.windowStartMillis(ChartDateRange.SIX_MONTHS, reference, tz),
        )
        assertEquals(
            localMidnightOf(2025, 12, 9),
            DateRangeFilter.windowStartMillis(ChartDateRange.ONE_YEAR, reference, tz),
        )
    }

    @Test
    fun windowStartIsLocalMidnightSoTheWholeBoundaryDayIsIncluded() {
        val start = DateRangeFilter.windowStartMillis(ChartDateRange.ONE_MONTH, millis(2026, 12, 9, 14), tz)!!
        val calendar = Calendar.getInstance(tz).apply { timeInMillis = start }
        assertEquals(0, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, calendar.get(Calendar.MINUTE))
    }

    @Test
    fun filterKeepsTheBoundaryInstantInclusiveAndDropsEarlierOnes() {
        val rows = listOf(
            "before" to millis(2026, 10, 1),
            "boundary" to localMidnightOf(2026, 11, 9),
            "inside" to millis(2026, 12, 1),
        )
        val reference = millis(2026, 12, 9, 14)
        val kept = DateRangeFilter.filter(
            rows,
            ChartDateRange.ONE_MONTH,
            reference,
            tz,
        ) { it.second }
        assertEquals(listOf("boundary", "inside"), kept.map { it.first })
    }

    @Test
    fun allRangeKeepsEverythingWithoutCopying() {
        val rows = listOf(1, 2, 3)
        assertSame(rows, DateRangeFilter.filter(rows, ChartDateRange.ALL, millis(2026, 1, 1), tz) { it.toLong() })
    }

    @Test
    fun everyRangeLabelMatchesThePlan() {
        assertEquals("1M", ChartDateRange.ONE_MONTH.label)
        assertEquals("3M", ChartDateRange.THREE_MONTHS.label)
        assertEquals("6M", ChartDateRange.SIX_MONTHS.label)
        assertEquals("1Y", ChartDateRange.ONE_YEAR.label)
        assertEquals("ALL", ChartDateRange.ALL.label)
    }
}
