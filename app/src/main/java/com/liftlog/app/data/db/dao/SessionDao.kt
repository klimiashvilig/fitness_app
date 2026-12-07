package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import kotlinx.coroutines.flow.Flow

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

    /**
     * The newest COMPLETED session that logged [exerciseId], excluding the session currently
     * being logged. This is the in-workout history reference (plan §7.3): unfinished sessions
     * and the active session can never masquerade as a previous performance.
     */
    @Query(
        """
        SELECT s.* FROM workout_sessions s
        JOIN session_exercises se ON se.session_id = s.session_id
        WHERE s.completed_at IS NOT NULL
          AND s.session_id != :excludeSessionId
          AND se.exercise_id = :exerciseId
        ORDER BY s.completed_at DESC, s.started_at DESC
        LIMIT 1
        """
    )
    suspend fun getMostRecentCompletedSessionForExercise(
        exerciseId: String,
        excludeSessionId: String,
    ): WorkoutSessionEntity?

    /** The newest completed sessions, most recent first (Train's "start from a previous session"). */
    @Query("SELECT * FROM workout_sessions WHERE completed_at IS NOT NULL ORDER BY completed_at DESC LIMIT :limit")
    suspend fun getRecentCompletedSessions(limit: Int): List<WorkoutSessionEntity>

    // ---- Task 5: history list queries (plan §5.4/§9.1) ----
    //
    // Summary projection only (never the full set tree per row), newest-first by completed_at
    // with a deterministic tie-break on session_id for equal timestamps. Reactive Flow queries
    // so History and Home summaries update when sessions change (ARCHITECTURE.md §4.1).

    /**
     * Every completed session as a summary row, newest `completed_at` first; ties are broken by
     * `session_id` ascending so equal timestamps render in a stable, deterministic order.
     * Unfinished sessions are excluded — they belong to Train/resume, never to history.
     */
    @Query(
        """
        SELECT s.*,
            (SELECT COUNT(*) FROM session_exercises se WHERE se.session_id = s.session_id)
                AS exercise_count,
            (SELECT COUNT(*) FROM set_entries st
                JOIN session_exercises se2 ON se2.session_exercise_id = st.session_exercise_id
                WHERE se2.session_id = s.session_id AND st.is_completed = 1)
                AS completed_set_count,
            (SELECT COUNT(*) FROM set_entries st2
                JOIN session_exercises se3 ON se3.session_exercise_id = st2.session_exercise_id
                WHERE se3.session_id = s.session_id)
                AS total_set_count
        FROM workout_sessions s
        WHERE s.completed_at IS NOT NULL
        ORDER BY s.completed_at DESC, s.session_id ASC
        """
    )
    fun observeCompletedSessionSummaries(): Flow<List<CompletedSessionSummaryRow>>

    /** The newest completed session summary row (Home's last-workout card), same tie-break. */
    @Query(
        """
        SELECT s.*,
            (SELECT COUNT(*) FROM session_exercises se WHERE se.session_id = s.session_id)
                AS exercise_count,
            (SELECT COUNT(*) FROM set_entries st
                JOIN session_exercises se2 ON se2.session_exercise_id = st.session_exercise_id
                WHERE se2.session_id = s.session_id AND st.is_completed = 1)
                AS completed_set_count,
            (SELECT COUNT(*) FROM set_entries st2
                JOIN session_exercises se3 ON se3.session_exercise_id = st2.session_exercise_id
                WHERE se3.session_id = s.session_id)
                AS total_set_count
        FROM workout_sessions s
        WHERE s.completed_at IS NOT NULL
        ORDER BY s.completed_at DESC, s.session_id ASC
        LIMIT 1
        """
    )
    fun observeLatestCompletedSessionSummary(): Flow<CompletedSessionSummaryRow?>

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

    /** Every set of a session, across its exercises (finish summary and history counts). */
    @Query(
        """
        SELECT s.* FROM set_entries s
        JOIN session_exercises se ON se.session_exercise_id = s.session_exercise_id
        WHERE se.session_id = :sessionId
        ORDER BY se.exercise_order, s.set_number
        """
    )
    suspend fun getSetsForSession(sessionId: String): List<SetEntryEntity>

    /** Bulk inserts used by the transactional workout-start / prefill primitives. */
    @Insert
    suspend fun insertSets(sets: List<SetEntryEntity>)

    @Insert
    suspend fun insertSessionExercises(exercises: List<SessionExerciseEntity>)

    @Query("DELETE FROM set_entries WHERE set_id = :setId")
    suspend fun deleteSet(setId: String)

    @Query("SELECT COUNT(*) FROM workout_sessions")
    suspend fun countSessions(): Int

    @Query("SELECT COUNT(*) FROM set_entries")
    suspend fun countSets(): Int
}