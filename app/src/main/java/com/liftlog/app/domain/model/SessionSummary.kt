package com.liftlog.app.domain.model

/**
 * Completed/incomplete set counts for a session (plan §7.4 summary). Pure Kotlin so the
 * counting rules are JVM-unit-testable without Android (ARCHITECTURE.md §16.1).
 *
 * Incomplete sets stay incomplete: the summary reports them as incomplete and never claims
 * they were logged (Task 4 completion rules).
 */
data class SetCounts(
    val total: Int,
    val completed: Int,
    val incomplete: Int,
) {
    companion object {
        fun of(sets: List<SetEntry>): SetCounts = SetCounts(
            total = sets.size,
            completed = sets.count { it.isCompleted },
            incomplete = sets.count { !it.isCompleted },
        )
    }
}

/**
 * The post-workout summary shown after finishing (plan §7.4): session identity, duration,
 * exercise count, and completed vs incomplete set counts.
 *
 * Duration is derived from the stored UTC-millisecond timestamps only — never from wall-clock
 * drift or in-memory state. When the session is not completed, or the stored timestamps are
 * invalid (completed_at earlier than started_at), [durationMillis] is null and the UI shows a
 * dash instead of a negative duration (repository validation normally prevents the latter).
 */
data class WorkoutSummary(
    val sessionName: String,
    val startedAt: Long,
    val completedAt: Long?,
    val durationMillis: Long?,
    val exerciseCount: Int,
    val setCounts: SetCounts,
) {
    companion object {
        fun of(
            session: WorkoutSession,
            exercises: List<SessionExercise>,
            sets: List<SetEntry>,
        ): WorkoutSummary = WorkoutSummary(
            sessionName = session.sessionName,
            startedAt = session.startedAt,
            completedAt = session.completedAt,
            durationMillis = sessionDurationMillis(session.startedAt, session.completedAt),
            exerciseCount = exercises.size,
            setCounts = SetCounts.of(sets),
        )
    }
}

/**
 * Elapsed session duration in milliseconds, or null when the session is unfinished or the
 * stored timestamps would produce a negative duration (Task 4: never display a negative
 * duration). Repository validation rejects completed_at < started_at at the write boundary;
 * this is the display-side guard for legacy/odd rows.
 */
fun sessionDurationMillis(startedAt: Long, completedAt: Long?): Long? {
    if (completedAt == null) return null
    val duration = completedAt - startedAt
    return if (duration >= 0) duration else null
}

/** Resolves a set's target rep range: manual/session value wins, then the exercise default. */
fun resolveTargetRepRange(
    overrideMin: Int?,
    overrideMax: Int?,
    exerciseDefaultMin: Int?,
    exerciseDefaultMax: Int?,
): Pair<Int?, Int?> {
    if (overrideMin != null || overrideMax != null) {
        return overrideMin to overrideMax
    }
    return exerciseDefaultMin to exerciseDefaultMax
}

/**
 * Resolves a set's target DURATION range with the same precedence (manual/session value wins,
 * then the exercise default) — Task 7 (plan §24A.3): the rep-range rule extended verbatim to
 * seconds; target resolution never mixes channels.
 */
fun resolveTargetDurationRange(
    overrideMin: Int?,
    overrideMax: Int?,
    exerciseDefaultMin: Int?,
    exerciseDefaultMax: Int?,
): Pair<Int?, Int?> {
    if (overrideMin != null || overrideMax != null) {
        return overrideMin to overrideMax
    }
    return exerciseDefaultMin to exerciseDefaultMax
}