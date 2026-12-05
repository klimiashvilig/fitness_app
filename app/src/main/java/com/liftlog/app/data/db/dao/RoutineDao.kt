package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity

/**
 * Data access for `workout_routines` and `routine_exercises` (ARCHITECTURE.md §5/§6).
 *
 * Routine deletion CASCADEs to `routine_exercises` via the foreign key; it never touches
 * sessions (`workout_sessions.routine_id` has no FK — provenance only, ARCHITECTURE.md §5.2).
 *
 * Transactional multi-row operations are composed by the repository via
 * `RoomDatabase.withTransaction` (room-ktx) rather than DAO-level @Transaction, keeping
 * transaction boundaries in the repository layer (ARCHITECTURE.md §6).
 */
@Dao
interface RoutineDao {

    @Upsert
    suspend fun upsertRoutine(routine: WorkoutRoutineEntity)

    @Query("SELECT * FROM workout_routines WHERE routine_id = :routineId")
    suspend fun getRoutineById(routineId: String): WorkoutRoutineEntity?

    @Query("SELECT * FROM workout_routines ORDER BY name COLLATE NOCASE")
    suspend fun getAllRoutines(): List<WorkoutRoutineEntity>

    @Query("DELETE FROM workout_routines WHERE routine_id = :routineId")
    suspend fun deleteRoutine(routineId: String)

    @Insert
    suspend fun insertRoutineExercises(exercises: List<RoutineExerciseEntity>)

    @Query("SELECT * FROM routine_exercises WHERE routine_id = :routineId ORDER BY exercise_order")
    suspend fun getRoutineExercises(routineId: String): List<RoutineExerciseEntity>

    @Query("DELETE FROM routine_exercises WHERE routine_id = :routineId")
    suspend fun deleteRoutineExercises(routineId: String)

    @Query("SELECT COUNT(*) FROM routine_exercises")
    suspend fun countRoutineExercises(): Int
}