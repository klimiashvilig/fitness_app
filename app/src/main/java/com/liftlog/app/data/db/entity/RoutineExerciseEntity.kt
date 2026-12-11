package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for the `routine_exercises` table (ARCHITECTURE.md §5.2/§5.3).
 *
 * FK behavior: deleting a routine CASCADEs to its slots; deleting a referenced exercise is
 * RESTRICTed (exercises are archive-only). `UNIQUE(routine_id, exercise_order)` is
 * intentionally NOT enforced — reordering writes create transient duplicates inside a
 * transaction; ordering is normalized on read (ARCHITECTURE.md §5.3).
 */
@Entity(
    tableName = "routine_exercises",
    indices = [
        Index(value = ["routine_id", "exercise_order"], name = "index_routine_exercises_routine_order"),
        Index(value = ["exercise_id"], name = "index_routine_exercises_exercise_id"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = WorkoutRoutineEntity::class,
            parentColumns = ["routine_id"],
            childColumns = ["routine_id"],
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
data class RoutineExerciseEntity(
    @PrimaryKey
    @ColumnInfo(name = "routine_exercise_id")
    val routineExerciseId: String,

    @ColumnInfo(name = "routine_id")
    val routineId: String,

    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,

    @ColumnInfo(name = "exercise_order")
    val exerciseOrder: Int,

    @ColumnInfo(name = "target_sets")
    val targetSets: Int,

    /** Per-slot "No weights" override for exercises whose base load mode allows load. */
    @ColumnInfo(name = "no_weights", defaultValue = "0")
    val noWeights: Boolean = false,

    @ColumnInfo(name = "default_rep_min")
    val defaultRepMin: Int?,

    @ColumnInfo(name = "default_rep_max")
    val defaultRepMax: Int?,

    /** Routine-slot target duration defaults (seconds; Task 7, plan §24A.4). */
    @ColumnInfo(name = "default_duration_min_seconds")
    val defaultDurationMinSeconds: Int? = null,

    @ColumnInfo(name = "default_duration_max_seconds")
    val defaultDurationMaxSeconds: Int? = null,

    @ColumnInfo(name = "default_rest_seconds")
    val defaultRestSeconds: Int?,
)