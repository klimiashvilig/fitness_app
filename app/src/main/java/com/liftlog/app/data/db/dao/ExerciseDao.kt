package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.ExerciseEntity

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

    @Query("SELECT * FROM exercises WHERE exercise_id = :exerciseId")
    suspend fun getById(exerciseId: String): ExerciseEntity?

    @Query("SELECT * FROM exercises ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<ExerciseEntity>

    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int
}