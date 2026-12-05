package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for the `workout_sessions` table (ARCHITECTURE.md §5.2).
 *
 * `routine_id` is deliberately NOT a foreign key: it is provenance metadata only, so
 * deleting or renaming a routine never affects a session (plan §6.3/§10,
 * ARCHITECTURE.md §5.2). `routine_name_snapshot` freezes the name shown in history.
 *
 * Lifecycle: in progress while `completed_at` IS NULL; completed once set (ARCHITECTURE.md §7.1).
 * Completed sessions remain fully editable (plan §7.4).
 */
@Entity(
    tableName = "workout_sessions",
    indices = [
        Index(value = ["started_at"], name = "index_workout_sessions_started_at"),
        Index(value = ["completed_at"], name = "index_workout_sessions_completed_at"),
    ],
)
data class WorkoutSessionEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id")
    val sessionId: String,

    /** Provenance only — NO foreign key, NO cascade semantics (ARCHITECTURE.md §5.2). */
    @ColumnInfo(name = "routine_id")
    val routineId: String?,

    /** Frozen at session start (ARCHITECTURE.md §5.2). */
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
)