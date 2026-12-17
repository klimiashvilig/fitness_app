package com.liftlog.app.data.backup

import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.data.db.entity.RoutineExerciseEntity
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutRoutineEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit

/**
 * Lossless mappers between the Room entities and the backup DTOs (BACKUP.md — file format).
 * Every column is carried in both directions; enum columns travel as their TEXT names,
 * exactly as stored. The Room entities stay plain data classes (never @Serializable).
 */

fun ExerciseEntity.toDto() = ExerciseDto(
    exerciseId = exerciseId,
    name = name,
    category = category.name,
    equipment = equipment,
    exerciseType = exerciseType.name,
    loadMode = loadMode.name,
    measurementMode = measurementMode.name,
    weightConvention = weightConvention.name,
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    defaultDurationMinSeconds = defaultDurationMinSeconds,
    defaultDurationMaxSeconds = defaultDurationMaxSeconds,
    isCustom = isCustom,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun ExerciseDto.toEntity() = ExerciseEntity(
    exerciseId = exerciseId,
    name = name,
    category = ExerciseCategory.valueOf(category),
    equipment = equipment,
    exerciseType = ExerciseType.valueOf(exerciseType),
    loadMode = LoadMode.valueOf(loadMode),
    measurementMode = MeasurementMode.valueOf(measurementMode),
    weightConvention = WeightConvention.valueOf(weightConvention),
    defaultRepMin = defaultRepMin,
    defaultRepMax = defaultRepMax,
    defaultDurationMinSeconds = defaultDurationMinSeconds,
    defaultDurationMaxSeconds = defaultDurationMaxSeconds,
    isCustom = isCustom,
    isArchived = isArchived,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun WorkoutRoutineEntity.toDto() = RoutineDto(
    routineId = routineId,
    name = name,
    description = description,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun RoutineDto.toEntity() = WorkoutRoutineEntity(
    routineId = routineId,
    name = name,
    description = description,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun RoutineExerciseEntity.toDto() = RoutineExerciseDto(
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

fun RoutineExerciseDto.toEntity() = RoutineExerciseEntity(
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

fun WorkoutSessionEntity.toDto() = SessionDto(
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

fun SessionDto.toEntity() = WorkoutSessionEntity(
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

fun SessionExerciseEntity.toDto() = SessionExerciseDto(
    sessionExerciseId = sessionExerciseId,
    sessionId = sessionId,
    exerciseId = exerciseId,
    exerciseOrder = exerciseOrder,
    notes = notes,
    measurementMode = measurementMode.name,
    loadMode = loadMode.name,
    weightConvention = weightConvention.name,
    restSeconds = restSeconds,
)

fun SessionExerciseDto.toEntity() = SessionExerciseEntity(
    sessionExerciseId = sessionExerciseId,
    sessionId = sessionId,
    exerciseId = exerciseId,
    exerciseOrder = exerciseOrder,
    notes = notes,
    measurementMode = MeasurementMode.valueOf(measurementMode),
    loadMode = LoadMode.valueOf(loadMode),
    weightConvention = WeightConvention.valueOf(weightConvention),
    restSeconds = restSeconds,
)

fun SetEntryEntity.toDto() = SetEntryDto(
    setId = setId,
    sessionExerciseId = sessionExerciseId,
    setNumber = setNumber,
    weightKg = weightKg,
    weightUnit = weightUnit?.name,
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

fun SetEntryDto.toEntity() = SetEntryEntity(
    setId = setId,
    sessionExerciseId = sessionExerciseId,
    setNumber = setNumber,
    weightKg = weightKg,
    weightUnit = weightUnit?.let { WeightUnit.valueOf(it) },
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

fun BodyweightMeasurementEntity.toDto() = BodyweightDto(
    measurementId = measurementId,
    measuredAt = measuredAt,
    weightKg = weightKg,
    weightUnit = weightUnit?.name,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun BodyweightDto.toEntity() = BodyweightMeasurementEntity(
    measurementId = measurementId,
    measuredAt = measuredAt,
    weightKg = weightKg,
    weightUnit = weightUnit?.let { WeightUnit.valueOf(it) },
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)