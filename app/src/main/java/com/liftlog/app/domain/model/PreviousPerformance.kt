package com.liftlog.app.domain.model

/**
 * The most recent **completed** performance of one exercise, used as the in-workout history
 * reference and as the source of the opt-in prefill (plan §7.3, Task 4).
 *
 * Selection rule (ARCHITECTURE.md §7.2 + plan §7.3): the newest session that
 * (a) is completed (`completed_at` NOT NULL), (b) is not the session currently being logged,
 * and (c) contains [exerciseId]. In-progress sessions never contribute history — an unfinished
 * workout must not masquerade as a previous performance.
 *
 * [sets] are that exercise's sets from [sessionId], in stored order. Their values are history,
 * never an assertion about the current session: prefill copies weight/target as *suggestions*
 * and never copies a completion flag (Task 4 prefill semantics).
 */
data class PreviousPerformance(
    val sessionId: String,
    val sessionName: String,
    val startedAt: Long,
    val completedAt: Long,
    val exerciseId: String,
    val sets: List<SetEntry>,
) {
    /** Per-set history summaries, e.g. "6 reps · 70 kg · target 6–8". Sets with no value at all are skipped. */
    fun setSummaries(): List<String> = sets.mapNotNull { it.historySummary() }
}

/**
 * Compact, unit-explicit rendering of one historical set for the history line
 * (tabular numerals are applied by the UI). Returns null when the set carries no
 * displayable value at all.
 */
internal fun SetEntry.historySummary(): String? {
    val weight = weightKg?.let { formatKg(it) }
    val reps = actualReps?.toString()
    if (weight == null && reps == null) return null
    return buildString {
        append(reps ?: "–")
        append(" reps")
        if (weight != null) append(" · $weight")
        val min = targetRepMin
        val max = targetRepMax
        if (min != null && max != null) append(" · target $min–$max")
        if (isWarmup) append(" · warm-up")
    }
}

/** Canonical-kg display rounding (one decimal, trailing ".0" dropped) — display only (§5.1). */
internal fun formatKg(kg: Double): String {
    val rounded = Math.round(kg * 10) / 10.0
    return if (rounded % 1.0 == 0.0) "${rounded.toInt()} kg" else "$rounded kg"
}