package com.liftlog.app.domain.model

/**
 * The derived set-tracking rules: how a set's completion and outcome are COMPUTED from what
 * was logged, never asserted by a manual control. Pure Kotlin and deterministic, so every
 * rule is JVM-unit-testable without Android.
 *
 * - [isSetLogged] decides whether a set counts as logged: the weight is required when the
 *   exercise's (effective) load mode records external weight, never otherwise; reps and
 *   duration follow the measurement mode's channels, and REPS_AND_DURATION accepts either.
 * - [setOutcome] classifies a logged working set for reporting: FAILED when any logged
 *   channel falls below its own target minimum, otherwise COMPLETED. A set with no target
 *   minimum on its channels cannot fail.
 * - Warm-up sets use the SAME logging rule; only the counts treat them separately.
 */

/**
 * The load mode a session exercise actually records under the exercise's per-item "No
 * weights" setting: a no-weights slot drops external weight entirely — a bodyweight movement
 * keeps recording as BODYWEIGHT_ONLY, anything else becomes NO_EXTERNAL_LOAD. With the
 * setting off, the exercise's base load mode stands unchanged.
 */
fun effectiveLoadMode(base: LoadMode, noWeights: Boolean): LoadMode = when {
    !noWeights -> base
    base == LoadMode.BODYWEIGHT_ONLY || base == LoadMode.BODYWEIGHT_PLUS_LOAD ->
        LoadMode.BODYWEIGHT_ONLY
    else -> LoadMode.NO_EXTERNAL_LOAD
}

/**
 * The weight convention a session exercise snapshots alongside its effective load mode:
 * NONE whenever the effective mode does not allow external weight (the validation layer
 * requires exactly that pairing), the exercise's own convention otherwise.
 */
fun effectiveWeightConvention(loadMode: LoadMode, convention: WeightConvention): WeightConvention =
    if (loadMode.allowsExternalWeight) convention else WeightConvention.NONE

/**
 * Whether a set is LOGGED: every required channel holds a value.
 *
 * Weight is REQUIRED when the load mode is EXTERNAL_WEIGHT — 0 counts as specified, only
 * null does not — OPTIONAL under BODYWEIGHT_PLUS_LOAD, and not used under any other load
 * mode. Reps are required in REPS mode, duration in DURATION mode, and in
 * REPS_AND_DURATION either reps or duration suffices (the existing channel semantics).
 * Warm-up sets are judged by the same rule.
 */
fun isSetLogged(
    loadMode: LoadMode,
    measurementMode: MeasurementMode,
    weightKg: Double?,
    actualReps: Int?,
    actualDurationSeconds: Int?,
): Boolean {
    if (loadMode == LoadMode.EXTERNAL_WEIGHT && weightKg == null) return false
    return when (measurementMode) {
        MeasurementMode.REPS -> actualReps != null
        MeasurementMode.DURATION -> actualDurationSeconds != null
        MeasurementMode.REPS_AND_DURATION ->
            actualReps != null || actualDurationSeconds != null
    }
}

/** The reporting classification of one set (C-D4). */
enum class SetOutcome {
    /** At least one required channel is still empty. */
    NOT_LOGGED,

    /** Logged and no logged channel is below its target minimum. */
    COMPLETED,

    /** Logged, but a logged channel fell below its own target minimum. */
    FAILED,
}

/**
 * The derived outcome of one set. NOT_LOGGED until [isSetLogged] holds; a logged working set
 * is FAILED when any logged channel is below its own target minimum (reps target ↔ reps
 * channel, duration target ↔ duration channel) and COMPLETED otherwise. A null target
 * minimum can never fail; meeting the minimum exactly is COMPLETED.
 */
fun setOutcome(
    loadMode: LoadMode,
    measurementMode: MeasurementMode,
    weightKg: Double?,
    actualReps: Int?,
    actualDurationSeconds: Int?,
    targetRepMin: Int?,
    targetDurationMinSeconds: Int?,
): SetOutcome {
    if (!isSetLogged(loadMode, measurementMode, weightKg, actualReps, actualDurationSeconds)) {
        return SetOutcome.NOT_LOGGED
    }
    if (targetRepMin != null && actualReps != null && actualReps < targetRepMin) {
        return SetOutcome.FAILED
    }
    if (targetDurationMinSeconds != null &&
        actualDurationSeconds != null &&
        actualDurationSeconds < targetDurationMinSeconds
    ) {
        return SetOutcome.FAILED
    }
    return SetOutcome.COMPLETED
}

/**
 * The outcome of one stored set under its session exercise's frozen configuration snapshot.
 * The single entry point the UI and summary counting share, so derivation never diverges
 * between screens.
 */
fun setOutcome(set: SetEntry, snapshot: SessionExercise): SetOutcome = setOutcome(
    loadMode = snapshot.loadMode,
    measurementMode = snapshot.measurementMode,
    weightKg = set.weightKg,
    actualReps = set.actualReps,
    actualDurationSeconds = set.actualDurationSeconds,
    targetRepMin = set.targetRepMin,
    targetDurationMinSeconds = set.targetDurationMinSeconds,
)