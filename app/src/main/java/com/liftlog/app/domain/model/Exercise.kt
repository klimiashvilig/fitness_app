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
    val exerciseType: ExerciseType,
    val weightConvention: WeightConvention,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    val isCustom: Boolean,
    val isArchived: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)