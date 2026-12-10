package com.liftlog.app.data.repo

import com.liftlog.app.data.db.SeedExercises
import com.liftlog.app.data.db.dao.ExerciseDao
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.newRecordId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Exercise browse/CRUD/archive boundary (ARCHITECTURE.md §6) — seeded built-ins + custom.
 *
 * There is deliberately no `delete`: exercises are archive-only per the product rule
 * (plan §10, ARCHITECTURE.md §5.2) — historical sessions keep referencing them.
 */
interface ExerciseRepository {

    /**
     * Idempotently populates the frozen predefined catalog (ARCHITECTURE.md §5.4/§5.5,
     * plan §6.1). Safe to call on every launch: `INSERT OR IGNORE` fills in only missing
     * built-in rows, so it also works on an already-created version-1 database (no
     * `onCreate` callback, no migration, no schema-version bump) and never overwrites user
     * edits, archived state, or custom exercises. See [SeedExercises] for the lifecycle.
     */
    suspend fun ensureCatalogSeeded()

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

    // The catalog is process-stable; the flag only avoids repeating the idempotent insert
    // within one repository instance. Seeding is safe to repeat (INSERT OR IGNORE).
    private val seeded = AtomicBoolean(false)

    override suspend fun ensureCatalogSeeded() {
        if (seeded.get()) return
        exerciseDao.insertIfAbsent(SeedExercises.catalog)
        seeded.set(true)
    }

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
    loadMode = loadMode,
    measurementMode = measurementMode,
    weightConvention = weightConvention,
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    defaultDurationMinSeconds = defaultDurationMinSeconds,
    defaultDurationMaxSeconds = defaultDurationMaxSeconds,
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
    loadMode = loadMode,
    measurementMode = measurementMode,
    weightConvention = weightConvention,
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    defaultDurationMinSeconds = defaultDurationMinSeconds,
    defaultDurationMaxSeconds = defaultDurationMaxSeconds,
    isCustom = isCustom,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt,
)