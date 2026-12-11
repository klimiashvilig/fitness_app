package com.liftlog.app.ui.bodyweight

import java.util.Calendar
import java.util.TimeZone

/**
 * Pure helpers for the bodyweight sheet's year/month/day dropdowns. The stored format is
 * unchanged (UTC instant + the validated `yyyy-MM-dd` string path), so the new overload of
 * [localDateTimeToUtcMillis] builds that same string from the dropdown selections and
 * DELEGATES — DST gap/overlap resolution and invalid-date rejection stay byte-identical to the
 * typed-field behavior.
 */

/** Number of days in the given month (month is 1..12; leap years: divisible by 4, not 100, unless 400). */
internal fun daysInMonth(year: Int, month: Int): Int = when (month) {
    1, 3, 5, 7, 8, 10, 12 -> 31
    4, 6, 9, 11 -> 30
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    else -> throw IllegalArgumentException("Month must be 1..12 (was $month)")
}

/** Clamps [day] into the valid range of [year]/[month] (e.g. Mar 31 → Feb 28, or 29 in a leap year). */
internal fun clampDay(year: Int, month: Int, day: Int): Int =
    day.coerceIn(1, daysInMonth(year, month))

/**
 * Year options for the dropdown: [currentYear] down to currentYear−20 descending, PLUS
 * [selectedYear] when it lies outside that span — editing an old record must still show its
 * year. No duplicates.
 */
internal fun yearOptions(currentYear: Int, selectedYear: Int?): List<Int> {
    val span = currentYear downTo currentYear - 20
    val options = span.toMutableList()
    if (selectedYear != null && selectedYear !in span) {
        // Outside the 21-year span: keep the list ordered (above the span, or after it).
        val insertAt = if (selectedYear > currentYear) 0 else options.size
        options.add(insertAt, selectedYear)
    }
    return options
}

/** The local calendar year/month/day of an instant — the dropdowns' prefill source. */
internal fun localDateParts(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Triple<Int, Int, Int> {
    val calendar = Calendar.getInstance(timeZone).apply { timeInMillis = epochMillis }
    return Triple(
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH) + 1,
        calendar.get(Calendar.DAY_OF_MONTH),
    )
}

/**
 * Builds the validated `yyyy-MM-dd` string from dropdown selections and delegates to the
 * existing string-based conversion — a dropdown-built date can never be invalid, so this only
 * ever fails when the TIME text is malformed. DST semantics are exactly those documented on
 * the delegated function.
 */
internal fun localDateTimeToUtcMillis(
    year: Int,
    month: Int,
    day: Int,
    timeText: String,
    timeZone: TimeZone = TimeZone.getDefault(),
): Long? {
    if (month !in 1..12 || day !in 1..daysInMonth(year, month) || year !in 1..9999) return null
    val dateText = String.format(
        java.util.Locale.ROOT,
        "%04d-%02d-%02d",
        year,
        month,
        day,
    )
    return localDateTimeToUtcMillis(dateText, timeText, timeZone)
}