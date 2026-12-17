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
 *
 * The three configuration fields are IMMUTABLE SNAPSHOTS copied from the library exercise when
 * the session exercise is created and never updated afterwards (Task 7, plan §24A.5 — approved
 * D-T7-1): together they govern every set of this session exercise for the row's lifetime —
 * set validation (new and historical), external-weight permission, weight interpretation,
 * resumed sessions, and historical configuration display. Later exercise-library edits apply
 * only to newly created session exercises.
 */
data class SessionExercise(
    val sessionExerciseId: String,
    val sessionId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val notes: String?,
    /** Frozen measurement snapshot (governs per-set channel rules). */
    val measurementMode: MeasurementMode = MeasurementMode.REPS,
    /** Frozen load snapshot (governs external-weight permission). */
    val loadMode: LoadMode = LoadMode.NO_EXTERNAL_LOAD,
    /** Frozen weight-convention snapshot (governs weight interpretation). */
    val weightConvention: WeightConvention = WeightConvention.NONE,
    /**
     * Rest between sets in seconds — stored only, never interpreted by a timer. Copied from
     * the routine slot at start / repeat-previous; null when nothing was planned.
     */
    val restSeconds: Int? = null,
)

/**
 * A single logged set — the atomic record of a workout (plan §7.2, ARCHITECTURE.md §5.2).
 *
 * [targetRepMin]/[targetRepMax] are COPIED from the resolved effective range at creation
 * time and are never inferred later from [actualReps]. [weightKg] is stored in the canonical
 * unit (kilograms, unrounded); [weightUnit] records the unit the number was entered in — a
 * declaration, never a conversion of the stored kilograms. Legacy rows have a null
 * [weightUnit] and display in the global unit preference.
 */
data class SetEntry(
    val setId: String,
    val sessionExerciseId: String,
    val setNumber: Int,
    val weightKg: Double?,
    /** The unit the weight was entered in; null on legacy rows (display: global preference). */
    val weightUnit: WeightUnit? = null,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    /**
     * Actual duration in seconds — a first-class measurement, never a rep count in disguise
     * (Task 7, plan §24A.3). Null for repetition sets; 1..86 400 s when present.
     */
    val actualDurationSeconds: Int? = null,
    /** Copied at set creation like the rep targets (Task 7, plan §24A.3). */
    val targetDurationMinSeconds: Int? = null,
    val targetDurationMaxSeconds: Int? = null,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val rir: Int?,
    val createdAt: Long,
    val updatedAt: Long,
)