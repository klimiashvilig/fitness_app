package com.liftlog.app.domain.model

/**
 * A reusable workout template — NOT a completed workout (plan §6.3, ARCHITECTURE.md §5.2).
 *
 * Routines are fully decoupled from sessions: [WorkoutSession.routineId] is provenance-only
 * with no foreign-key enforcement, so editing or deleting a routine never mutates history.
 */
data class WorkoutRoutine(
    val routineId: String,
    val name: String,
    val description: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/**
 * One exercise slot inside a [WorkoutRoutine]: default set count, optional target rep range,
 * and optional rest interval (plan §6.3). Starting a session COPIES these defaults into
 * session rows; later routine edits cannot mutate history (ARCHITECTURE.md §5.2/§7.2).
 */
data class RoutineExercise(
    val routineExerciseId: String,
    val routineId: String,
    val exerciseId: String,
    val exerciseOrder: Int,
    val targetSets: Int,
    /**
     * Per-slot "No weights" override: a started workout snapshots the exercise's load mode
     * through [effectiveLoadMode], so a no-weights slot starts with no weight fields even
     * though the exercise's base load mode allows external load.
     */
    val noWeights: Boolean = false,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    /** Routine-slot target duration defaults (seconds; Task 7, plan §24A.3). */
    val defaultDurationMinSeconds: Int? = null,
    val defaultDurationMaxSeconds: Int? = null,
    val defaultRestSeconds: Int?,
)