package com.liftlog.app.data.repo

import androidx.room.withTransaction
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.dao.RoutineDao
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.newRecordId

/**
 * Routine CRUD boundary (ARCHITECTURE.md §6). Routines are templates; sessions reference
 * them provenance-only (no FK), so routine deletion never mutates history (plan §6.3/§10).
 */
interface RoutineRepository {

    suspend fun getRoutines(): List<WorkoutRoutine>

    suspend fun getRoutine(routineId: String): WorkoutRoutine?

    /** Insert-or-update; validates, assigns ID when blank, owns created_at/updated_at. */
    suspend fun saveRoutine(routine: WorkoutRoutine): WorkoutRoutine

    /**
     * Duplicates a routine as a genuinely independent copy: a NEW routine UUID and NEW
     * `routine_exercise` UUIDs, with the source's name (+" (copy)"), exercise order, and
     * per-exercise defaults (target sets, rep range, rest seconds) copied verbatim. The
     * routine row and its slot rows are inserted in ONE transaction. Throws
     * IllegalArgumentException when [routineId] does not exist.
     */
    suspend fun duplicateRoutine(routineId: String): WorkoutRoutine

    /** Deletes the routine; its `routine_exercises` rows CASCADE via the foreign key. */
    suspend fun deleteRoutine(routineId: String)

    suspend fun getRoutineExercises(routineId: String): List<RoutineExercise>

    /**
     * Replaces the routine's exercise slots atomically (delete + insert in one transaction).
     * A failure anywhere leaves the previous slot set untouched.
     */
    suspend fun replaceRoutineExercises(routineId: String, exercises: List<RoutineExercise>)

    /**
     * Creates a routine together with its exercise slots in ONE transaction (Task 3 routine
     * editor). Assigns a fresh UUID regardless of the incoming [routine]'s id; any failure
     * (including an invalid exercise FK) rolls the whole create back — no partial routine.
     */
    suspend fun createRoutineWithExercises(
        routine: WorkoutRoutine,
        exercises: List<RoutineExercise>,
    ): WorkoutRoutine

    /**
     * Atomically updates an existing routine's metadata AND replaces its exercise slots in
     * ONE transaction (Task 3 routine editor save). Keeps created_at; refreshes updated_at.
     * Throws IllegalArgumentException when [routine] does not reference an existing routine.
     */
    suspend fun saveRoutineWithExercises(
        routine: WorkoutRoutine,
        exercises: List<RoutineExercise>,
    )
}

class RoomRoutineRepository(
    private val database: LiftLogDatabase,
    private val routineDao: RoutineDao,
) : RoutineRepository {

    override suspend fun getRoutines(): List<WorkoutRoutine> =
        routineDao.getAllRoutines().map(WorkoutRoutineEntity::toDomain)

    override suspend fun getRoutine(routineId: String): WorkoutRoutine? =
        routineDao.getRoutineById(routineId)?.toDomain()

    override suspend fun saveRoutine(routine: WorkoutRoutine): WorkoutRoutine {
        Validation.requireRoutine(routine)
        val now = System.currentTimeMillis()
        val existing = routineDao.getRoutineById(routine.routineId)
        val saved = routine.toEntity(
            routineId = routine.routineId.ifBlank { newRecordId() },
            createdAt = existing?.createdAt ?: routine.createdAt.takeIf { it > 0 } ?: now,
            updatedAt = now,
        )
        routineDao.upsertRoutine(saved)
        return saved.toDomain()
    }

    override suspend fun duplicateRoutine(routineId: String): WorkoutRoutine {
        val source = routineDao.getRoutineById(routineId)
            ?: throw IllegalArgumentException("Routine $routineId does not exist")
        val sourceSlots = routineDao.getRoutineExercises(routineId)
        val now = System.currentTimeMillis()
        val copy = source.toDomain().copy(
            routineId = newRecordId(),
            name = "${source.name} (copy)",
            createdAt = now,
            updatedAt = now,
        )
        Validation.requireRoutine(copy)
        val copySlots = sourceSlots.map { slot ->
            slot.toDomain().copy(
                routineExerciseId = newRecordId(),
                routineId = copy.routineId,
            ).also(Validation::requireRoutineExercise)
        }
        database.withTransaction {
            routineDao.upsertRoutine(copy.toEntity())
            routineDao.insertRoutineExercises(copySlots.map { it.toEntity() })
        }
        return copy
    }

    override suspend fun deleteRoutine(routineId: String) {
        routineDao.deleteRoutine(routineId)
    }

    override suspend fun getRoutineExercises(routineId: String): List<RoutineExercise> =
        routineDao.getRoutineExercises(routineId).map(RoutineExerciseEntity::toDomain)

    override suspend fun replaceRoutineExercises(
        routineId: String,
        exercises: List<RoutineExercise>,
    ) {
        exercises.forEach(Validation::requireRoutineExercise)
        val routine = routineDao.getRoutineById(routineId)
            ?: throw IllegalArgumentException("Routine $routineId does not exist")
        database.withTransaction {
            routineDao.deleteRoutineExercises(routineId)
            routineDao.insertRoutineExercises(
                exercises.map { it.toEntity(routineId = routineId) },
            )
        }
    }

    override suspend fun createRoutineWithExercises(
        routine: WorkoutRoutine,
        exercises: List<RoutineExercise>,
    ): WorkoutRoutine {
        Validation.requireRoutine(routine)
        exercises.forEach(Validation::requireRoutineExercise)
        val now = System.currentTimeMillis()
        val created = routine.toEntity(
            routineId = newRecordId(),
            createdAt = now,
            updatedAt = now,
        )
        database.withTransaction {
            routineDao.upsertRoutine(created)
            routineDao.insertRoutineExercises(
                exercises.map { it.toEntity(routineId = created.routineId) },
            )
        }
        return created.toDomain()
    }

    override suspend fun saveRoutineWithExercises(
        routine: WorkoutRoutine,
        exercises: List<RoutineExercise>,
    ) {
        Validation.requireRoutine(routine)
        exercises.forEach(Validation::requireRoutineExercise)
        val existing = routineDao.getRoutineById(routine.routineId)
            ?: throw IllegalArgumentException("Routine ${routine.routineId} does not exist")
        val now = System.currentTimeMillis()
        val saved = routine.toEntity(createdAt = existing.createdAt, updatedAt = now)
        database.withTransaction {
            routineDao.upsertRoutine(saved)
            routineDao.deleteRoutineExercises(saved.routineId)
            routineDao.insertRoutineExercises(
                exercises.map { it.toEntity(routineId = saved.routineId) },
            )
        }
    }
}

internal fun WorkoutRoutineEntity.toDomain(): WorkoutRoutine = WorkoutRoutine(
    routineId = routineId,
    name = name,
    description = description,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun WorkoutRoutine.toEntity(
    routineId: String = this.routineId,
    createdAt: Long = this.createdAt,
    updatedAt: Long = this.updatedAt,
): WorkoutRoutineEntity = WorkoutRoutineEntity(
    routineId = routineId,
    name = name,
    description = description,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun RoutineExerciseEntity.toDomain(): RoutineExercise = RoutineExercise(
    routineExerciseId = routineExerciseId,
    routineId = routineId,
    exerciseId = exerciseId,
    exerciseOrder = exerciseOrder,
    targetSets = targetSets,
    noWeights = noWeights,
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    defaultDurationMinSeconds = defaultDurationMinSeconds,
    defaultDurationMaxSeconds = defaultDurationMaxSeconds,
    defaultRestSeconds = defaultRestSeconds,
)

internal fun RoutineExercise.toEntity(routineId: String = this.routineId): RoutineExerciseEntity =
    RoutineExerciseEntity(
        routineExerciseId = routineExerciseId.ifBlank { newRecordId() },
        routineId = routineId,
        exerciseId = exerciseId,
        exerciseOrder = exerciseOrder,
        targetSets = targetSets,
        noWeights = noWeights,
        defaultRepMin = defaultRepMin,
        defaultRepMax = defaultRepMax,
        defaultDurationMinSeconds = defaultDurationMinSeconds,
        defaultDurationMaxSeconds = defaultDurationMaxSeconds,
        defaultRestSeconds = defaultRestSeconds,
    )