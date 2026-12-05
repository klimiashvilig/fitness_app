package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity

/**
 * Data access for `workout_sessions`, `session_exercises`, and `set_entries`
 * (ARCHITECTURE.md §5/§6/§7).
 *
 * Deleting a session CASCADEs to its exercises and transitively to their sets via the
 * foreign keys. The in-progress-session query backs workout recovery after process death:
 * state is reconstructed from the database, never from saved UI state (ARCHITECTURE.md §7.3).
 *
 * Multi-row operations are composed transactionally by the repository via
 * `RoomDatabase.withTransaction` (room-ktx).
 */
@Dao
interface SessionDao {

    @Upsert
    suspend fun upsertSession(session: WorkoutSessionEntity)

    @Query("SELECT * FROM workout_sessions WHERE session_id = :sessionId")
    suspend fun getSessionById(sessionId: String): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions ORDER BY started_at DESC")
    suspend fun getAllSessions(): List<WorkoutSessionEntity>

    /** At most one in-progress session is offered for resume (ARCHITECTURE.md §7.2). */
    @Query("SELECT * FROM workout_sessions WHERE completed_at IS NULL ORDER BY started_at DESC LIMIT 1")
    suspend fun getInProgressSession(): WorkoutSessionEntity?

    @Query("UPDATE workout_sessions SET completed_at = :completedAt, updated_at = :updatedAt WHERE session_id = :sessionId")
    suspend fun completeSession(sessionId: String, completedAt: Long, updatedAt: Long)

    @Query("DELETE FROM workout_sessions WHERE session_id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Upsert
    suspend fun upsertSessionExercise(sessionExercise: SessionExerciseEntity)

    @Query("SELECT * FROM session_exercises WHERE session_id = :sessionId ORDER BY exercise_order")
    suspend fun getSessionExercises(sessionId: String): List<SessionExerciseEntity>

    @Query("SELECT * FROM session_exercises WHERE session_exercise_id = :sessionExerciseId")
    suspend fun getSessionExerciseById(sessionExerciseId: String): SessionExerciseEntity?

    @Query("DELETE FROM session_exercises WHERE session_exercise_id = :sessionExerciseId")
    suspend fun deleteSessionExercise(sessionExerciseId: String)

    @Upsert
    suspend fun upsertSet(setEntry: SetEntryEntity)

    @Query("SELECT * FROM set_entries WHERE set_id = :setId")
    suspend fun getSetById(setId: String): SetEntryEntity?

    @Query("SELECT * FROM set_entries WHERE session_exercise_id = :sessionExerciseId ORDER BY set_number")
    suspend fun getSetsForSessionExercise(sessionExerciseId: String): List<SetEntryEntity>

    @Query("DELETE FROM set_entries WHERE set_id = :setId")
    suspend fun deleteSet(setId: String)

    @Query("SELECT COUNT(*) FROM workout_sessions")
    suspend fun countSessions(): Int

    @Query("SELECT COUNT(*) FROM set_entries")
    suspend fun countSets(): Int
}