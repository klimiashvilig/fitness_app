package com.liftlog.app.domain.model

/**
 * A workout session — in progress while [completedAt] is null, completed once set
 * (ARCHITECTURE.md §7.1). Completed sessions remain fully editable (plan §7.4).
 *
 * [routineId] is provenance metadata ONLY — it has no foreign-key enforcement, so deleting
 * or renaming the source routine never affects this session (plan §6.3/§10,
 * ARCHITECTURE.md §5.2). [routineNameSnapshot] freezes the routine name shown in history.
 */
data class WorkoutSession(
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

/**
 * One exercise inside a [WorkoutSession]. Copied from the routine (or added ad hoc) at
 * session start; runtime changes touch session rows only, never the source routine
 * (plan §7.1, ARCHITECTURE.md §5.2).
 */
data class SessionExercise(
    val sessionExerciseId: String,
    val sessionId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val notes: String?,
)

/**
 * A single logged set — the atomic record of a workout (plan §7.2, ARCHITECTURE.md §5.2).
 *
 * [targetRepMin]/[targetRepMax] are COPIED from the resolved effective range at creation
 * time and are never inferred later from [actualReps] (ARCHITECTURE.md §5.2/§8.1).
 * [weightKg] is stored in the canonical unit (kilograms, unrounded — ARCHITECTURE.md §5.1);
 * unit conversion happens only at UI boundaries in later tasks.
 */
data class SetEntry(
    val setId: String,
    val sessionExerciseId: String,
    val setNumber: Int,
    val weightKg: Double?,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val rir: Int?,
    val createdAt: Long,
    val updatedAt: Long,
)