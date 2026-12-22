package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.WeightConvention

/**
 * Data access for `exercises` (ARCHITECTURE.md §5/§6).
 *
 * Deliberately has NO delete method: exercises are archive-only per the product rule
 * (plan §10, ARCHITECTURE.md §5.2). The RESTRICT foreign keys on referencing tables are a
 * belt-and-braces guarantee; archiving ([ExerciseEntity.isArchived]) is the lifecycle.
 */
@Dao
interface ExerciseDao {

    @Upsert
    suspend fun upsert(exercise: ExerciseEntity)

    /**
     * Inserts only rows whose primary key is missing (`INSERT OR IGNORE` keyed on
     * `exercise_id`). This is the deliberate conflict-ignore seeding primitive
     * (ARCHITECTURE.md §5.4): existing rows — user edits, archived built-ins, custom
     * exercises — are never touched.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(exercises: List<ExerciseEntity>)

    @Query("SELECT * FROM exercises WHERE exercise_id = :exerciseId")
    suspend fun getById(exerciseId: String): ExerciseEntity?

    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<ExerciseEntity>

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int

    /**
     * Applies one frozen-catalog correction ([com.liftlog.app.data.db.CatalogCorrection]):
     * rewrites the row's legacy type, load mode, and weight convention ONLY while it still
     * holds the shipped values the correction targets (the WHERE clause matches the old
     * triple exactly) and bumps `updated_at`. Returns the number of rows changed — 0 when the
     * row was already edited in those dimensions, is a custom exercise, or was already
     * corrected. Frozen session-exercise snapshots are never touched by this statement.
     */
    @Query(
        """
        UPDATE exercises
        SET exercise_type = :newExerciseType,
            load_mode = :newLoadMode,
            weight_convention = :newWeightConvention,
            updated_at = :updatedAt
        WHERE exercise_id = :exerciseId
          AND exercise_type = :oldExerciseType
          AND load_mode = :oldLoadMode
          AND weight_convention = :oldWeightConvention
        """,
    )
    suspend fun applyCatalogCorrection(
        exerciseId: String,
        oldExerciseType: ExerciseType,
        oldLoadMode: LoadMode,
        oldWeightConvention: WeightConvention,
        newExerciseType: ExerciseType,
        newLoadMode: LoadMode,
        newWeightConvention: WeightConvention,
        updatedAt: Long,
    ): Int
}