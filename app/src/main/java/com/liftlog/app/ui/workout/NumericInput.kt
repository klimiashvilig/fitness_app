package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.canonicalWeightValue
import com.liftlog.app.domain.model.formatWeightInputValue
import com.liftlog.app.domain.model.weightUnitLabel

/**
 * Parsing for the active-workout numeric entry fields (Task 4 §5.4/§5.6).
 *
 * The rule that matters for data integrity: a value is only written when it parses to a valid
 * number or is deliberately empty. A partially typed or malformed buffer must never replace the
 * last valid stored value, so parsing is tri-state rather than a nullable `toDoubleOrNull`.
 * Pure Kotlin → JVM-unit-testable (ARCHITECTURE.md §16.1).
 */
/**
 * Weight field result (display-unit value; separate types keep each `when` exhaustive and
 * typed). The value is in the user's selected display unit ([WeightUnit]) — Task 6 — and is
 * converted to canonical kilograms only when it is persisted ([canonicalWeightValue]).
 */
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

/**
 * Duration field result (Task 7). Entry is always PLAIN INTEGER SECONDS — the canonical
 * stored value is never ambiguous; `m:ss` is display formatting only (plan §24A.6).
 * Valid values are inside the 1..86 400 s engineering band ([MIN_DURATION_SECONDS]..
 * [MAX_DURATION_SECONDS]) — 0 and absurd values are rejected at the write boundary.
 */
internal sealed interface DurationParse {
    data class Valid(val value: Int) : DurationParse

    /** The field was cleared on purpose — the stored duration becomes null. */
    data object Empty : DurationParse

    /** Unparseable or out of band so far; the stored value stays untouched. */
    data class Invalid(val message: String) : DurationParse
}

/** Duration target-range bounds live in the same 1..86 400 s band as actual durations. */
internal const val MIN_DURATION_SECONDS = 1
internal const val MAX_DURATION_SECONDS = 86_400

/** Duration stepper increment (plan §24A.6 proposes ±5 s; D-T7-3: no stopwatch). */
internal const val DURATION_STEP = 5

/**
 * Duration (seconds) field: whole numbers within the sanity band. Empty is valid (commits
 * null); anything else that does not parse to a whole number inside the band blocks the
 * write exactly like the other numeric fields (Task 7, plan §24A.5).
 */
internal fun parseDurationText(text: String): DurationParse {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return DurationParse.Empty
    val value = trimmed.toIntOrNull()
        ?: return DurationParse.Invalid("Duration must be a whole number of seconds")
    if (value !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) {
        return DurationParse.Invalid(
            "Duration must be within $MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS seconds",
        )
    }
    return DurationParse.Valid(value)
}

/**
 * Weight field in the user's display unit (Task 6, KI-8): decimals allowed, non-negative
 * (§5.1). [WeightParse.Valid.value] is a DISPLAY-unit value; persistence converts it with
 * [canonicalWeightValue]. Validation messages carry the selected unit's label.
 */
internal fun parseWeightText(text: String, unit: WeightUnit = WeightUnit.KG): WeightParse {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return WeightParse.Empty
    val value = trimmed.toDoubleOrNull()
        ?: return WeightParse.Invalid(
            if (unit == WeightUnit.LB) {
                "Weight must be a number, e.g. 155 or 160.5"
            } else {
                "Weight must be a number, e.g. 70 or 72.5"
            },
        )
    if (value.isNaN() || value.isInfinite() || value < 0) {
        return WeightParse.Invalid("Weight must be 0 ${weightUnitLabel(unit)} or more")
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

/**
 * Stepper base value in the DISPLAY unit: the stored value converted for display when
 * present, otherwise the entered (display-unit) text.
 */
internal fun stepperBase(storedKg: Double?, text: String, unit: WeightUnit): Double? {
    if (storedKg != null) return com.liftlog.app.domain.model.displayWeightValue(storedKg, unit)
    val parsed = parseWeightText(text, unit)
    return if (parsed is WeightParse.Valid) parsed.value else null
}

/** Weight step in the selected display unit: 2.5 kg / 5 lb (smallest common plate increment). */
internal fun weightStep(unit: WeightUnit): Double =
    if (unit == WeightUnit.LB) WEIGHT_STEP_LB else WEIGHT_STEP_KG

/** Weight step increment in kilograms (2.5 kg — the smallest common plate increment). */
internal const val WEIGHT_STEP_KG = 2.5

/** Weight step increment in pounds (Task 6: the display-unit analogue of the 2.5 kg step). */
internal const val WEIGHT_STEP_LB = 5.0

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
 * Stored kilogram value rendered for an input field in the selected display unit: converted,
 * no trailing ".0", no unit suffix, and no extra rounding beyond the established two-decimal
 * input precision (stored values stay unrounded — ARCHITECTURE.md §5.1). Delegates to the one
 * shared formatting implementation ([formatWeightInputValue]) — no ad hoc conversions here.
 */
internal fun formatWeightForInput(kg: Double?, unit: WeightUnit = WeightUnit.KG): String =
    kg?.let { formatWeightInputValue(it, unit) }.orEmpty()