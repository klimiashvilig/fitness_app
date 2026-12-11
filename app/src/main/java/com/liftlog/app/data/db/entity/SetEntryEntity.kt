package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.liftlog.app.domain.model.WeightUnit

/**
 * Room entity for the `set_entries` table — the atomic workout record
 * (ARCHITECTURE.md §5.2/§5.3).
 *
 * `target_rep_min`/`target_rep_max` are COPIED at set creation from the resolved effective
 * range (manual override > session-exercise value > exercise default) and are never inferred
 * later from actual reps (ARCHITECTURE.md §5.2/§8.1). `weight_kg` is the canonical unit
 * (kilograms, unrounded — ARCHITECTURE.md §5.1).
 *
 * Value invariants (weight >= 0, reps >= 0, target min <= max, rir 0..10 — ARCHITECTURE.md §5.3)
 * are enforced at the repository validation layer: Room's annotation DSL cannot express SQLite
 * CHECK constraints (see the Task 2 decision in the plan §27 decision log).
 */
@Entity(
    tableName = "set_entries",
    indices = [
        Index(value = ["session_exercise_id"], name = "index_set_entries_session_exercise_id"),
        Index(value = ["is_completed", "is_warmup"], name = "index_set_entries_completed_warmup"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = SessionExerciseEntity::class,
            parentColumns = ["session_exercise_id"],
            childColumns = ["session_exercise_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SetEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "set_id")
    val setId: String,

    @ColumnInfo(name = "session_exercise_id")
    val sessionExerciseId: String,

    @ColumnInfo(name = "set_number")
    val setNumber: Int,

    @ColumnInfo(name = "weight_kg")
    val weightKg: Double?,

    /**
     * The unit the weight was entered in — a declaration, never a conversion of the stored
     * canonical kilograms. Null on legacy rows: they display in the global unit preference.
     */
    @ColumnInfo(name = "weight_unit")
    val weightUnit: WeightUnit? = null,

    @ColumnInfo(name = "actual_reps")
    val actualReps: Int?,

    /** Copied at creation — never inferred later (ARCHITECTURE.md §5.2). */
    @ColumnInfo(name = "target_rep_min")
    val targetRepMin: Int?,

    @ColumnInfo(name = "target_rep_max")
    val targetRepMax: Int?,

    /**
     * Actual duration in seconds — first-class measurement (Task 7, plan §24A.4). Null for
     * repetition sets; never stores seconds inside `actual_reps`.
     */
    @ColumnInfo(name = "actual_duration_seconds")
    val actualDurationSeconds: Int? = null,

    /** Copied at set creation (manual override > routine > exercise default), like rep targets. */
    @ColumnInfo(name = "target_duration_min_seconds")
    val targetDurationMinSeconds: Int? = null,

    @ColumnInfo(name = "target_duration_max_seconds")
    val targetDurationMaxSeconds: Int? = null,

    @ColumnInfo(name = "is_warmup")
    val isWarmup: Boolean,

    @ColumnInfo(name = "is_completed")
    val isCompleted: Boolean,

    @ColumnInfo(name = "rir")
    val rir: Int?,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)