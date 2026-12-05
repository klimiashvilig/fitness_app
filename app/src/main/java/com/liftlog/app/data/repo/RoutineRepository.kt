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

    /** Deletes the routine; its `routine_exercises` rows CASCADE via the foreign key. */
    suspend fun deleteRoutine(routineId: String)

    suspend fun getRoutineExercises(routineId: String): List<RoutineExercise>

    /**
     * Replaces the routine's exercise slots atomically (delete + insert in one transaction).
     * A failure anywhere leaves the previous slot set untouched.
     */
    suspend fun replaceRoutineExercises(routineId: String, exercises: List<RoutineExercise>)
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
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    defaultRestSeconds = defaultRestSeconds,
)

internal fun RoutineExercise.toEntity(routineId: String = this.routineId): RoutineExerciseEntity =
    RoutineExerciseEntity(
        routineExerciseId = routineExerciseId.ifBlank { newRecordId() },
        routineId = routineId,
        exerciseId = exerciseId,
        exerciseOrder = exerciseOrder,
        targetSets = targetSets,
        defaultRepMin = defaultRepMin,
        defaultRepMax = defaultRepMax,
        defaultRestSeconds = defaultRestSeconds,
    )