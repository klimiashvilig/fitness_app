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
     * and owns created_at/updated_at (an existing record keeps its created_at). Built-in
     * exercises are fully editable like custom ones — identity ([Exercise.isCustom] = false)
     * never changes on save.
     */
    suspend fun saveExercise(exercise: Exercise): Exercise

    /**
     * The frozen catalog definition of a built-in exercise as a domain object, or null when
     * [exerciseId] is not a row of the frozen catalog. Backs the editor's "Restore original
     * values" action and its visibility rule (hidden when the row equals its definition).
     */
    suspend fun getBuiltInDefaults(exerciseId: String): Exercise?

    /**
     * Resets an edited built-in exercise to its catalog definition: name, category, equipment,
     * load handling, measurement mode, weight convention and default targets. The row keeps
     * its identity (still built-in), its archived state, and its created_at; updated_at is
     * bumped. Workout history is untouched — session exercises keep their frozen snapshots.
     * Throws when [exerciseId] is not a built-in catalog row.
     */
    suspend fun restoreBuiltInDefaults(exerciseId: String): Exercise
}

class RoomExerciseRepository(private val exerciseDao: ExerciseDao) : ExerciseRepository {

    // The catalog is process-stable; the flag only avoids repeating the idempotent insert
    // within one repository instance. Seeding is safe to repeat (INSERT OR IGNORE).
    private val seeded = AtomicBoolean(false)

    override suspend fun ensureCatalogSeeded() {
        if (!seeded.getAndSet(true)) {
            exerciseDao.insertIfAbsent(SeedExercises.catalog)
        }
        applyCatalogCorrections()
    }

    /**
     * Idempotent frozen-catalog corrections (see [SeedExercises.catalogCorrections]): each
     * conditional UPDATE rewrites a built-in row ONLY while it still holds the shipped values
     * the correction targets — owner edits in those dimensions, custom exercises, and
     * already-corrected rows never match. Runs on every [ensureCatalogSeeded] call (outside
     * the once-per-instance seeding flag) so a restore or a later launch re-checks cheaply;
     * the statements are no-ops once applied. Past workouts keep their frozen snapshots.
     */
    private suspend fun applyCatalogCorrections() {
        val now = System.currentTimeMillis()
        SeedExercises.catalogCorrections.forEach { correction ->
            exerciseDao.applyCatalogCorrection(
                exerciseId = correction.exerciseId,
                oldExerciseType = correction.oldExerciseType,
                oldLoadMode = correction.oldLoadMode,
                oldWeightConvention = correction.oldWeightConvention,
                newExerciseType = correction.newExerciseType,
                newLoadMode = correction.newLoadMode,
                newWeightConvention = correction.newWeightConvention,
                updatedAt = now,
            )
        }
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

    override suspend fun getBuiltInDefaults(exerciseId: String): Exercise? =
        SeedExercises.catalog.firstOrNull { it.exerciseId == exerciseId }?.toDomain()

    override suspend fun restoreBuiltInDefaults(exerciseId: String): Exercise {
        val existing = exerciseDao.getById(exerciseId)
            ?: throw IllegalArgumentException("Exercise not found")
        require(!existing.isCustom) { "Only built-in exercises can be restored" }
        // The seed row IS the catalog definition — the same seed→entity builder that produced
        // the frozen catalog, so restore never duplicates the mapping.
        val seed = SeedExercises.catalog.firstOrNull { it.exerciseId == exerciseId }
            ?: throw IllegalArgumentException("Exercise is not part of the frozen catalog")
        val restored = seed.copy(
            isArchived = existing.isArchived,
            createdAt = existing.createdAt,
            updatedAt = System.currentTimeMillis(),
        )
        exerciseDao.upsert(restored)
        return restored.toDomain()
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