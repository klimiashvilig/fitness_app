package com.liftlog.app.domain.model

/**
 * One completed workout session as shown in the History list (plan §5.4/§9.1, Task 5).
 *
 * Built from the SQL summary projection ([com.liftlog.app.data.db.dao.CompletedSessionSummaryRow])
 * so the list never loads the full set tree of every historical session. [completedSetCount]
 * counts only completed sets — incomplete sets are never reported as completed work — while
 * [totalSetCount] keeps the honest total next to it.
 *
 * [durationMillis] follows the Task 4 rule ([sessionDurationMillis]): it is derived from the
 * stored UTC-millisecond timestamps only and is null when the timestamps are missing or would
 * produce a negative duration — the UI then shows a dash, never a negative duration.
 */
data class CompletedSessionSummary(
    val sessionId: String,
    val sessionName: String,
    val startedAt: Long,
    val completedAt: Long?,
    val routineNameSnapshot: String?,
    val exerciseCount: Int,
    val totalSetCount: Int,
    val completedSetCount: Int,
) {
    val durationMillis: Long?
        get() = sessionDurationMillis(startedAt, completedAt)
}