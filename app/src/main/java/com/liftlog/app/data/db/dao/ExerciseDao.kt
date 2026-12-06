package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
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
}