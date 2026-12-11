package com.liftlog.app.ui.components.charts

import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.domain.analytics.DateRangeFilter
import java.util.TimeZone

/**
 * The visible x window of a progress chart, in epoch millis (the chart's x values).
 * [startMillis] is inclusive (a calendar-boundary local midnight), [endMillis] inclusive.
 */
data class ChartWindow(val startMillis: Long, val endMillis: Long) {

    val spanMillis: Long get() = endMillis - startMillis
}

/**
 * Pure window math for scrolling through chart history.
 *
 * When the range chip is not ALL, the chart shows ONE window of that calendar length with the
 * newest data at the right edge; the user scrolls/stepped to earlier (or later) windows. The
 * window end is an anchor the caller owns ([windowEnd]); null means "pinned to the newest
 * data". WINDOWS ARE CALENDAR-BASED: the start is [DateRangeFilter.windowStartMillis] of the
 * anchor (the same calendar-month logic and end-of-month clamping as the range filters — DST
 * and 28/29/30/31-day months included). ALL is the full data span and never windows.
 */
object ChartWindowMath {

    /**
     * The visible window for [range]: ALL → the full data span; otherwise a window of the
     * range's calendar length ending at [windowEnd] (clamped into the data bounds, defaulting
     * to the newest point). Null only when there is no data to bound.
     */
    fun computeWindow(
        range: ChartDateRange,
        windowEnd: Long?,
        dataStart: Long,
        dataEnd: Long,
        timeZone: TimeZone,
    ): ChartWindow? {
        if (dataEnd < dataStart) return null
        if (range == ChartDateRange.ALL) return ChartWindow(dataStart, dataEnd)
        val end = (windowEnd ?: dataEnd).toLong().coerceIn(dataStart, dataEnd)
        val start = DateRangeFilter.windowStartMillis(range, end, timeZone) ?: dataStart
        return ChartWindow(start, end)
    }

    /** True when earlier data exists beyond the window's left edge. */
    fun canStepBack(window: ChartWindow, dataStart: Long): Boolean = window.startMillis > dataStart

    /** True when newer data exists beyond the window's right edge. */
    fun canStepForward(window: ChartWindow, dataEnd: Long): Boolean = window.endMillis < dataEnd

    /**
     * Moves the window one window-length earlier: the new end is the old start, so consecutive
     * windows tile the timeline without gaps.
     */
    fun stepBack(
        window: ChartWindow,
        range: ChartDateRange,
        dataStart: Long,
        dataEnd: Long,
        timeZone: TimeZone,
    ): ChartWindow? = computeWindow(range, window.startMillis, dataStart, dataEnd, timeZone)

    /**
     * Moves the window one window-length later, clamped to the newest data. A step that would
     * land within one window-length of the newest point snaps to it, so the last step always
     * re-lands exactly on the newest data.
     */
    fun stepForward(
        window: ChartWindow,
        range: ChartDateRange,
        dataStart: Long,
        dataEnd: Long,
        timeZone: TimeZone,
    ): ChartWindow? {
        val stepped = window.endMillis + window.spanMillis
        val newEnd = if (dataEnd - stepped < window.spanMillis) dataEnd else stepped
        return computeWindow(range, newEnd, dataStart, dataEnd, timeZone)
    }

    /** The points whose x value falls inside the window (both edges inclusive). */
    fun <T> pointsInWindow(points: List<T>, window: ChartWindow, xOf: (T) -> Long): List<T> =
        points.filter { xOf(it) in window.startMillis..window.endMillis }
}