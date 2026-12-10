package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity

/**
 * Whole-table access for backup export and restore (BACKUP.md). Export reads every row of
 * every table inside one transaction; restore deletes all rows (reverse-FK order) and bulk
 * inserts the payload (FK order). Adding this DAO does not change the Room schema.
 */
@Dao
interface BackupDao {

    // ---- Export reads (ordered by primary key for deterministic snapshots) ----

    @Query("SELECT * FROM exercises ORDER BY exercise_id")
    suspend fun getAllExercises(): List<ExerciseEntity>

    @Query("SELECT * FROM workout_routines ORDER BY routine_id")
    suspend fun getAllRoutines(): List<WorkoutRoutineEntity>

    @Query("SELECT * FROM routine_exercises ORDER BY routine_exercise_id")
    suspend fun getAllRoutineExercises(): List<RoutineExerciseEntity>

    @Query("SELECT * FROM workout_sessions ORDER BY session_id")
    suspend fun getAllSessions(): List<WorkoutSessionEntity>

    @Query("SELECT * FROM session_exercises ORDER BY session_exercise_id")
    suspend fun getAllSessionExercises(): List<SessionExerciseEntity>

    @Query("SELECT * FROM set_entries ORDER BY set_id")
    suspend fun getAllSetEntries(): List<SetEntryEntity>

    @Query("SELECT * FROM bodyweight_measurements ORDER BY measurement_id")
    suspend fun getAllBodyweightMeasurements(): List<BodyweightMeasurementEntity>

    // ---- Restore: delete-all (used in reverse-FK order by the caller) ----

    @Query("DELETE FROM set_entries")
    suspend fun deleteAllSetEntries()

    @Query("DELETE FROM session_exercises")
    suspend fun deleteAllSessionExercises()

    @Query("DELETE FROM workout_sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM routine_exercises")
    suspend fun deleteAllRoutineExercises()

    @Query("DELETE FROM workout_routines")
    suspend fun deleteAllRoutines()

    @Query("DELETE FROM bodyweight_measurements")
    suspend fun deleteAllBodyweightMeasurements()

    @Query("DELETE FROM exercises")
    suspend fun deleteAllExercises()

    // ---- Restore: bulk inserts (used in FK order by the caller) ----

    @Insert
    suspend fun insertExercises(exercises: List<ExerciseEntity>)

    @Insert
    suspend fun insertRoutines(routines: List<WorkoutRoutineEntity>)

    @Insert
    suspend fun insertRoutineExercises(routineExercises: List<RoutineExerciseEntity>)

    @Insert
    suspend fun insertSessions(sessions: List<WorkoutSessionEntity>)

    @Insert
    suspend fun insertSessionExercises(sessionExercises: List<SessionExerciseEntity>)

    @Insert
    suspend fun insertSetEntries(setEntries: List<SetEntryEntity>)

    @Insert
    suspend fun insertBodyweightMeasurements(measurements: List<BodyweightMeasurementEntity>)

    // ---- Restore pre-check: an unfinished session blocks restore ----

    @Query("SELECT COUNT(*) FROM workout_sessions WHERE completed_at IS NULL")
    suspend fun countUnfinishedSessions(): Int
}