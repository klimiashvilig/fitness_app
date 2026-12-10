package com.liftlog.app.domain.model

/**
 * A library exercise — predefined or custom (plan §6, ARCHITECTURE.md §5.2).
 *
 * Exercises are never deleted; they are archived ([isArchived]). Historical sessions keep
 * referencing them via RESTRICT-protected foreign keys (ARCHITECTURE.md §5.2/§5.3).
 *
 * [defaultRepMin]/[defaultRepMax] implement plan §7.2: an exercise-level target range that
 * individual sets may override. The range resolved at set-creation time is COPIED into the
 * historical set row (ARCHITECTURE.md §5.2).
 */
data class Exercise(
    val exerciseId: String,
    val name: String,
    val category: ExerciseCategory,
    val equipment: String?,
    /**
     * DEPRECATED legacy classification (Task 7, plan §24A.3): retained for legacy readers and
     * never rewritten. For exercises saved through the new model it is the deterministic
     * frozen legacy alias derived from [loadMode]; validation, UI behavior, and analytics use
     * [measurementMode] + [loadMode] + [weightConvention] only.
     */
    val exerciseType: ExerciseType,
    /** Authoritative load handling (Task 7, plan §24A.3). */
    val loadMode: LoadMode,
    /** What the exercise measures per set (Task 7, plan §24A.3). */
    val measurementMode: MeasurementMode,
    val weightConvention: WeightConvention,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    /** Exercise-level target duration defaults (seconds; Task 7, plan §24A.3), nullable. */
    val defaultDurationMinSeconds: Int? = null,
    val defaultDurationMaxSeconds: Int? = null,
    val isCustom: Boolean,
    val isArchived: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)