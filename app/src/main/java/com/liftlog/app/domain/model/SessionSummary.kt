package com.liftlog.app.domain.model

/**
 * Working-set counts for a session summary. Only WORKING sets are counted — warm-up sets
 * are reported separately and never counted as completed, failed, or not-logged. Each
 * working set's [completed]/[failed]/[notLogged] classification comes from the derived
 * [setOutcome] rule under its session exercise's snapshot; a failed set still counts as
 * performed (analytics keep using `is_completed`).
 */
data class SetCounts(
    val total: Int,
    val completed: Int,
    val failed: Int,
    val notLogged: Int,
    /** Warm-up sets — excluded from every working-set count above. */
    val warmUp: Int,
) {
    companion object {
        /**
         * Counts the sets by outcome. [exercisesById] maps session-exercise ids to their
         * frozen configuration snapshots; a set whose snapshot is missing (defensive — the
         * foreign key makes this impossible in stored data) counts as not logged.
         */
        fun of(sets: List<SetEntry>, exercisesById: Map<String, SessionExercise>): SetCounts {
            val working = sets.filterNot { it.isWarmup }
            var completed = 0
            var failed = 0
            var notLogged = 0
            working.forEach { set ->
                val snapshot = exercisesById[set.sessionExerciseId]
                when (snapshot?.let { setOutcome(set, it) }) {
                    SetOutcome.COMPLETED -> completed++
                    SetOutcome.FAILED -> failed++
                    else -> notLogged++
                }
            }
            return SetCounts(
                total = working.size,
                completed = completed,
                failed = failed,
                notLogged = notLogged,
                warmUp = sets.count { it.isWarmup },
            )
        }
    }
}

/**
 * The post-workout summary shown after finishing: session identity, duration, exercise
 * count, and the derived working-set counts (completed / failed / not logged, warm-ups
 * separate).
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
            setCounts = SetCounts.of(sets, exercises.associateBy { it.sessionExerciseId }),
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