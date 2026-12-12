package com.liftlog.app.domain.model

/**
 * The confirmed "Set up exercise" plan shown when an exercise is added to a live workout:
 * how many working sets to create at once, plus optional target ranges for the channels the
 * exercise records. A null bound means "no target on that bound" — an empty target can never
 * mark a set failed.
 */
data class ExerciseSetupPlan(
    val setCount: Int,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val targetDurationMinSeconds: Int?,
    val targetDurationMaxSeconds: Int?,
) {
    init {
        require(setCount >= 1) { "At least 1 set" }
    }
}

/** Per-channel targets resolved for every set created by an [ExerciseSetupPlan]. */
data class SetupSetTargets(
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val targetDurationMinSeconds: Int?,
    val targetDurationMaxSeconds: Int?,
)

/**
 * Resolves the plan's targets with the same precedence as a routine start — plan value wins,
 * then the exercise default — per channel, filtered by the session exercise's frozen
 * measurement mode: a rep target never lands in a duration-only session and vice versa.
 */
fun ExerciseSetupPlan.resolveTargets(
    exercise: Exercise,
    measurementMode: MeasurementMode,
): SetupSetTargets {
    val (repMin, repMax) = resolveTargetRepRange(
        overrideMin = targetRepMin,
        overrideMax = targetRepMax,
        exerciseDefaultMin = exercise.defaultRepMin,
        exerciseDefaultMax = exercise.defaultRepMax,
    )
    val (durationMin, durationMax) = resolveTargetDurationRange(
        overrideMin = targetDurationMinSeconds,
        overrideMax = targetDurationMaxSeconds,
        exerciseDefaultMin = exercise.defaultDurationMinSeconds,
        exerciseDefaultMax = exercise.defaultDurationMaxSeconds,
    )
    return SetupSetTargets(
        targetRepMin = if (measurementMode.showsReps) repMin else null,
        targetRepMax = if (measurementMode.showsReps) repMax else null,
        targetDurationMinSeconds = if (measurementMode.showsDuration) durationMin else null,
        targetDurationMaxSeconds = if (measurementMode.showsDuration) durationMax else null,
    )
}