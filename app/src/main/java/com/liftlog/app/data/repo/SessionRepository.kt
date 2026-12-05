package com.liftlog.app.data.repo

import androidx.room.withTransaction
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.SessionDao
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.newRecordId

/**
 * Session/exercise/set persistence boundary (ARCHITECTURE.md §6/§7).
 *
 * This is the persistence-layer foundation: CRUD + the in-progress query that backs
 * process-death recovery (§7.3). The workout *workflows* (start-from-routine, prefill,
 * autosave UX, finish summary) are Task 4 and compose these primitives.
 *
 * Historical independence is structural: `workout_sessions.routine_id` has no FK and
 * `routine_name_snapshot` freezes the name (§5.2), so routine edits/deletes never touch
 * history; set target ranges are copied at creation and never re-derived (§5.2/§8.1).
 */
interface SessionRepository {

    suspend fun getSessions(): List<WorkoutSession>

    suspend fun getSession(sessionId: String): WorkoutSession?

    /** At most one in-progress session (completed_at IS NULL), most recent first (§7.2). */
    suspend fun getInProgressSession(): WorkoutSession?

    /** Insert-or-update; validates, assigns ID when blank, owns created_at/updated_at. */
    suspend fun saveSession(session: WorkoutSession): WorkoutSession

    /** Marks the session completed; rejects completed_at earlier than started_at (§11.4). */
    suspend fun completeSession(sessionId: String, completedAt: Long)

    /** Deletes the session; session exercises and their sets CASCADE via foreign keys. */
    suspend fun deleteSession(sessionId: String)

    suspend fun getSessionExercises(sessionId: String): List<SessionExercise>

    /** Insert-or-update a session exercise; validates ordering invariant. */
    suspend fun saveSessionExercise(sessionExercise: SessionExercise): SessionExercise

    suspend fun deleteSessionExercise(sessionExerciseId: String)

    suspend fun getSets(sessionExerciseId: String): List<SetEntry>

    suspend fun getSet(setId: String): SetEntry?

    /** Insert-or-update a set; validates all §5.3 value invariants. */
    suspend fun saveSet(setEntry: SetEntry): SetEntry

    suspend fun deleteSet(setId: String)

    /**
     * Atomically replaces the sets of one session exercise (delete + insert in one
     * transaction) — the reordering/rebuild primitive for later tasks (§5.3: set order is
     * normalized within a transaction).
     */
    suspend fun replaceSets(sessionExerciseId: String, sets: List<SetEntry>)
}

class RoomSessionRepository(
    private val database: LiftLogDatabase,
    private val sessionDao: SessionDao,
) : SessionRepository {

    override suspend fun getSessions(): List<WorkoutSession> =
        sessionDao.getAllSessions().map(WorkoutSessionEntity::toDomain)

    override suspend fun getSession(sessionId: String): WorkoutSession? =
        sessionDao.getSessionById(sessionId)?.toDomain()

    override suspend fun getInProgressSession(): WorkoutSession? =
        sessionDao.getInProgressSession()?.toDomain()

    override suspend fun saveSession(session: WorkoutSession): WorkoutSession {
        Validation.requireSession(session)
        val now = System.currentTimeMillis()
        val existing = sessionDao.getSessionById(session.sessionId)
        val saved = session.toEntity(
            sessionId = session.sessionId.ifBlank { newRecordId() },
            createdAt = existing?.createdAt ?: session.createdAt.takeIf { it > 0 } ?: now,
            updatedAt = now,
        )
        sessionDao.upsertSession(saved)
        return saved.toDomain()
    }

    override suspend fun completeSession(sessionId: String, completedAt: Long) {
        val existing = sessionDao.getSessionById(sessionId)
            ?: throw IllegalArgumentException("Session $sessionId does not exist")
        require(completedAt >= existing.startedAt) {
            "completed_at must not precede started_at"
        }
        sessionDao.completeSession(sessionId, completedAt, System.currentTimeMillis())
    }

    override suspend fun deleteSession(sessionId: String) {
        sessionDao.deleteSession(sessionId)
    }

    override suspend fun getSessionExercises(sessionId: String): List<SessionExercise> =
        sessionDao.getSessionExercises(sessionId).map(SessionExerciseEntity::toDomain)

    override suspend fun saveSessionExercise(sessionExercise: SessionExercise): SessionExercise {
        require(sessionExercise.exerciseOrder >= 1) { "Exercise order must be >= 1" }
        val saved = sessionExercise.toEntity()
        sessionDao.upsertSessionExercise(saved)
        return saved.toDomain()
    }

    override suspend fun deleteSessionExercise(sessionExerciseId: String) {
        sessionDao.deleteSessionExercise(sessionExerciseId)
    }

    override suspend fun getSets(sessionExerciseId: String): List<SetEntry> =
        sessionDao.getSetsForSessionExercise(sessionExerciseId).map(SetEntryEntity::toDomain)

    override suspend fun getSet(setId: String): SetEntry? =
        sessionDao.getSetById(setId)?.toDomain()

    override suspend fun saveSet(setEntry: SetEntry): SetEntry {
        Validation.requireSetEntry(setEntry)
        val now = System.currentTimeMillis()
        val existing = sessionDao.getSetById(setEntry.setId)
        val saved = setEntry.toEntity(
            setId = setEntry.setId.ifBlank { newRecordId() },
            createdAt = existing?.createdAt ?: setEntry.createdAt.takeIf { it > 0 } ?: now,
            updatedAt = now,
        )
        sessionDao.upsertSet(saved)
        return saved.toDomain()
    }

    override suspend fun deleteSet(setId: String) {
        sessionDao.deleteSet(setId)
    }

    override suspend fun replaceSets(sessionExerciseId: String, sets: List<SetEntry>) {
        sets.forEach(Validation::requireSetEntry)
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        database.withTransaction {
            // Delete every existing set of this exercise, then re-insert the new order.
            getSets(sessionExerciseId).forEach { deleteSet(it.setId) }
            sets.forEach { saveSet(it.copy(sessionExerciseId = sessionExerciseId)) }
        }
    }
}

internal fun WorkoutSessionEntity.toDomain(): WorkoutSession = WorkoutSession(
    sessionId = sessionId,
    routineId = routineId,
    routineNameSnapshot = routineNameSnapshot,
    sessionName = sessionName,
    startedAt = startedAt,
    completedAt = completedAt,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun WorkoutSession.toEntity(
    sessionId: String = this.sessionId,
    createdAt: Long = this.createdAt,
    updatedAt: Long = this.updatedAt,
): WorkoutSessionEntity = WorkoutSessionEntity(
    sessionId = sessionId,
    routineId = routineId,
    routineNameSnapshot = routineNameSnapshot,
    sessionName = sessionName,
    startedAt = startedAt,
    completedAt = completedAt,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun SessionExerciseEntity.toDomain(): SessionExercise = SessionExercise(
    sessionExerciseId = sessionExerciseId,
    sessionId = sessionId,
    exerciseId = exerciseId,
    exerciseOrder = exerciseOrder,
    notes = notes,
)

internal fun SessionExercise.toEntity(): SessionExerciseEntity = SessionExerciseEntity(
    sessionExerciseId = sessionExerciseId.ifBlank { newRecordId() },
    sessionId = sessionId,
    exerciseId = exerciseId,
    exerciseOrder = exerciseOrder,
    notes = notes,
)

internal fun SetEntryEntity.toDomain(): SetEntry = SetEntry(
    setId = setId,
    sessionExerciseId = sessionExerciseId,
    setNumber = setNumber,
    weightKg = weightKg,
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    isWarmup = isWarmup,
    isCompleted = isCompleted,
    rir = rir,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun SetEntry.toEntity(
    setId: String = this.setId,
    createdAt: Long = this.createdAt,
    updatedAt: Long = this.updatedAt,
): SetEntryEntity = SetEntryEntity(
    setId = setId,
    sessionExerciseId = sessionExerciseId,
    setNumber = setNumber,
    weightKg = weightKg,
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    isWarmup = isWarmup,
    isCompleted = isCompleted,
    rir = rir,
    createdAt = createdAt,
    updatedAt = updatedAt,
)