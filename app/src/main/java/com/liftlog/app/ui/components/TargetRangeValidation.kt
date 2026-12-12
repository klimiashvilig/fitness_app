package com.liftlog.app.ui.components

import com.liftlog.app.ui.workout.MAX_DURATION_SECONDS
import com.liftlog.app.ui.workout.MIN_DURATION_SECONDS

/**
 * Validation shared by every target-range control (the routine-slot defaults sheet and the
 * add-exercise setup sheet). Each function returns null when the input is valid, otherwise
 * the inline error message; rules mirror the repository validation boundary: a range is
 * all-or-nothing with min <= max, durations stay inside the engineering band.
 */

/** Set-count field: a whole number >= 1. */
fun validateSetCountText(text: String): String? {
    val value = text.trim().toIntOrNull()
    return when {
        text.isBlank() -> "Enter a set count"
        value == null -> "Numbers only"
        value < 1 -> "At least 1 set"
        else -> null
    }
}

/** Rep range (typed): both bounds or neither, whole numbers >= 0, min <= max. */
fun validateRepRangeText(minText: String, maxText: String): String? {
    val minValue = minText.trim().toIntOrNull()
    val maxValue = maxText.trim().toIntOrNull()
    return when {
        minText.isBlank() && maxText.isBlank() -> null // Unspecified target range
        minText.isBlank() || maxText.isBlank() -> "Enter both bounds or leave both empty"
        minValue == null || maxValue == null -> "Numbers only"
        minValue < 0 || maxValue < 0 -> "Reps must be 0 or more"
        minValue > maxValue -> "Minimum must not exceed maximum"
        else -> null
    }
}

/** Duration range in seconds (typed): both bounds or neither, inside the band, min <= max. */
fun validateDurationRangeText(minText: String, maxText: String): String? {
    val minValue = minText.trim().toIntOrNull()
    val maxValue = maxText.trim().toIntOrNull()
    return when {
        minText.isBlank() && maxText.isBlank() -> null // Unspecified
        minText.isBlank() || maxText.isBlank() -> "Enter both bounds or leave both empty"
        minValue == null || maxValue == null -> "Whole seconds only"
        minValue !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS ||
            maxValue !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS ->
            "Duration must be within $MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS seconds"
        minValue > maxValue -> "Minimum must not exceed maximum"
        else -> null
    }
}