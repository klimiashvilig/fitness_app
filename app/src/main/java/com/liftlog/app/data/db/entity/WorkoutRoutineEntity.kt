package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Room entity for the `workout_routines` table (ARCHITECTURE.md §5.2).
 *
 * A routine is a reusable template, never a completed workout. Sessions reference routines
 * provenance-only (no FK), so routine deletion never touches history.
 */
@Entity(tableName = "workout_routines")
data class WorkoutRoutineEntity(
    @PrimaryKey
    @ColumnInfo(name = "routine_id")
    val routineId: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "description")
    val description: String?,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)