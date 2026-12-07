package com.liftlog.app.data.db.dao

import androidx.room.ColumnInfo

/**
 * Room projection for one **completed** workout-session row plus its summary counts
 * (Task 5, plan §5.4/§9.1). The history list renders only these columns — the full set tree
 * of every historical session is never loaded just to draw rows (plan §13 efficiency rule;
 * `LIFTLOG_TASK5_PROMPT.md` §3.1).
 *
 * The counts are computed in SQL as correlated subqueries so one indexed pass per session
 * yields the row: [exerciseCount] counts `session_exercises`, [completedSetCount] counts only
 * **completed** sets (incomplete sets never count as completed work), and [totalSetCount]
 * counts every set so the UI can report both honestly.
 *
 * Ordering lives in the query (`completed_at DESC, session_id ASC`), giving newest-first
 * history with a deterministic tie-break for equal timestamps.
 */
data class CompletedSessionSummaryRow(
    @ColumnInfo(name = "session_id")
    val sessionId: String,

    @ColumnInfo(name = "routine_id")
    val routineId: String?,

    @ColumnInfo(name = "routine_name_snapshot")
    val routineNameSnapshot: String?,

    @ColumnInfo(name = "session_name")
    val sessionName: String,

    @ColumnInfo(name = "started_at")
    val startedAt: Long,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long?,

    @ColumnInfo(name = "notes")
    val notes: String?,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    @ColumnInfo(name = "exercise_count")
    val exerciseCount: Int,

    @ColumnInfo(name = "completed_set_count")
    val completedSetCount: Int,

    @ColumnInfo(name = "total_set_count")
    val totalSetCount: Int,
)