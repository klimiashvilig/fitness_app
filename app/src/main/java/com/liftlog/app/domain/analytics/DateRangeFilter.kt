package com.liftlog.app.domain.analytics

import java.util.Calendar
import java.util.TimeZone

/**
 * The exercise-chart and bodyweight-chart time filters (plan §8/§24: 1M, 3M, 6M, 1Y, ALL).
 *
 * Filters operate on the stored UTC-millisecond timestamps (`workout_sessions.started_at` for
 * exercise charts, `bodyweight_measurements.measured_at` for the bodyweight chart) and use
 * **correct calendar boundaries — never fixed-day approximations** ("1M" is one calendar month,
 * not 30 days). [windowStartMillis] is the local midnight of the reference instant minus N
 * calendar months, so the whole boundary day is included; `Calendar.add(MONTH, …)` performs the
 * month arithmetic with the platform's documented end-of-month clamping (Jan 31 − 1 month =
 * Dec 31; Mar 31 − 1 month = Feb 28/29).
 *
 * A **single reference instant** is passed in for each query/recalculation (the VM captures it
 * when a filter or recalculation starts), so chart boundaries never drift mid-aggregation.
 */
enum class ChartDateRange(val label: String) {
    ONE_MONTH("1M"),
    THREE_MONTHS("3M"),
    SIX_MONTHS("6M"),
    ONE_YEAR("1Y"),
    ALL("ALL"),
}

object DateRangeFilter {

    /**
     * The window start (local-midnight millis of the calendar boundary) for [range] relative to
     * [referenceMillis] in [timeZone]; null for [ChartDateRange.ALL] (no lower bound).
     */
    fun windowStartMillis(
        range: ChartDateRange,
        referenceMillis: Long,
        timeZone: TimeZone,
    ): Long? = when (range) {
        ChartDateRange.ALL -> null
        ChartDateRange.ONE_MONTH -> calendarMonthsBefore(referenceMillis, 1, timeZone)
        ChartDateRange.THREE_MONTHS -> calendarMonthsBefore(referenceMillis, 3, timeZone)
        ChartDateRange.SIX_MONTHS -> calendarMonthsBefore(referenceMillis, 6, timeZone)
        ChartDateRange.ONE_YEAR -> calendarMonthsBefore(referenceMillis, 12, timeZone)
    }

    /** Keeps only rows whose timestamp is within [range] (inclusive lower bound). */
    fun <T> filter(
        rows: List<T>,
        range: ChartDateRange,
        referenceMillis: Long,
        timeZone: TimeZone,
        startedAt: (T) -> Long,
    ): List<T> {
        val start = windowStartMillis(range, referenceMillis, timeZone) ?: return rows
        return rows.filter { startedAt(it) >= start }
    }

    /** Local midnight of (`referenceMillis` − N calendar months) in [timeZone]. */
    private fun calendarMonthsBefore(
        referenceMillis: Long,
        months: Int,
        timeZone: TimeZone,
    ): Long = Calendar.getInstance(timeZone).apply {
        timeInMillis = referenceMillis
        add(Calendar.MONTH, -months)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
