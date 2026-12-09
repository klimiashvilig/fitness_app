package com.liftlog.app.ui.bodyweight

import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.canonicalWeightValue
import com.liftlog.app.domain.model.formatWeightInputValue
import com.liftlog.app.domain.model.weightUnitLabel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Bodyweight entry parsing and local-time conversion (Task 5, `LIFTLOG_TASK5_PROMPT.md` §4).
 *
 * Storage stays canonical: UTC epoch milliseconds + kilograms (ARCHITECTURE.md §5.1). The
 * date/time fields use strict, unambiguous patterns — `yyyy-MM-dd` and `HH:mm` (24-hour) —
 * so parsing never depends on locale ambiguity, and the stored instant is only ever produced
 * from the local date/time the user actually sees and edits.
 *
 * Pure Kotlin (`java.util` APIs available at minSdk 24 — `java.time` would require API 26
 * or desugaring) → JVM-unit-testable (ARCHITECTURE.md §16.1).
 *
 * **Daylight-saving resolution (documented behavior, verified by unit tests):** the chosen
 * local date/time is converted with the standard `java.util.Calendar` semantics:
 * - a local time that does not exist (spring-forward **gap**, e.g. 02:30 on the switch day)
 *   resolves to the instant the clock jumps **to** — shifted forward by the gap (02:30 →
 *   03:30);
 * - a local time that occurs twice (fall-back **overlap**, e.g. 01:30) resolves to the
 *   **second** (standard-time) occurrence.
 * A user-selected timestamp is never replaced by the current time; invalid calendar dates
 * (e.g. February 30) are rejected instead of silently rolling over.
 */

/**
 * Bodyweight weight field result. [Valid.value] is the CANONICAL kilogram value (Task 6: the
 * field is edited in the user's display unit and converted here before persistence; storage
 * stays kilograms, unrounded — ARCHITECTURE.md §5.1).
 */
internal sealed interface BodyweightWeightParse {
    data class Valid(val value: Double) : BodyweightWeightParse

    /** The field was cleared on purpose — the value stays unset (add is blocked until filled). */
    data object Empty : BodyweightWeightParse

    /** Unparseable or not a positive finite number; nothing is written. */
    data class Invalid(val message: String) : BodyweightWeightParse
}

/**
 * Bodyweight weight: a **positive, finite** number in the selected display unit — zero,
 * negative, NaN, and infinity are rejected with an actionable, unit-labelled message (Task 5
 * validation boundary; the repository enforces the same rule independently on canonical kg).
 * A valid parse is converted to canonical kilograms before it leaves this boundary.
 */
internal fun parseBodyweightWeightText(
    text: String,
    unit: WeightUnit = WeightUnit.KG,
): BodyweightWeightParse {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return BodyweightWeightParse.Empty
    val value = trimmed.toDoubleOrNull()
    if (value == null || !value.isFinite()) {
        return BodyweightWeightParse.Invalid(
            if (unit == WeightUnit.LB) {
                "Weight must be a number, e.g. 180 or 181.5"
            } else {
                "Weight must be a number, e.g. 82.5"
            },
        )
    }
    if (value <= 0.0) {
        return BodyweightWeightParse.Invalid(
            "Weight must be greater than 0 ${weightUnitLabel(unit)}",
        )
    }
    return BodyweightWeightParse.Valid(canonicalWeightValue(value, unit))
}

private const val DATE_PATTERN = "yyyy-MM-dd"
private const val TIME_PATTERN = "HH:mm"
private val DATE_REGEX = Regex("\\d{4}-\\d{2}-\\d{2}")
private val TIME_REGEX = Regex("\\d{2}:\\d{2}")

/** Local `yyyy-MM-dd` for [epochMillis] — the editable date field's prefill format. */
internal fun formatLocalDateText(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String =
    SimpleDateFormat(DATE_PATTERN, Locale.ROOT).apply { this.timeZone = timeZone }
        .format(Date(epochMillis))

/** Local `HH:mm` (24-hour) for [epochMillis] — the editable time field's prefill format. */
internal fun formatLocalTimeText(epochMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): String =
    SimpleDateFormat(TIME_PATTERN, Locale.ROOT).apply { this.timeZone = timeZone }
        .format(Date(epochMillis))

/**
 * Converts an edited local date/time (`yyyy-MM-dd` + `HH:mm`) back to a UTC-millisecond
 * instant in [timeZone]. Returns null when the input is malformed, out of range, or not a
 * real calendar date (a February 30 is rejected, never rolled over). DST gaps/overlaps
 * resolve as documented on this file — the returned instant always exists.
 */
internal fun localDateTimeToUtcMillis(
    dateText: String,
    timeText: String,
    timeZone: TimeZone = TimeZone.getDefault(),
): Long? {
    val trimmedDate = dateText.trim()
    val trimmedTime = timeText.trim()
    if (!trimmedDate.matches(DATE_REGEX) || !trimmedTime.matches(TIME_REGEX)) return null
    val hour = trimmedTime.substring(0, 2).toInt()
    val minute = trimmedTime.substring(3, 5).toInt()
    if (hour > 23 || minute > 59) return null

    val calendar = Calendar.getInstance(timeZone).apply {
        clear() // zeroes every field, including MILLISECOND
        set(
            trimmedDate.substring(0, 4).toInt(),
            trimmedDate.substring(5, 7).toInt() - 1,
            trimmedDate.substring(8, 10).toInt(),
            hour,
            minute,
            0,
        )
    }
    val resultMillis = calendar.timeInMillis
    // Guard against lenient calendar rollover (Feb 30 → Mar 2): the calendar date of the
    // resulting instant must be exactly the entered one.
    val dateRoundTrip = SimpleDateFormat(DATE_PATTERN, Locale.ROOT)
        .apply { this.timeZone = timeZone }
        .format(Date(resultMillis))
    if (dateRoundTrip != trimmedDate) return null
    return resultMillis
}

/**
 * Stored kilogram value rendered for the weight field in the selected display unit: converted,
 * no trailing ".0", no unit suffix (stored values stay unrounded — ARCHITECTURE.md §5.1).
 */
internal fun formatBodyweightForInput(kg: Double, unit: WeightUnit = WeightUnit.KG): String =
    formatWeightInputValue(kg, unit)