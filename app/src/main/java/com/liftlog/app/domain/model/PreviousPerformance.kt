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
    /** Per-set history summaries in the selected display unit, e.g. "6 reps · 70 kg · target 6–8"
     *  or "45 s · target 30–45" for duration sets. Sets with no value at all are skipped. */
    fun setSummaries(unit: WeightUnit = WeightUnit.KG): List<String> =
        sets.mapNotNull { it.historySummary(unit) }
}

/**
 * Compact, unit-explicit rendering of one historical set for the history line
 * (tabular numerals are applied by the UI). Returns null when the set carries no
 * displayable value at all. [unit] is the display preference (Task 6, KI-8); the stored
 * kilograms are converted for display only through the shared formatting implementation.
 *
 * Task 7: the record is rendered by its STORED CHANNEL — a duration set shows seconds and its
 * duration target, never a rep count; a reps-and-duration set shows both channels that are
 * populated. Channels are never mixed into one reading.
 */
internal fun SetEntry.historySummary(unit: WeightUnit = WeightUnit.KG): String? {
    val weight = weightKg?.let { formatWeight(it, unit) }
    val duration = actualDurationSeconds?.let { formatSeconds(it) }
    val reps = actualReps?.toString()
    if (weight == null && reps == null && duration == null) return null
    return buildString {
        if (duration != null) {
            // Duration channel first; a co-recorded rep count stays visible (REPS_AND_DURATION).
            if (reps != null) {
                append(reps)
                append(" reps · ")
            }
            append(duration)
        } else {
            append(reps ?: "–")
            append(" reps")
        }
        if (weight != null) append(" · $weight")
        val min = targetRepMin
        val max = targetRepMax
        if (min != null && max != null) append(" · target $min–$max")
        val durMin = targetDurationMinSeconds
        val durMax = targetDurationMaxSeconds
        if (durMin != null && durMax != null) append(" · target ${formatSeconds(durMin)}–${formatSeconds(durMax)}")
        if (isWarmup) append(" · warm-up")
    }
}

/**
 * Seconds rendered compactly: "38 s" below a minute, "1:05" at or above it (m:ss) —
 * display formatting only; the stored and entered canonical value is always plain seconds
 * (Task 7, plan §24A.6).
 */
internal fun formatSeconds(seconds: Int): String =
    if (seconds < 60) {
        "$seconds s"
    } else {
        val minutes = seconds / 60
        val rest = seconds % 60
        "$minutes:${rest.toString().padStart(2, '0')}"
    }