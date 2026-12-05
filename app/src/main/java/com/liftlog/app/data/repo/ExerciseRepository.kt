package com.liftlog.app.data.repo

import com.liftlog.app.data.db.dao.ExerciseDao
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.newRecordId

/**
 * Exercise browse/CRUD/archive boundary (ARCHITECTURE.md §6).
 *
 * There is deliberately no `delete`: exercises are archive-only per the product rule
 * (plan §10, ARCHITECTURE.md §5.2) — historical sessions keep referencing them.
 */
interface ExerciseRepository {

    /** All exercises, ordered by name; archived ones included only when [includeArchived]. */
    suspend fun getExercises(includeArchived: Boolean = false): List<Exercise>

    suspend fun getExercise(exerciseId: String): Exercise?

    /**
     * Insert-or-update. Validates invariants ([Validation]); assigns the record ID when blank
     * and owns created_at/updated_at (an existing record keeps its created_at).
     */
    suspend fun saveExercise(exercise: Exercise): Exercise
}

class RoomExerciseRepository(private val exerciseDao: ExerciseDao) : ExerciseRepository {

    override suspend fun getExercises(includeArchived: Boolean): List<Exercise> =
        exerciseDao.getAll()
            .filter { includeArchived || !it.isArchived }
            .map(ExerciseEntity::toDomain)

    override suspend fun getExercise(exerciseId: String): Exercise? =
        exerciseDao.getById(exerciseId)?.toDomain()

    override suspend fun saveExercise(exercise: Exercise): Exercise {
        Validation.requireExercise(exercise)
        val now = System.currentTimeMillis()
        val existing = exerciseDao.getById(exercise.exerciseId)
        val saved = exercise.toEntity(
            exerciseId = exercise.exerciseId.ifBlank { newRecordId() },
            createdAt = existing?.createdAt ?: exercise.createdAt.takeIf { it > 0 } ?: now,
            updatedAt = now,
        )
        exerciseDao.upsert(saved)
        return saved.toDomain()
    }
}

internal fun ExerciseEntity.toDomain(): Exercise = Exercise(
    exerciseId = exerciseId,
    name = name,
    category = category,
    equipment = equipment,
    exerciseType = exerciseType,
    weightConvention = weightConvention,
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    isCustom = isCustom,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun Exercise.toEntity(
    exerciseId: String = this.exerciseId,
    createdAt: Long = this.createdAt,
    updatedAt: Long = this.updatedAt,
): ExerciseEntity = ExerciseEntity(
    exerciseId = exerciseId,
    name = name,
    category = category,
    equipment = equipment,
    exerciseType = exerciseType,
    weightConvention = weightConvention,
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    isCustom = isCustom,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt,
)