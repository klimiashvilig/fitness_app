package com.liftlog.app.data.repo

import androidx.room.withTransaction
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.CompletedSessionSummaryRow
import com.liftlog.app.data.db.dao.RoutineDao
import com.liftlog.app.data.db.dao.SessionDao
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import com.liftlog.app.domain.model.CompletedSessionSummary
import com.liftlog.app.domain.model.ExerciseAdjustPlan
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.PreviousPerformance
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.allowsExternalWeight
import com.liftlog.app.domain.model.appendedSetWeightKg
import com.liftlog.app.domain.model.effectiveLoadMode
import com.liftlog.app.domain.model.effectiveWeightConvention
import com.liftlog.app.domain.model.isSetLogged
import com.liftlog.app.domain.model.newRecordId
import com.liftlog.app.domain.model.prefillSets
import com.liftlog.app.domain.model.resolveTargetDurationRange
import com.liftlog.app.domain.model.resolveTargetRepRange
import com.liftlog.app.domain.model.resolveTargets
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.showsReps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Raised when a workout start is refused because an unfinished session already exists (plan
 * §7.2 one-active-workout policy, enforced transactionally by the start flows). Carries the
 * existing session so the UI can offer the resume / finish-first dialog instead of creating a
 * second active session or discarding the first one's data.
 */
class ActiveSessionConflictException(val unfinishedSession: WorkoutSession) :
    IllegalStateException("A workout is already in progress: ${unfinishedSession.sessionName}")

/**
 * Session/exercise/set persistence boundary (ARCHITECTURE.md §6/§7).
 *
 * Task 4 adds the workout *workflows* on top of the Task 2 persistence primitives: the three
 * non-resume start flows (routine / empty / previous session), in-session exercise and set
 * management, the previous-performance history query, the opt-in prefill, and finishing a
 * session. Every multi-row workflow is one repository transaction, so a failure leaves no
 * partial session (ARCHITECTURE.md §5.3).
 *
 * Historical independence is structural: `workout_sessions.routine_id` has no FK and
 * `routine_name_snapshot` freezes the name (§5.2), so routine edits/deletes never touch
 * history; set target ranges are copied at creation and never re-derived (§5.2/§8.1).
 *
 * Active-session policy (Task 4, hardened by the Task 4 corrective review): at most one
 * in-progress session exists at a time, enforced **at the transaction boundary** — every start
 * path checks [getInProgressSession] and inserts inside one serialized `withTransaction` block,
 * so two concurrent starts cannot both win; the loser receives [ActiveSessionConflictException]
 * carrying the existing session (the Train tab offers resume instead of creating a second
 * active session). Nothing here deletes or abandons an unfinished session automatically.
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

    /** Insert-or-update a set; validates all value invariants and DERIVES `is_completed` —
     * a caller-supplied completion flag is always overwritten (backup restore is the only
     * verbatim write path and bypasses this boundary). */
    suspend fun saveSet(setEntry: SetEntry): SetEntry

    suspend fun deleteSet(setId: String)

    /** Every set of a session across its exercises (finish summary counts). */
    suspend fun getSetsForSession(sessionId: String): List<SetEntry>

    /** The newest completed sessions, most recent first (Train's previous-session picker). */
    suspend fun getRecentCompletedSessions(limit: Int): List<WorkoutSession>

    /**
     * Atomically replaces the sets of one session exercise (delete + insert in one
     * transaction) — the reordering/rebuild primitive (§5.3: set order is normalized within a
     * transaction). The resulting [sets] must be a 1..n permutation of set numbers.
     */
    suspend fun replaceSets(sessionExerciseId: String, sets: List<SetEntry>)

    // ---- Task 4: workout start flows (ARCHITECTURE.md §7.2) ----
    //
    // All three start paths enforce the one-active-workout policy transactionally: the
    // unfinished-session check and the insertion happen in one serialized database transaction,
    // so concurrent starts cannot both succeed; the loser receives [ActiveSessionConflictException].

    /**
     * Starts a session from a routine in ONE transaction: a fresh session UUID, the routine's
     * current name as [WorkoutSession.routineNameSnapshot], provenance [routineId], one
     * session exercise per routine slot in slot order, and one incomplete set row per configured
     * default set. Each set copies the resolved target range (slot default → exercise default →
     * none) as a historical value; weight, actual reps, and RIR stay empty and every row gets a
     * fresh UUID. The source routine is only read — editing the session can never modify it.
     *
     * Throws IllegalArgumentException when the routine does not exist.
     */
    suspend fun startWorkoutFromRoutine(routineId: String, startedAt: Long): WorkoutSession

    /** Starts a session with no exercises; the user adds exercises from the library. */
    suspend fun startEmptyWorkout(sessionName: String, startedAt: Long): WorkoutSession

    /**
     * Starts a new independent session from a previous session: fresh session/session-exercise/
     * set UUIDs, the source's exercise order and set structure, and per set the source's weight,
     * target range, and warm-up flag as **editable suggestions**. Actual reps, RIR, and the
     * completion flag are never copied (a completed source set must not look completed today),
     * and the source session is only read.
     *
     * Provenance stays empty: a previous session is not a routine selection, so [WorkoutSession
     * .routineId] and its name snapshot are null.
     */
    suspend fun startWorkoutFromPreviousSession(
        sourceSessionId: String,
        startedAt: Long,
        sessionName: String? = null,
    ): WorkoutSession

    // ---- Task 4: in-session exercise and set management ----

    /**
     * Adds one exercise at the end of the session (order = current count + 1). Sets start empty:
     * the user adds sets explicitly. Throws IllegalArgumentException when the session does not
     * exist or the exercise is unknown.
     */
    suspend fun addExercise(sessionId: String, exerciseId: String): SessionExercise

    /**
     * Adds one exercise at the end of the session AND its [ExerciseSetupPlan.setCount] working
     * sets in ONE transaction: every set carries the plan's targets, resolved per channel
     * (plan value wins, then the exercise default) and filtered by the session exercise's
     * frozen measurement snapshot. Warm-ups are never created; sets start unlogged. Throws
     * IllegalArgumentException when the session does not exist or the exercise is unknown.
     */
    suspend fun addExerciseWithSets(
        sessionId: String,
        exerciseId: String,
        plan: ExerciseSetupPlan,
    ): SessionExercise

    /**
     * Atomically replaces a session's exercise rows (reorder / remove / add). The list must be a
     * 1..n permutation of exercise orders. Retained rows (non-blank ids belonging to this
     * session) are updated **in place — never deleted** — so their primary keys and their
     * CASCADE-owned set rows survive a reorder untouched; rows the list omits are explicitly
     * removed (destructive for that exercise only); blank-id rows are added and must reference a
     * known exercise. A row id from another session is rejected, never reassigned. A failure
     * rolls the whole operation back without deleting any sets (§5.3).
     */
    suspend fun replaceSessionExercises(sessionId: String, exercises: List<SessionExercise>)

    /** Removes one session exercise; its sets CASCADE via the foreign key (§5.2). */
    suspend fun deleteExercise(sessionExerciseId: String)

    /**
     * Appends an empty WORKING set after the exercise's current sets. The new set inherits
     * the target range and the entered weight unit of the preceding set (when it has one) so
     * the plan stays consistent; weight, actual reps, RIR stay empty, it is not a warm-up, and
     * it is not logged.
     */
    suspend fun appendSet(sessionExerciseId: String): SetEntry

    /**
     * Adds a WARM-UP set at the end of the exercise's leading warm-up block (before the first
     * working set), renumbering all sets 1..n in one transaction. Working-set order is
     * untouched; the new warm-up inherits the plan (targets) and entered unit of the set it
     * follows. Sets start empty and unlogged.
     */
    suspend fun appendWarmUpSet(sessionExerciseId: String): SetEntry

    /**
     * Switches one session exercise to or from "No weights" in ONE transaction: the
     * session-exercise snapshot's load mode (and weight convention) are recomputed from the
     * LIBRARY exercise's base load mode through [effectiveLoadMode], and switching ON clears
     * the stored weight and entered unit of every set (the validation boundary rejects
     * weights under a no-load snapshot). Switching back restores the base load mode; weights
     * stay empty. Throws IllegalArgumentException when the session exercise or its exercise
     * does not exist.
     */
    suspend fun setExerciseNoWeights(sessionExerciseId: String, noWeights: Boolean)

    /**
     * Applies one [ExerciseAdjustPlan] to a session exercise in ONE transaction, in order:
     * the working-set count (increasing APPENDS working sets — each carrying the exercise's
     * current targets and, when EVERY working set agrees on a real weight/entered unit/reps/
     * duration, those shared values so the new sets are logged like the others; otherwise the
     * plain append defaults: unlogged, weight prefilled from the previous working set —
     * decreasing removes the LAST working sets and renumbers, never below 1), the target
     * ranges (every working set; warm-ups keep theirs), and the no-weights switch (the same
     * snapshot/weight-clearing rule as [setExerciseNoWeights]). Throws
     * IllegalArgumentException when the session exercise does not exist or the plan is
     * invalid (set count below 1).
     */
    suspend fun applyExerciseAdjustments(sessionExerciseId: String, plan: ExerciseAdjustPlan)

    /** Removes one set and renumbers the exercise's remaining sets 1..n in one transaction. */
    suspend fun removeSet(sessionExerciseId: String, setId: String)

    /**
     * Explicit opt-in prefill from a previous performance ([prefillSets] semantics): fills only
     * fields the user has not entered, never copies actual reps/RIR/completion, appends the
     * remaining previous sets as independent new rows, and applies everything in one
     * transaction. Returns the resulting set rows in order.
     */
    suspend fun prefillFromPrevious(
        sessionExerciseId: String,
        previous: List<SetEntry>,
    ): List<SetEntry>

    // ---- Task 4: history reference ----

    /**
     * The most recent COMPLETED session that logged [exerciseId], excluding [excludeSessionId]
     * (the session being logged), with that exercise's sets. Unfinished sessions never count
     * (plan §7.3, ARCHITECTURE.md §7.2).
     */
    suspend fun getPreviousPerformance(
        exerciseId: String,
        excludeSessionId: String,
    ): PreviousPerformance?

    // ---- Task 5: history list + historical-edit boundary (plan §5.4/§9.1, §23) ----

    /**
     * Reactive completed-session history, newest `completed_at` first with a deterministic
     * `session_id` tie-break. Summary projection only — the list never loads the full set
     * tree of every session. Unfinished sessions are excluded (they belong to Train/resume).
     */
    fun observeCompletedHistory(): Flow<List<CompletedSessionSummary>>

    /** Reactive newest completed session summary (Home's last-workout card); null when none. */
    fun observeLatestCompletedHistory(): Flow<CompletedSessionSummary?>

    /**
     * The historical-edit write boundary: saves an **already completed** session, preserving
     * identity and everything the edit must not change — `session_id`, `started_at`,
     * `completed_at` (the session can never be reopened by an edit), `routine_id`,
     * `routine_name_snapshot`, and `created_at` are taken from the stored row. Only the
     * session name and notes are editable here (Task 5, `LIFTLOG_TASK5_PROMPT.md` §3.3).
     *
     * Throws IllegalArgumentException when the session does not exist or is not completed —
     * an edit path can never silently complete or reopen a session.
     */
    suspend fun saveCompletedSession(session: WorkoutSession): WorkoutSession
}

class RoomSessionRepository(
    private val database: LiftLogDatabase,
    private val sessionDao: SessionDao,
) : SessionRepository {

    /** Exercise lookup for target-range resolution; the DAO is created once per repository. */
    private val exerciseDao by lazy { database.exerciseDao() }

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

    /**
     * Deleting an already-missing session is a safe no-op (the SQL DELETE simply matches no
     * rows) — Task 5 deletion flows re-check existence in the UI, and this boundary never
     * throws on a missing id.
     */
    override suspend fun deleteSession(sessionId: String) {
        sessionDao.deleteSession(sessionId)
    }

    override suspend fun getSessionExercises(sessionId: String): List<SessionExercise> =
        sessionDao.getSessionExercises(sessionId).map(SessionExerciseEntity::toDomain)

    override suspend fun saveSessionExercise(sessionExercise: SessionExercise): SessionExercise {
        require(sessionExercise.exerciseOrder >= 1) { "Exercise order must be >= 1" }
        // Task 7 snapshot boundary (plan §24A.5): the three configuration snapshots are
        // IMMUTABLE per session exercise.
        // - A RETAINED row (existing id) keeps its STORED snapshots — a reorder or notes edit
        //   can never re-snapshot, and a library change never leaks into an existing session.
        // - A NEW row copies the CURRENT exercise configuration verbatim; the submitted
        //   snapshot fields are informational and always overwritten by the boundary.
        val existing = sessionDao.getSessionExerciseById(sessionExercise.sessionExerciseId)
        val snapshot = if (existing != null) {
            sessionExercise
        } else {
            val exercise = exerciseDao.getById(sessionExercise.exerciseId)
                ?: throw IllegalArgumentException(
                    "Exercise ${sessionExercise.exerciseId} does not exist",
                )
            sessionExercise.copy(
                measurementMode = exercise.measurementMode,
                loadMode = exercise.loadMode,
                weightConvention = exercise.weightConvention,
            )
        }
        val saved = snapshot.toEntity()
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
        // Set validation is keyed on the session exercise's immutable configuration snapshots —
        // never on the current library exercise. This applies to brand-new sets AND to edits
        // of historical sets alike, so a later exercise-library change can never invalidate or
        // reinterpret stored data.
        val sessionExercise = sessionDao.getSessionExerciseById(setEntry.sessionExerciseId)
            ?: throw IllegalArgumentException(
                "Session exercise ${setEntry.sessionExerciseId} does not exist",
            )
        val snapshot = sessionExercise.toDomain()
        // Completion is DERIVED at the write boundary: every write recomputes `is_completed`
        // from the logged channels under the frozen snapshot — callers cannot set it. The
        // backup/restore path inserts rows verbatim through the DAO and is not recomputed.
        val logged = setEntry.copy(
            isCompleted = isSetLogged(
                loadMode = snapshot.loadMode,
                measurementMode = snapshot.measurementMode,
                weightKg = setEntry.weightKg,
                actualReps = setEntry.actualReps,
                actualDurationSeconds = setEntry.actualDurationSeconds,
            ),
        )
        Validation.requireSetEntryForSnapshot(logged, snapshot)
        val now = System.currentTimeMillis()
        val existing = sessionDao.getSetById(logged.setId)
        val saved = logged.toEntity(
            setId = logged.setId.ifBlank { newRecordId() },
            createdAt = existing?.createdAt ?: logged.createdAt.takeIf { it > 0 } ?: now,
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
        Validation.requireSetOrdering(sets)
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        database.withTransaction {
            // Delete every existing set of this exercise, then re-insert the new order.
            getSets(sessionExerciseId).forEach { deleteSet(it.setId) }
            sets.forEach { saveSet(it.copy(sessionExerciseId = sessionExerciseId)) }
        }
    }

    override suspend fun getSetsForSession(sessionId: String): List<SetEntry> =
        sessionDao.getSetsForSession(sessionId).map(SetEntryEntity::toDomain)

    override suspend fun getRecentCompletedSessions(limit: Int): List<WorkoutSession> =
        sessionDao.getRecentCompletedSessions(limit).map(WorkoutSessionEntity::toDomain)

    // ---- Task 4 start flows ----

    override suspend fun startWorkoutFromRoutine(routineId: String, startedAt: Long): WorkoutSession {
        val routine = routineDao.getRoutineById(routineId)?.toDomain()
            ?: throw IllegalArgumentException("Routine $routineId does not exist")
        val slots = routineDao.getRoutineExercises(routineId).sortedBy { it.exerciseOrder }
        val session = WorkoutSession(
            sessionId = "",
            routineId = routine.routineId,
            routineNameSnapshot = routine.name,
            sessionName = routine.name,
            startedAt = startedAt,
            completedAt = null,
            notes = null,
            createdAt = 0L,
            updatedAt = 0L,
        )
        Validation.requireSession(session)

        val exercisesById = exerciseDao.getAll().associateBy { it.exerciseId }
        // Identities are generated before writing so each set block can be linked to the session
        // exercise it belongs to; every row is a fresh UUID (plan §10 portable identity).
        // Each new session exercise snapshots the CURRENT exercise configuration through the
        // per-slot "No weights" setting ([effectiveLoadMode]), and target ranges are resolved
        // and copied PER CHANNEL — a rep range never mixes into a duration session and vice
        // versa; REPS_AND_DURATION sessions copy both resolved ranges.
        val planned = slots.mapIndexed { index, slot ->
            val exercise = exercisesById[slot.exerciseId]
                ?: throw IllegalArgumentException("Routine slot references unknown exercise ${slot.exerciseId}")
            val effectiveLoad = effectiveLoadMode(exercise.loadMode, slot.noWeights)
            val effectiveConvention = effectiveWeightConvention(
                effectiveLoad,
                exercise.weightConvention,
            )
            val (repMin, repMax) = resolveTargetRepRange(
                overrideMin = slot.defaultRepMin,
                overrideMax = slot.defaultRepMax,
                exerciseDefaultMin = exercise.defaultRepMin,
                exerciseDefaultMax = exercise.defaultRepMax,
            )
            val (durationMin, durationMax) = resolveTargetDurationRange(
                overrideMin = slot.defaultDurationMinSeconds,
                overrideMax = slot.defaultDurationMaxSeconds,
                exerciseDefaultMin = exercise.defaultDurationMinSeconds,
                exerciseDefaultMax = exercise.defaultDurationMaxSeconds,
            )
            SessionExercise(
                sessionExerciseId = newRecordId(),
                sessionId = "",
                exerciseId = slot.exerciseId,
                exerciseOrder = index + 1,
                notes = null,
                measurementMode = exercise.measurementMode,
                loadMode = effectiveLoad,
                weightConvention = effectiveConvention,
                // The slot's planned rest travels into the session; a slot without rest
                // plans none.
                restSeconds = slot.defaultRestSeconds,
            ) to (1..slot.targetSets).map { setNumber ->
                SetEntry(
                    setId = newRecordId(),
                    sessionExerciseId = "",
                    setNumber = setNumber,
                    // A new session starts empty: no invented weight, reps, durations, RIR, or
                    // completion. Targets are plan data and are copied per channel.
                    weightKg = null,
                    actualReps = null,
                    targetRepMin = if (exercise.measurementMode.showsReps) repMin else null,
                    targetRepMax = if (exercise.measurementMode.showsReps) repMax else null,
                    targetDurationMinSeconds =
                        if (exercise.measurementMode.showsDuration) durationMin else null,
                    targetDurationMaxSeconds =
                        if (exercise.measurementMode.showsDuration) durationMax else null,
                    isWarmup = false,
                    isCompleted = false,
                    rir = null,
                    createdAt = 0L,
                    updatedAt = 0L,
                )
            }
        }

        return database.withTransaction {
            requireNoActiveSession()
            val savedSession = saveSession(session)
            planned.forEach { (exercise, sets) ->
                // The start flow writes its OWN snapshots (the routine slot's no-weights
                // choice is already folded into them), so the exercise rows are inserted
                // verbatim instead of re-snapshotting through saveSessionExercise.
                val savedExercise = saveSessionExerciseVerbatim(
                    exercise.copy(sessionId = savedSession.sessionId),
                )
                sets.forEach { saveSet(it.copy(sessionExerciseId = savedExercise.sessionExerciseId)) }
            }
            savedSession
        }
    }

    override suspend fun startEmptyWorkout(sessionName: String, startedAt: Long): WorkoutSession {
        val session = WorkoutSession(
            sessionId = "",
            routineId = null,
            routineNameSnapshot = null,
            sessionName = sessionName,
            startedAt = startedAt,
            completedAt = null,
            notes = null,
            createdAt = 0L,
            updatedAt = 0L,
        )
        Validation.requireSession(session)
        return database.withTransaction {
            requireNoActiveSession()
            saveSession(session)
        }
    }

    override suspend fun startWorkoutFromPreviousSession(
        sourceSessionId: String,
        startedAt: Long,
        sessionName: String?,
    ): WorkoutSession {
        val source = getSessionOrThrow(sourceSessionId)
        val sourceExercises = sessionDao.getSessionExercises(sourceSessionId)
        val sourceSetsByExercise = sourceExercises.associate { exercise ->
            exercise.sessionExerciseId to sessionDao
                .getSetsForSessionExercise(exercise.sessionExerciseId)
        }
        val now = System.currentTimeMillis()

        return database.withTransaction {
            requireNoActiveSession()
            val created = saveSession(
                WorkoutSession(
                    sessionId = "",
                    // A previous session is not a routine selection: provenance stays null.
                    routineId = null,
                    routineNameSnapshot = null,
                    sessionName = (sessionName ?: source.sessionName).trim(),
                    startedAt = startedAt,
                    completedAt = null,
                    notes = null,
                    createdAt = 0L,
                    updatedAt = 0L,
                )
            )
            sourceExercises.forEachIndexed { index, sourceExercise ->
                // Repeat-previous CARRIES THE SOURCE SESSION EXERCISE'S configuration
                // snapshots — not the current library configuration — so a "No weights"
                // choice (or any snapshot the source session recorded) persists into the new
                // session. Suggestions are filtered through that frozen configuration so the
                // copied plan is always valid under it: weight only when the load mode
                // records external load, rep targets only in rep-capable modes, duration
                // targets only in duration-capable modes. Results (reps, durations, RIR,
                // completion) are never copied — a completed source set must not look
                // completed today.
                val sessionExercise = saveSessionExerciseVerbatim(
                    SessionExercise(
                        sessionExerciseId = "",
                        sessionId = created.sessionId,
                        exerciseId = sourceExercise.exerciseId,
                        exerciseOrder = index + 1,
                        // Commentary about the previous session is not copied into the new one.
                        notes = null,
                        measurementMode = sourceExercise.measurementMode,
                        loadMode = sourceExercise.loadMode,
                        weightConvention = sourceExercise.weightConvention,
                        // The recorded rest plan travels with the copied configuration.
                        restSeconds = sourceExercise.restSeconds,
                    )
                )
                val sourceSets = sourceSetsByExercise[sourceExercise.sessionExerciseId].orEmpty()
                    .sortedBy { it.setNumber }
                sourceSets.forEachIndexed { setIndex, sourceSet ->
                    val copiesWeight = sessionExercise.loadMode.allowsExternalWeight
                    saveSet(
                        SetEntry(
                            setId = "",
                            sessionExerciseId = sessionExercise.sessionExerciseId,
                            setNumber = setIndex + 1,
                            // Suggestions only: load and plan carry over, results do not. The
                            // entered unit travels with the copied weight suggestion.
                            weightKg = if (copiesWeight) sourceSet.weightKg else null,
                            weightUnit = if (copiesWeight) sourceSet.weightUnit else null,
                            actualReps = null,
                            targetRepMin = if (sessionExercise.measurementMode.showsReps) {
                                sourceSet.targetRepMin
                            } else {
                                null
                            },
                            targetRepMax = if (sessionExercise.measurementMode.showsReps) {
                                sourceSet.targetRepMax
                            } else {
                                null
                            },
                            targetDurationMinSeconds =
                                if (sessionExercise.measurementMode.showsDuration) {
                                    sourceSet.targetDurationMinSeconds
                                } else {
                                    null
                                },
                            targetDurationMaxSeconds =
                                if (sessionExercise.measurementMode.showsDuration) {
                                    sourceSet.targetDurationMaxSeconds
                                } else {
                                    null
                                },
                            isWarmup = sourceSet.isWarmup,
                            isCompleted = false,
                            rir = null,
                            createdAt = 0L,
                            updatedAt = 0L,
                        )
                    )
                }
            }
            created
        }
    }

    // ---- Task 4 in-session management ----

    override suspend fun addExercise(sessionId: String, exerciseId: String): SessionExercise {
        val session = getSessionOrThrow(sessionId)
        if (exerciseDao.getById(exerciseId) == null) {
            throw IllegalArgumentException("Exercise $exerciseId does not exist")
        }
        val order = sessionDao.getSessionExercises(sessionId).size + 1
        return saveSessionExercise(
            SessionExercise(
                sessionExerciseId = "",
                sessionId = session.sessionId,
                exerciseId = exerciseId,
                exerciseOrder = order,
                notes = null,
            ),
        )
    }

    override suspend fun addExerciseWithSets(
        sessionId: String,
        exerciseId: String,
        plan: ExerciseSetupPlan,
    ): SessionExercise {
        val session = getSessionOrThrow(sessionId)
        val exercise = exerciseDao.getById(exerciseId)?.toDomain()
            ?: throw IllegalArgumentException("Exercise $exerciseId does not exist")
        val order = sessionDao.getSessionExercises(sessionId).size + 1
        return database.withTransaction {
            val savedExercise = saveSessionExercise(
                SessionExercise(
                    sessionExerciseId = "",
                    sessionId = session.sessionId,
                    exerciseId = exerciseId,
                    exerciseOrder = order,
                    notes = null,
                ),
            )
            // Targets resolve through the SAME precedence as a routine start (plan value wins,
            // then the exercise default) and respect the frozen measurement snapshot.
            val targets = plan.resolveTargets(exercise, savedExercise.measurementMode)
            (1..plan.setCount).forEach { setNumber ->
                saveSet(
                    SetEntry(
                        setId = "",
                        sessionExerciseId = savedExercise.sessionExerciseId,
                        setNumber = setNumber,
                        weightKg = null,
                        actualReps = null,
                        targetRepMin = targets.targetRepMin,
                        targetRepMax = targets.targetRepMax,
                        targetDurationMinSeconds = targets.targetDurationMinSeconds,
                        targetDurationMaxSeconds = targets.targetDurationMaxSeconds,
                        isWarmup = false,
                        isCompleted = false,
                        rir = null,
                        createdAt = 0L,
                        updatedAt = 0L,
                    ),
                )
            }
            savedExercise
        }
    }

    override suspend fun replaceSessionExercises(
        sessionId: String,
        exercises: List<SessionExercise>,
    ) {
        Validation.requireSessionExerciseOrdering(exercises)
        exercises.forEach { require(it.exerciseId.isNotBlank()) }
        val submittedIds = exercises.map { it.sessionExerciseId }.filter { it.isNotBlank() }
        require(submittedIds.distinct().size == submittedIds.size) {
            "A session exercise id may appear at most once"
        }
        getSessionOrThrow(sessionId)
        database.withTransaction {
            val existing = sessionDao.getSessionExercises(sessionId)
            val existingById = existing.associateBy { it.sessionExerciseId }
            // Ownership validation before any write (corrective review §5): a submitted row must
            // either reuse a row of THIS session — and a retained row keeps its exercise, it is
            // reordered, not reassigned — or be an explicit add (blank id) of a known exercise.
            // Foreign row ids are rejected, never silently repaired.
            exercises.forEach { submitted ->
                val retained = existingById[submitted.sessionExerciseId]
                when {
                    retained != null -> require(retained.exerciseId == submitted.exerciseId) {
                        "Session exercise ${submitted.sessionExerciseId} cannot change its " +
                            "exercise while retained"
                    }
                    submitted.sessionExerciseId.isNotBlank() -> throw IllegalArgumentException(
                        "Session exercise ${submitted.sessionExerciseId} does not belong to session $sessionId",
                    )
                    else -> require(exerciseDao.getById(submitted.exerciseId) != null) {
                        "Exercise ${submitted.exerciseId} does not exist"
                    }
                }
            }
            // Retained rows are updated IN PLACE. Room's upsert inserts and falls back to a
            // plain UPDATE on primary-key conflict (verified in the generated SessionDao_Impl —
            // never a delete), so the row keeps its id and its CASCADE-owned set rows are never
            // touched. This is what makes a reorder lossless (corrective review Finding A).
            exercises.forEach { exercise ->
                saveSessionExercise(exercise.copy(sessionId = sessionId))
            }
            // Only rows the submission omits were explicitly removed; their sets CASCADE with
            // them, and nothing else is destroyed.
            existing.forEach { row ->
                if (row.sessionExerciseId !in submittedIds) {
                    deleteSessionExercise(row.sessionExerciseId)
                }
            }
        }
    }

    override suspend fun deleteExercise(sessionExerciseId: String) {
        sessionDao.deleteSessionExercise(sessionExerciseId)
    }

    override suspend fun appendSet(sessionExerciseId: String): SetEntry {
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?.toDomain()
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        val existing = getSets(sessionExerciseId).sortedBy { it.setNumber }
        val last = existing.lastOrNull()
        // Working-set prefill: the new set starts with the previous WORKING set's weight when
        // the exercise records external weight (warm-ups ramp and never prefill). A prefilled
        // weight alone never logs a set — reps stay required.
        val previousWorking = existing.lastOrNull { !it.isWarmup }
        val created = saveSet(
            SetEntry(
                setId = "",
                sessionExerciseId = sessionExerciseId,
                setNumber = (existing.maxOfOrNull { it.setNumber } ?: 0) + 1,
                // The plan carries over so a newly added set is not target-less; the result does
                // not. Targets are inherited PER CHANNEL — the frozen snapshot decides which
                // channels this session exercise records. The entered unit inherits from the
                // preceding set (null falls back to the global preference at the UI boundary).
                weightKg = appendedSetWeightKg(sessionExercise.loadMode, previousWorking),
                weightUnit = last?.weightUnit,
                actualReps = null,
                targetRepMin = if (sessionExercise.measurementMode.showsReps) {
                    last?.targetRepMin
                } else {
                    null
                },
                targetRepMax = if (sessionExercise.measurementMode.showsReps) {
                    last?.targetRepMax
                } else {
                    null
                },
                targetDurationMinSeconds =
                    if (sessionExercise.measurementMode.showsDuration) {
                        last?.targetDurationMinSeconds
                    } else {
                        null
                    },
                targetDurationMaxSeconds =
                    if (sessionExercise.measurementMode.showsDuration) {
                        last?.targetDurationMaxSeconds
                    } else {
                        null
                    },
                isWarmup = false,
                isCompleted = false,
                rir = null,
                createdAt = 0L,
                updatedAt = 0L,
            )
        )
        return created
    }

    override suspend fun appendWarmUpSet(sessionExerciseId: String): SetEntry {
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?.toDomain()
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        val existing = getSets(sessionExerciseId).sortedBy { it.setNumber }
        // The insertion point is the end of the LEADING warm-up block — the first working set
        // and everything after it shift down untouched.
        val insertionIndex = existing.takeWhile { it.isWarmup }.size
        // The plan (targets) and entered unit inherit from the set the new warm-up follows:
        // the last warm-up when the block is non-empty, otherwise the first working set.
        val preceding = existing.getOrNull(insertionIndex - 1) ?: existing.firstOrNull()
        val warmUp = SetEntry(
            setId = "",
            sessionExerciseId = sessionExerciseId,
            setNumber = insertionIndex + 1, // provisional; renumbered below
            weightKg = null,
            weightUnit = preceding?.weightUnit,
            actualReps = null,
            targetRepMin = if (sessionExercise.measurementMode.showsReps) {
                preceding?.targetRepMin
            } else {
                null
            },
            targetRepMax = if (sessionExercise.measurementMode.showsReps) {
                preceding?.targetRepMax
            } else {
                null
            },
            targetDurationMinSeconds =
                if (sessionExercise.measurementMode.showsDuration) {
                    preceding?.targetDurationMinSeconds
                } else {
                    null
                },
            targetDurationMaxSeconds =
                if (sessionExercise.measurementMode.showsDuration) {
                    preceding?.targetDurationMaxSeconds
                } else {
                    null
                },
            isWarmup = true,
            isCompleted = false,
            rir = null,
            createdAt = 0L,
            updatedAt = 0L,
        )
        val reordered = existing.toMutableList()
            .also { it.add(insertionIndex, warmUp) }
            .mapIndexed { index, set -> set.copy(setNumber = index + 1) }
        replaceSets(sessionExerciseId, reordered)
        return getSets(sessionExerciseId).first { it.setNumber == insertionIndex + 1 }
    }

    override suspend fun setExerciseNoWeights(
        sessionExerciseId: String,
        noWeights: Boolean,
    ) {
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?.toDomain()
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        val exercise = exerciseDao.getById(sessionExercise.exerciseId)
            ?: throw IllegalArgumentException(
                "Exercise ${sessionExercise.exerciseId} does not exist",
            )
        val effectiveLoad = effectiveLoadMode(exercise.loadMode, noWeights)
        val effectiveConvention = effectiveWeightConvention(effectiveLoad, exercise.weightConvention)
        database.withTransaction {
            sessionDao.upsertSessionExercise(
                sessionExercise.copy(
                    loadMode = effectiveLoad,
                    weightConvention = effectiveConvention,
                ).toEntity()
            )
            if (noWeights) {
                // The validation boundary rejects weights under a no-load snapshot, so the
                // stored weights (and their entered units) are cleared with the switch.
                getSets(sessionExerciseId)
                    .filter { it.weightKg != null || it.weightUnit != null }
                    .forEach { set -> saveSet(set.copy(weightKg = null, weightUnit = null)) }
            }
        }
    }

    override suspend fun applyExerciseAdjustments(
        sessionExerciseId: String,
        plan: ExerciseAdjustPlan,
    ) {
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?.toDomain()
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        val exercise = exerciseDao.getById(sessionExercise.exerciseId)
            ?: throw IllegalArgumentException(
                "Exercise ${sessionExercise.exerciseId} does not exist",
            )
        database.withTransaction {
            var sets = getSets(sessionExerciseId).sortedBy { it.setNumber }
            // 1) Working-set count: append (with the shared values when every working set
            // agrees) or remove the LAST working sets. Warm-ups are never touched; the count
            // never drops below 1.
            plan.workingSetCount?.let { targetCount ->
                require(targetCount >= 1) { "At least 1 working set" }
                val working = sets.filterNot { it.isWarmup }
                if (targetCount > working.size) {
                    val weightPairs = working.map { it.weightKg to it.weightUnit }
                    val commonWeight = weightPairs.firstOrNull()?.takeIf { shared ->
                        weightPairs.all { it == shared } && shared.first != null
                    }
                    val commonReps = working.map { it.actualReps }.firstOrNull()
                        ?.takeIf { value -> working.all { it.actualReps == value } }
                    val commonDuration = working.map { it.actualDurationSeconds }.firstOrNull()
                        ?.takeIf { value -> working.all { it.actualDurationSeconds == value } }
                    repeat(targetCount - working.size) {
                        val previousWorking = sets.lastOrNull { !it.isWarmup }
                        val last = sets.lastOrNull()
                        saveSet(
                            SetEntry(
                                setId = "",
                                sessionExerciseId = sessionExerciseId,
                                setNumber = (sets.maxOfOrNull { it.setNumber } ?: 0) + 1,
                                // The plan carries over (the append rule); the shared VALUES
                                // apply per channel when every working set agrees, so the new
                                // set is logged like the others — otherwise it stays unlogged
                                // with the previous working set's weight prefilled.
                                weightKg = commonWeight?.first
                                    ?: appendedSetWeightKg(sessionExercise.loadMode, previousWorking),
                                weightUnit = commonWeight?.second ?: last?.weightUnit,
                                actualReps = commonReps,
                                targetRepMin =
                                    if (sessionExercise.measurementMode.showsReps) last?.targetRepMin else null,
                                targetRepMax =
                                    if (sessionExercise.measurementMode.showsReps) last?.targetRepMax else null,
                                actualDurationSeconds = commonDuration,
                                targetDurationMinSeconds =
                                    if (sessionExercise.measurementMode.showsDuration) {
                                        last?.targetDurationMinSeconds
                                    } else {
                                        null
                                    },
                                targetDurationMaxSeconds =
                                    if (sessionExercise.measurementMode.showsDuration) {
                                        last?.targetDurationMaxSeconds
                                    } else {
                                        null
                                    },
                                isWarmup = false,
                                isCompleted = false,
                                rir = null,
                                createdAt = 0L,
                                updatedAt = 0L,
                            ),
                        )
                        sets = getSets(sessionExerciseId).sortedBy { it.setNumber }
                    }
                } else if (targetCount < working.size) {
                    val removable = minOf(working.size - targetCount, working.size - 1)
                    val removedIds = working.takeLast(removable).map { it.setId }.toSet()
                    sets.filter { it.setId in removedIds }.forEach { deleteSet(it.setId) }
                    val remaining = sets.filterNot { it.setId in removedIds }
                        .mapIndexed { index, set -> set.copy(setNumber = index + 1) }
                    remaining.forEach { saveSet(it) }
                    Validation.requireSetOrdering(remaining)
                }
            }
            // 2) Target ranges: every working set of the resulting list; warm-ups keep theirs.
            // Both channels are written in ONE pass per set so neither clobbers the other.
            // Each saveSet re-validates through the frozen snapshot boundary.
            sets = getSets(sessionExerciseId).sortedBy { it.setNumber }
            val repTarget = plan.repTarget?.takeIf { sessionExercise.measurementMode.showsReps }
            val durationTarget =
                plan.durationTarget?.takeIf { sessionExercise.measurementMode.showsDuration }
            if (repTarget != null || durationTarget != null) {
                sets.filterNot { it.isWarmup }.forEach { set ->
                    saveSet(
                        set.copy(
                            targetRepMin = if (repTarget != null) repTarget.min else set.targetRepMin,
                            targetRepMax = if (repTarget != null) repTarget.max else set.targetRepMax,
                            targetDurationMinSeconds =
                                if (durationTarget != null) durationTarget.min else set.targetDurationMinSeconds,
                            targetDurationMaxSeconds =
                                if (durationTarget != null) durationTarget.max else set.targetDurationMaxSeconds,
                        ),
                    )
                }
            }
            // 3) No weights: the snapshot switch and the weight clearing, after the set
            // changes so appended weights validate under the previous load mode first.
            // 4) Rest between sets: stored-only on the session exercise — never interpreted
            // by a timer. Both aspects land in ONE upsert so neither overwrites the other.
            var snapshot = sessionExercise
            var snapshotChanged = false
            plan.noWeights?.let { noWeights ->
                val effectiveLoad = effectiveLoadMode(exercise.loadMode, noWeights)
                val effectiveConvention =
                    effectiveWeightConvention(effectiveLoad, exercise.weightConvention)
                snapshot = snapshot.copy(
                    loadMode = effectiveLoad,
                    weightConvention = effectiveConvention,
                )
                snapshotChanged = true
                if (noWeights) {
                    getSets(sessionExerciseId)
                        .filter { it.weightKg != null || it.weightUnit != null }
                        .forEach { set -> saveSet(set.copy(weightKg = null, weightUnit = null)) }
                }
            }
            if (plan.restCleared) {
                snapshot = snapshot.copy(restSeconds = null)
                snapshotChanged = true
            } else {
                plan.restSeconds?.let { rest ->
                    require(rest >= 0) { "Rest seconds cannot be negative" }
                    snapshot = snapshot.copy(restSeconds = rest)
                    snapshotChanged = true
                }
            }
            if (snapshotChanged) {
                sessionDao.upsertSessionExercise(snapshot.toEntity())
            }
        }
    }

    /**
     * Writes a session exercise with the SUBMITTED configuration snapshots verbatim — the
     * start flows (routine start with its no-weights slots, repeat-previous carrying the
     * source session's snapshot) own their snapshots and must not be re-derived from the
     * library. Identity, ownership, and ordering rules of [saveSessionExercise] still apply;
     * only the snapshot-copy step is skipped.
     */
    private suspend fun saveSessionExerciseVerbatim(sessionExercise: SessionExercise): SessionExercise {
        require(sessionExercise.exerciseOrder >= 1) { "Exercise order must be >= 1" }
        require(exerciseDao.getById(sessionExercise.exerciseId) != null) {
            "Exercise ${sessionExercise.exerciseId} does not exist"
        }
        val saved = sessionExercise.toEntity()
        sessionDao.upsertSessionExercise(saved)
        return saved.toDomain()
    }

    override suspend fun removeSet(sessionExerciseId: String, setId: String) {
        database.withTransaction {
            val remaining = getSets(sessionExerciseId)
                .filterNot { it.setId == setId }
                .sortedBy { it.setNumber }
                .mapIndexed { index, set -> set.copy(setNumber = index + 1) }
            deleteSet(setId)
            remaining.forEach { saveSet(it) }
            Validation.requireSetOrdering(remaining)
        }
    }

    override suspend fun prefillFromPrevious(
        sessionExerciseId: String,
        previous: List<SetEntry>,
    ): List<SetEntry> {
        val sessionExercise = sessionDao.getSessionExerciseById(sessionExerciseId)
            ?.toDomain()
            ?: throw IllegalArgumentException("Session exercise $sessionExerciseId does not exist")
        val existing = getSets(sessionExerciseId).sortedBy { it.setNumber }
        val merged = prefillSets(
            sessionExerciseId = sessionExerciseId,
            existing = existing,
            previous = previous.sortedBy { it.setNumber },
            // Task 7: prefill copies duration PLAN data (targets) under the frozen snapshot
            // modes and never actual durations — the existing plan-vs-results rule extended
            // verbatim (plan §24A.6).
            measurementMode = sessionExercise.measurementMode,
            allowsExternalWeight = sessionExercise.loadMode.allowsExternalWeight,
        )
        replaceSets(sessionExerciseId, merged)
        return getSets(sessionExerciseId)
    }

    override suspend fun getPreviousPerformance(
        exerciseId: String,
        excludeSessionId: String,
    ): PreviousPerformance? {
        val session = sessionDao.getMostRecentCompletedSessionForExercise(exerciseId, excludeSessionId)
            ?: return null
        val sets = sessionDao.getSetsForSessionExercise(
            sessionDao.getSessionExercises(session.sessionId)
                .firstOrNull { it.exerciseId == exerciseId }
                ?.sessionExerciseId
                ?: return null,
        ).map(SetEntryEntity::toDomain)
        return PreviousPerformance(
            sessionId = session.sessionId,
            sessionName = session.sessionName,
            startedAt = session.startedAt,
            completedAt = requireNotNull(session.completedAt),
            exerciseId = exerciseId,
            sets = sets,
        )
    }

    // ---- Task 5: history list + historical-edit boundary ----

    override fun observeCompletedHistory(): Flow<List<CompletedSessionSummary>> =
        sessionDao.observeCompletedSessionSummaries().map { rows -> rows.map(::toSummary) }

    override fun observeLatestCompletedHistory(): Flow<CompletedSessionSummary?> =
        sessionDao.observeLatestCompletedSessionSummary().map { row -> row?.let(::toSummary) }

    override suspend fun saveCompletedSession(session: WorkoutSession): WorkoutSession {
        val stored = sessionDao.getSessionById(session.sessionId)?.toDomain()
            ?: throw IllegalArgumentException("Session ${session.sessionId} does not exist")
        require(stored.completedAt != null) {
            "Session ${session.sessionId} is not completed — it cannot be edited as history"
        }
        // Identity, lifecycle timestamps, and routine provenance are frozen: an edit can never
        // reopen the session, move its timestamps, or re-point its provenance (plan §7.4/§9.1).
        val editable = session.copy(
            startedAt = stored.startedAt,
            completedAt = stored.completedAt,
            routineId = stored.routineId,
            routineNameSnapshot = stored.routineNameSnapshot,
            createdAt = stored.createdAt,
        )
        Validation.requireSession(editable)
        val saved = editable.toEntity(updatedAt = System.currentTimeMillis())
        sessionDao.upsertSession(saved)
        return saved.toDomain()
    }

    private fun toSummary(row: CompletedSessionSummaryRow) = CompletedSessionSummary(
        sessionId = row.sessionId,
        sessionName = row.sessionName,
        startedAt = row.startedAt,
        completedAt = row.completedAt,
        routineNameSnapshot = row.routineNameSnapshot,
        exerciseCount = row.exerciseCount,
        totalSetCount = row.totalSetCount,
        completedSetCount = row.completedSetCount,
    )

    /** Routine read access for the start-from-routine flow (routines are only ever read here). */
    private val routineDao: RoutineDao by lazy { database.routineDao() }

    private suspend fun getSessionOrThrow(sessionId: String): WorkoutSession =
        sessionDao.getSessionById(sessionId)?.toDomain()
            ?: throw IllegalArgumentException("Session $sessionId does not exist")

    /**
     * One-active-workout policy (plan §7.2): at most one unfinished session may exist. Called
     * inside each start flow's transaction — Room serializes `withTransaction` blocks on a
     * single transaction executor, so the check-and-insert is atomic and two concurrent starts
     * cannot both win (corrective review Finding C). The UI's pre-check and in-flight guard are
     * convenience only; this is the enforcement boundary.
     */
    private suspend fun requireNoActiveSession() {
        val active = sessionDao.getInProgressSession()
        if (active != null) {
            throw ActiveSessionConflictException(active.toDomain())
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
    measurementMode = measurementMode,
    loadMode = loadMode,
    weightConvention = weightConvention,
    restSeconds = restSeconds,
)

internal fun SessionExercise.toEntity(): SessionExerciseEntity = SessionExerciseEntity(
    sessionExerciseId = sessionExerciseId.ifBlank { newRecordId() },
    sessionId = sessionId,
    exerciseId = exerciseId,
    exerciseOrder = exerciseOrder,
    notes = notes,
    measurementMode = measurementMode,
    loadMode = loadMode,
    weightConvention = weightConvention,
    restSeconds = restSeconds,
)

internal fun SetEntryEntity.toDomain(): SetEntry = SetEntry(
    setId = setId,
    sessionExerciseId = sessionExerciseId,
    setNumber = setNumber,
    weightKg = weightKg,
    weightUnit = weightUnit,
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    actualDurationSeconds = actualDurationSeconds,
    targetDurationMinSeconds = targetDurationMinSeconds,
    targetDurationMaxSeconds = targetDurationMaxSeconds,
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
    weightUnit = weightUnit,
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    actualDurationSeconds = actualDurationSeconds,
    targetDurationMinSeconds = targetDurationMinSeconds,
    targetDurationMaxSeconds = targetDurationMaxSeconds,
    isWarmup = isWarmup,
    isCompleted = isCompleted,
    rir = rir,
    createdAt = createdAt,
    updatedAt = updatedAt,
)