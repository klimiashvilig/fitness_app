package com.liftlog.app.data.backup

import kotlinx.serialization.Serializable

/**
 * Wire-format DTOs for the LiftLog backup file (see BACKUP.md — the source of truth for the
 * format). One DTO per database table; every column of every row is carried, so the mapping
 * to/from the Room entities is lossless. Enum-valued columns are plain strings here (the
 * TEXT enum names exactly as stored in the database); [BackupValidator] parses them into the
 * domain enums. The Room entities are never annotated @Serializable — these DTOs are the only
 * serialized shape.
 */

/** The whole backup file. Top-level keys are fixed by BACKUP.md. */
@Serializable
data class BackupFile(
    val formatVersion: Int,
    val schemaVersion: Int,
    val appVersionName: String,
    val exportedAtEpochMs: Long,
    val tables: BackupTables,
    val preferences: BackupPreferences,
)

/** The seven database tables. All keys are required; every array may be empty. */
@Serializable
data class BackupTables(
    val exercises: List<ExerciseDto>,
    val workoutRoutines: List<RoutineDto>,
    val routineExercises: List<RoutineExerciseDto>,
    val workoutSessions: List<SessionDto>,
    val sessionExercises: List<SessionExerciseDto>,
    val setEntries: List<SetEntryDto>,
    val bodyweightMeasurements: List<BodyweightDto>,
)

/**
 * The portable user preferences (BACKUP.md lists the exact DataStore keys): weight unit,
 * appearance, and visual style. All nullable — a missing key simply falls back to the app
 * default after restore. The last-backup timestamp is deliberately NOT part of a backup.
 */
@Serializable
data class BackupPreferences(
    val weightUnit: String? = null,
    val appearance: String? = null,
    val visualStyle: String? = null,
)

@Serializable
data class ExerciseDto(
    val exerciseId: String,
    val name: String,
    val category: String,
    val equipment: String?,
    val exerciseType: String,
    val loadMode: String,
    val measurementMode: String,
    val weightConvention: String,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    val defaultDurationMinSeconds: Int?,
    val defaultDurationMaxSeconds: Int?,
    val isCustom: Boolean,
    val isArchived: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class RoutineDto(
    val routineId: String,
    val name: String,
    val description: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class RoutineExerciseDto(
    val routineExerciseId: String,
    val routineId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val targetSets: Int,
    /**
     * "No weights" slot override. Optional with a `false` default so a schemaVersion 2 file
     * (which predates the key) decodes to the neutral default; every v3 export writes it.
     */
    val noWeights: Boolean = false,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    val defaultDurationMinSeconds: Int?,
    val defaultDurationMaxSeconds: Int?,
    val defaultRestSeconds: Int?,
)

@Serializable
data class SessionDto(
    val sessionId: String,
    val routineId: String?,
    val routineNameSnapshot: String?,
    val sessionName: String,
    val startedAt: Long,
    val completedAt: Long?,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class SessionExerciseDto(
    val sessionExerciseId: String,
    val sessionId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val notes: String?,
    val measurementMode: String,
    val loadMode: String,
    val weightConvention: String,
    /**
     * Rest between sets in seconds (stored only). Optional with a null default so older
     * schemaVersion files (which predate the key) decode to the neutral legacy default.
     */
    val restSeconds: Int? = null,
)

@Serializable
data class SetEntryDto(
    val setId: String,
    val sessionExerciseId: String,
    val setNumber: Int,
    val weightKg: Double?,
    /**
     * The unit the weight was entered in (KG/LB). Optional with a null default so a
     * schemaVersion 2 file (which predates the key) decodes to the neutral legacy default;
     * every v3 export writes it.
     */
    val weightUnit: String? = null,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val actualDurationSeconds: Int?,
    val targetDurationMinSeconds: Int?,
    val targetDurationMaxSeconds: Int?,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val rir: Int?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class BodyweightDto(
    val measurementId: String,
    val measuredAt: Long,
    val weightKg: Double,
    /** The unit the measurement was entered in (KG/LB); optional for v2 files, as above. */
    val weightUnit: String? = null,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
)