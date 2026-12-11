package com.liftlog.app.ui.components.charts

import com.liftlog.app.domain.analytics.ChartDateRange
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM coverage for the chart history-window math: calendar-based windows (months of different
 * lengths, end-of-month clamping, DST transitions), clamping into the data bounds, inclusive
 * point selection, and the step buttons' tiling behaviour.
 */
class ChartWindowTest {

    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun millisOf(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance(utc).apply {
            clear()
            set(year, month - 1, day, hour, 0, 0)
        }.timeInMillis

    @Test
    fun allRangeSpansTheWholeData() {
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ALL, windowEnd = 999_999L, dataStart = 100L, dataEnd = 200L, timeZone = utc,
        )
        assertEquals(ChartWindow(100L, 200L), window)
    }

    @Test
    fun windowWithoutAnchorPinsToTheNewestData() {
        val end = millisOf(2024, 5, 20)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart = 0L, dataEnd = end, timeZone = utc,
        )
        assertNotNull(window)
        assertEquals(end, window!!.endMillis)
        // One calendar month earlier, at local midnight of that day (not 30 fixed days).
        assertEquals(millisOf(2024, 4, 20, hour = 0), window.startMillis)
    }

    @Test
    fun anchorBeyondTheDataIsClamped() {
        val end = millisOf(2024, 5, 20)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, windowEnd = end + 90L * 86_400_000,
            dataStart = 0L, dataEnd = end, timeZone = utc,
        )
        assertEquals(end, window!!.endMillis)
    }

    @Test
    fun anchorBeforeTheDataIsClamped() {
        val start = millisOf(2024, 5, 1)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, windowEnd = start - 10L * 86_400_000,
            dataStart = start, dataEnd = start + 86_400_000, timeZone = utc,
        )
        assertEquals(start, window!!.endMillis)
    }

    @Test
    fun monthArithmeticClampsEndOfMonths() {
        // Jan 31 minus one calendar month = Dec 31 (platform month clamping), not Feb 0.
        val end = millisOf(2024, 1, 31)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart = 0L, dataEnd = end, timeZone = utc,
        )
        assertEquals(millisOf(2023, 12, 31, hour = 0), window!!.startMillis)
        // Mar 31 minus one month in a LEAP year = Feb 29.
        val leapEnd = millisOf(2024, 3, 31)
        val leapWindow = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart = 0L, dataEnd = leapEnd, timeZone = utc,
        )
        assertEquals(millisOf(2024, 2, 29, hour = 0), leapWindow!!.startMillis)
        // Feb in a non-leap year = Feb 28.
        val commonEnd = millisOf(2023, 3, 31)
        val commonWindow = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart = 0L, dataEnd = commonEnd, timeZone = utc,
        )
        assertEquals(millisOf(2023, 2, 28, hour = 0), commonWindow!!.startMillis)
    }

    @Test
    fun windowStartIsDSTSafeAcrossSpringTransition() {
        // New York DST spring-forward: 2024-03-10. A window ending 2024-04-03 must start at
        // local MIDNIGHT of 2024-03-03 (the 23-hour day never shifts the calendar boundary).
        val ny = TimeZone.getTimeZone("America/New_York")
        fun nyMillis(year: Int, month: Int, day: Int, hour: Int): Long =
            Calendar.getInstance(ny).apply {
                clear()
                set(year, month - 1, day, hour, 0, 0)
            }.timeInMillis
        val end = nyMillis(2024, 4, 3, 12)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart = 0L, dataEnd = end, timeZone = ny,
        )
        assertEquals(nyMillis(2024, 3, 3, 0), window!!.startMillis)
        // And the point on the boundary day itself is inside the window.
        val boundaryPoint = nyMillis(2024, 3, 3, 9)
        val inside = ChartWindowMath.pointsInWindow(
            listOf(boundaryPoint), window, xOf = { it },
        )
        assertEquals(1, inside.size)
    }

    @Test
    fun pointsInWindowAreInclusiveOnBothEdges() {
        val window = ChartWindow(100L, 200L)
        val points = listOf(
            50L to "before", 100L to "start", 150L to "middle", 200L to "end", 250L to "after",
        )
        val inside = ChartWindowMath.pointsInWindow(points, window) { it.first }
        assertEquals(listOf("start", "middle", "end"), inside.map { it.second })
    }

    @Test
    fun stepButtonsTileTheTimelineWithoutGaps() {
        // Data: monthly points from Jan to Jun 2024; window ends at the newest point.
        val dataStart = millisOf(2024, 1, 15)
        val dataEnd = millisOf(2024, 6, 15)
        var window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart, dataEnd, utc,
        )!!
        assertEquals(dataEnd, window.endMillis)
        assertTrue(ChartWindowMath.canStepBack(window, dataStart))
        assertFalse(ChartWindowMath.canStepForward(window, dataEnd))

        // One step back: the new end is the old start (consecutive windows tile exactly).
        window = ChartWindowMath.stepBack(window, ChartDateRange.ONE_MONTH, dataStart, dataEnd, utc)!!
        assertEquals(millisOf(2024, 5, 15, hour = 0), window.endMillis)
        assertEquals(millisOf(2024, 4, 15, hour = 0), window.startMillis)

        // Stepping forward returns to the newest window (clamped at the data end).
        val forward = ChartWindowMath.stepForward(window, ChartDateRange.ONE_MONTH, dataStart, dataEnd, utc)!!
        assertEquals(dataEnd, forward.endMillis)
    }

    @Test
    fun steppingPastTheDataBoundsIsImpossible() {
        val dataStart = millisOf(2024, 5, 1)
        val dataEnd = millisOf(2024, 5, 20)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.ONE_MONTH, null, dataStart, dataEnd, utc,
        )!!
        assertFalse(ChartWindowMath.canStepBack(window, dataStart))
        assertFalse(ChartWindowMath.canStepForward(window, dataEnd))
    }

    @Test
    fun noDataYieldsNoWindow() {
        assertNull(
            ChartWindowMath.computeWindow(ChartDateRange.ONE_MONTH, null, 100L, 50L, utc),
        )
    }

    @Test
    fun threeMonthWindowSpansThreeCalendarMonths() {
        val end = millisOf(2024, 5, 31)
        val window = ChartWindowMath.computeWindow(
            ChartDateRange.THREE_MONTHS, null, dataStart = 0L, dataEnd = end, timeZone = utc,
        )
        assertEquals(millisOf(2024, 2, 29, hour = 0), window!!.startMillis) // leap February
    }
}