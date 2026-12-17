package com.liftlog.app.domain.model

/**
 * One target range as carried by an adjust operation: both bounds, a null bound staying
 * null. All-null means "no target" — the all-or-nothing shape the repository validation
 * boundary enforces for stored targets.
 */
data class AdjustTarget(val min: Int?, val max: Int?)

/**
 * The intent of the exercise "Adjust" sheet for ONE session exercise: the working-set
 * count, the target ranges applied to every working set, and the no-weights state. A null
 * field means "leave this aspect untouched" — only the fields the user actually changed
 * are written, so opening the sheet and applying without edits changes nothing.
 *
 * Applied by [com.liftlog.app.data.repo.SessionRepository.applyExerciseAdjustments] in
 * ONE transaction: set-count change first (appends/removes working sets, warm-ups never
 * touched), then target changes for the resulting working sets, then the no-weights switch.
 */
data class ExerciseAdjustPlan(
    /** New WORKING-set count (>= 1), or null to keep the current count. */
    val workingSetCount: Int? = null,
    /** New rep target for every working set, or null to keep their targets. */
    val repTarget: AdjustTarget? = null,
    /** New duration target (seconds) for every working set, or null to keep theirs. */
    val durationTarget: AdjustTarget? = null,
    /** New "No weights" state, or null to keep the current state. */
    val noWeights: Boolean? = null,
    /** New rest-between-sets seconds to store on the session exercise, or null to keep. */
    val restSeconds: Int? = null,
    /** True when the stored rest should be CLEARED (stored-only field, no timer). */
    val restCleared: Boolean = false,
)
