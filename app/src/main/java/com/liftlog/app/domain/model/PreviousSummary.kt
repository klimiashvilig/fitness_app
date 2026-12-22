package com.liftlog.app.domain.model

/**
 * The compact one-line summary of a previous performance for the in-workout "Previous"
 * reference: "4 sets · 200 lb · 5 reps".
 *
 * The sets summarized are the WORKING sets — warm-up sets are left out of the count and the
 * ranges (a warm-up-only session falls back to all of its sets, so the line is never emptier
 * than the data allows). Sets with no displayable value at all are skipped, exactly like the
 * per-set [SetEntry.historySummary] does.
 *
 * Ranges use an en dash and appear only where the summarized sets disagree: weight becomes
 * "180–200 lb" (the unit appears exactly once, mirroring [formatWeight]'s rounding policy —
 * one decimal, trailing ".0" dropped) and reps "5–7 reps". Duration sets render through the
 * shared [formatSeconds]; the part order is sets · weight · reps · duration, and a part with
 * no data at all is omitted. Pure and JVM-testable; the UI only places the returned line.
 */
fun previousSummary(sets: List<SetEntry>, unit: WeightUnit = WeightUnit.KG): String? {
    val working = sets.filterNot { it.isWarmup }.ifEmpty { sets }
    val displayable = working.filter {
        it.weightKg != null || it.actualReps != null || it.actualDurationSeconds != null
    }
    if (displayable.isEmpty()) return null

    val count = displayable.size
    val parts = mutableListOf("$count set" + if (count == 1) "" else "s")

    val weights = displayable.mapNotNull { it.weightKg }.distinct()
    if (weights.isNotEmpty()) {
        val min = weights.min()
        val max = weights.max()
        val label = weightUnitLabel(unit)
        parts += if (min == max) {
            "${formatDisplayWeight(min, unit)} $label"
        } else {
            "${formatDisplayWeight(min, unit)}–${formatDisplayWeight(max, unit)} $label"
        }
    }

    val reps = displayable.mapNotNull { it.actualReps }.distinct()
    if (reps.isNotEmpty()) {
        parts += if (reps.size == 1) "${reps.first()} reps" else "${reps.min()}–${reps.max()} reps"
    }

    val durations = displayable.mapNotNull { it.actualDurationSeconds }.distinct()
    if (durations.isNotEmpty()) {
        parts += if (durations.size == 1) {
            formatSeconds(durations.first())
        } else {
            "${formatSeconds(durations.min())}–${formatSeconds(durations.max())}"
        }
    }

    return parts.joinToString(" · ")
}

/**
 * [formatWeight]'s numeric policy without the unit: convert to the display unit, round to one
 * decimal, drop a trailing ".0". The unit is appended once around the whole range by the
 * caller — "180–200 lb", never "180 lb–200 lb".
 */
private fun formatDisplayWeight(kg: Double, unit: WeightUnit): String {
    val rounded = Math.round(displayWeightValue(kg, unit) * 10) / 10.0
    return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
}