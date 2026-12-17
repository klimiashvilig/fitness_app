package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention

/**
 * Room entity for the `session_exercises` table (ARCHITECTURE.md §5.2/§5.3).
 *
 * FK behavior: deleting a session CASCADEs to its exercises (and transitively to their sets);
 * deleting a referenced exercise is RESTRICTed. Runtime add/remove/reorder inside a session
 * touches session rows only — never the source routine (plan §7.1).
 */
@Entity(
    tableName = "session_exercises",
    indices = [
        Index(value = ["session_id"], name = "index_session_exercises_session_id"),
        Index(value = ["exercise_id"], name = "index_session_exercises_exercise_id"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["session_id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["exercise_id"],
            childColumns = ["exercise_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
)
data class SessionExerciseEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_exercise_id")
    val sessionExerciseId: String,

    @ColumnInfo(name = "session_id")
    val sessionId: String,

    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,

    @ColumnInfo(name = "exercise_order")
    val exerciseOrder: Int,

    @ColumnInfo(name = "notes")
    val notes: String?,

    /**
     * IMMUTABLE configuration snapshots (Task 7, plan §24A.5): copied from the library
     * exercise when this row is created and NEVER updated by later exercise-library edits.
     * They govern validation of new and historical sets, external-weight permission, weight
     * interpretation, resumed sessions, and historical configuration display.
     */
    @ColumnInfo(name = "measurement_mode")
    val measurementMode: MeasurementMode,

    @ColumnInfo(name = "load_mode")
    val loadMode: LoadMode,

    @ColumnInfo(name = "weight_convention")
    val weightConvention: WeightConvention,

    /**
     * Rest between sets in seconds — STORED ONLY, never interpreted by a timer. Copied from
     * the routine slot when a workout starts (or repeats a previous session); null for
     * exercises added mid-workout. Added in schema v4: pre-v4 rows are NULL.
     */
    @ColumnInfo(name = "rest_seconds")
    val restSeconds: Int?,
)