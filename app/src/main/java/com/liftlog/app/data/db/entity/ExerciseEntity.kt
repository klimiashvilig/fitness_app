package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention

/**
 * Room entity for the `exercises` table (ARCHITECTURE.md §5.2).
 *
 * Exercises are never deleted — only archived ([isArchived]) — and both FKs referencing
 * `exercise_id` use RESTRICT as a belt-and-braces guarantee (ARCHITECTURE.md §5.2/§5.3).
 * Enums are stored as TEXT names via [com.liftlog.app.data.db.LiftLogConverters], never
 * ordinals (ARCHITECTURE.md §5.1). Timestamps are UTC epoch milliseconds (ARCHITECTURE.md §5.1).
 */
@Entity(
    tableName = "exercises",
    indices = [Index(value = ["is_archived"], name = "index_exercises_is_archived")],
)
data class ExerciseEntity(
    @PrimaryKey
    @ColumnInfo(name = "exercise_id")
    val exerciseId: String,

    @ColumnInfo(name = "name")
    val name: String,

    @ColumnInfo(name = "category")
    val category: ExerciseCategory,

    @ColumnInfo(name = "equipment")
    val equipment: String?,

    @ColumnInfo(name = "exercise_type")
    val exerciseType: ExerciseType,

    @ColumnInfo(name = "weight_convention")
    val weightConvention: WeightConvention,

    /** Exercise-level target range (plan §7.2); copied into set rows at set creation. */
    @ColumnInfo(name = "default_rep_min")
    val defaultRepMin: Int?,

    @ColumnInfo(name = "default_rep_max")
    val defaultRepMax: Int?,

    @ColumnInfo(name = "is_custom")
    val isCustom: Boolean,

    @ColumnInfo(name = "is_archived")
    val isArchived: Boolean,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)