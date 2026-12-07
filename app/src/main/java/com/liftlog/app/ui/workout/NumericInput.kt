package com.liftlog.app.ui.workout

import kotlin.math.abs

/**
 * Parsing for the active-workout numeric entry fields (Task 4 §5.4/§5.6).
 *
 * The rule that matters for data integrity: a value is only written when it parses to a valid
 * number or is deliberately empty. A partially typed or malformed buffer must never replace the
 * last valid stored value, so parsing is tri-state rather than a nullable `toDoubleOrNull`.
 * Pure Kotlin → JVM-unit-testable (ARCHITECTURE.md §16.1).
 */
/** Weight field result (canonical kg). Separate types keep each `when` exhaustive and typed. */
internal sealed interface WeightParse {
    data class Valid(val value: Double) : WeightParse

    /** The field was cleared on purpose — the stored weight becomes null. */
    data object Empty : WeightParse

    /** Unparseable so far; the stored weight stays untouched. */
    data class Invalid(val message: String) : WeightParse
}

/** Whole-number field result (reps, target reps, RIR). */
internal sealed interface IntParse {
    data class Valid(val value: Int) : IntParse

    /** The field was cleared on purpose — the stored value becomes null. */
    data object Empty : IntParse

    /** Unparseable so far; the stored value stays untouched. */
    data class Invalid(val message: String) : IntParse
}

/** Weight (canonical kg): decimals allowed, non-negative (§5.1). */
internal fun parseWeightText(text: String): WeightParse {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return WeightParse.Empty
    val value = trimmed.toDoubleOrNull()
        ?: return WeightParse.Invalid("Weight must be a number, e.g. 70 or 72.5")
    if (value.isNaN() || value.isInfinite() || value < 0) {
        return WeightParse.Invalid("Weight must be 0 kg or more")
    }
    return WeightParse.Valid(value)
}

/** Reps / target reps / RIR: non-negative whole numbers. */
internal fun parseIntText(text: String, label: String): IntParse {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return IntParse.Empty
    val value = trimmed.toIntOrNull()
        ?: return IntParse.Invalid("$label must be a whole number")
    if (value < 0) return IntParse.Invalid("$label must be 0 or more")
    return IntParse.Valid(value)
}

/** Stepper base value: the stored value when present, otherwise the entered one. */
internal fun stepperBase(stored: Double?, text: String): Double? {
    if (stored != null) return stored
    val parsed = parseWeightText(text)
    return if (parsed is WeightParse.Valid) parsed.value else null
}

/** Weight step increment in kilograms (2.5 kg — the smallest common plate increment). */
internal const val WEIGHT_STEP_KG = 2.5

/** Reps step increment. */
internal const val REPS_STEP = 1

/** RIR ceiling shared by the commit path and the finish/exit validation gate (plan §7.2). */
internal const val MAX_RIR = 10

/**
 * Human-readable duration from milliseconds: "45 s", "42 min", or "1 h 05 min". Null input (an
 * unfinished session, or invalid stored timestamps) renders as a dash rather than a negative
 * duration (Task 4 §5.7).
 */
internal fun formatDuration(millis: Long?): String {
    if (millis == null || millis < 0) return "—"
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> "$hours h ${minutes.toString().padStart(2, '0')} min"
        minutes > 0 -> "$minutes min"
        else -> "$seconds s"
    }
}

/**
 * Stored kilogram value rendered for an input field: no trailing ".0", no unit suffix, and no
 * extra rounding beyond one decimal (stored values stay unrounded — ARCHITECTURE.md §5.1).
 */
internal fun formatWeightForInput(kg: Double?): String {
    if (kg == null) return ""
    val rounded = Math.round(kg * 100) / 100.0
    return if (abs(rounded - Math.round(rounded)) < 1e-9) {
        Math.round(rounded).toString()
    } else {
        rounded.toString()
    }
}