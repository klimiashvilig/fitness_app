package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.AdjustTarget
import com.liftlog.app.domain.model.ExerciseAdjustPlan

/**
 * The pure rules of the exercise "Adjust" sheet: what the sheet starts from, what counts
 * as a change, which working sets a set-count change adds or removes, whether a removal
 * would destroy data, and when the working sets carry DIFFERENT targets ("Mixed"). Pure
 * Kotlin over [WorkoutSetUi] → JVM-unit-testable; the repository applies the resulting
 * [ExerciseAdjustPlan] atomically.
 */

/** Upper bound of the sheet's rest field (seconds); the stored band is wider (see backup).
 */
const val MAX_ADJUST_REST_SECONDS = 3600

/** Validates the sheet's rest field: blank clears, a typed value must be 0..[MAX_ADJUST_REST_SECONDS]. */
fun validateRestSecondsText(text: String): String? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    val value = trimmed.toIntOrNull()
        ?: return "Rest must be a whole number of seconds"
    if (value < 0 || value > MAX_ADJUST_REST_SECONDS) {
        return "Rest must be between 0 and $MAX_ADJUST_REST_SECONDS seconds"
    }
    return null
}

/** The sheet's starting picture for one exercise, captured when it opens. */
data class AdjustSheetInitial(
    val workingSetCount: Int,
    /** The common rep target, or all-null when there is none OR the sets disagree. */
    val repTarget: AdjustTarget,
    /** The common duration target, or all-null when there is none OR the sets disagree. */
    val durationTarget: AdjustTarget,
    /** True when the working sets disagree on their rep target (the sheet shows "Mixed"). */
    val repMixed: Boolean,
    /** True when the working sets disagree on their duration target. */
    val durationMixed: Boolean,
    val noWeightsOn: Boolean,
    /** The stored rest-between-sets seconds (null when none was planned). */
    val restSeconds: Int?,
)

/** The sheet's live field values (dropdown selections and typed text). */
data class AdjustSheetCurrent(
    val workingSetCount: Int,
    val repMin: Int?,
    val repMax: Int?,
    val durationMinText: String,
    val durationMaxText: String,
    val noWeights: Boolean,
    /** The typed rest field text (blank clears a stored rest). */
    val restText: String,
)

/**
 * Builds the plan from the sheet's values: every aspect is compared against the starting
 * picture and ONLY changed aspects are written. An untouched sheet yields an all-null plan
 * (applying it changes nothing); "Mixed" starts as all-null, so touching a Mixed field is
 * always a change. Duration text is parsed here — the sheet only enables Apply when the
 * text passes [com.liftlog.app.ui.components.validateDurationRangeText], so a non-blank
 * pair is always two whole seconds.
 */
fun buildAdjustPlan(
    initial: AdjustSheetInitial,
    current: AdjustSheetCurrent,
): ExerciseAdjustPlan {
    val repTarget = AdjustTarget(current.repMin, current.repMax)
    val durationTarget = when {
        current.durationMinText.isBlank() && current.durationMaxText.isBlank() ->
            // Empty: a change only when the exercise HAD a duration target to clear.
            if (initial.durationTarget == AdjustTarget(null, null)) null else AdjustTarget(null, null)
        else -> AdjustTarget(
            current.durationMinText.trim().toIntOrNull(),
            current.durationMaxText.trim().toIntOrNull(),
        )
    }
    // Rest: blank clears a stored rest, a typed value replaces it; an untouched field (same
    // text as the stored value, or blank with nothing stored) changes nothing.
    val restTrimmed = current.restText.trim()
    val restSeconds: Int?
    val restCleared: Boolean
    when {
        restTrimmed.isEmpty() && initial.restSeconds == null -> {
            restSeconds = null; restCleared = false
        }
        restTrimmed.isEmpty() -> {
            restSeconds = null; restCleared = true
        }
        else -> {
            val typed = restTrimmed.toIntOrNull()
            restSeconds = if (typed == null || typed == initial.restSeconds) null else typed
            restCleared = false
        }
    }
    return ExerciseAdjustPlan(
        workingSetCount = current.workingSetCount.takeIf { it != initial.workingSetCount },
        repTarget = repTarget.takeIf { it != initial.repTarget },
        durationTarget = durationTarget?.takeIf { it != initial.durationTarget },
        noWeights = current.noWeights.takeIf { it != initial.noWeightsOn },
        restSeconds = restSeconds,
        restCleared = restCleared,
    )
}

/** The working sets of an exercise (warm-ups excluded — the sheet never touches them). */
fun adjustWorkingSets(sets: List<WorkoutSetUi>): List<WorkoutSetUi> = sets.filterNot { it.isWarmup }

/** How many working sets the plan appends (0 when the count is untouched or shrinks). */
fun adjustSetsToAdd(sets: List<WorkoutSetUi>, plan: ExerciseAdjustPlan): Int {
    val target = plan.workingSetCount ?: return 0
    return (target - adjustWorkingSets(sets).size).coerceAtLeast(0)
}

/**
 * The working sets the plan removes: the LAST ones, down to the new count, and never the
 * last remaining working set (an exercise always keeps >= 1). Warm-ups are never removed.
 */
fun adjustSetsToRemove(sets: List<WorkoutSetUi>, plan: ExerciseAdjustPlan): List<WorkoutSetUi> {
    val target = plan.workingSetCount ?: return emptyList()
    val working = adjustWorkingSets(sets)
    val removable = (working.size - target).coerceAtMost(working.size - 1).coerceAtLeast(0)
    return working.takeLast(removable)
}

/**
 * True when any set the plan would remove holds LOGGED (committed) or TYPED (buffer) data —
 * the sheet asks for confirmation before destroying it. Targets are the plan for a set, not
 * logged work, so they never count here (same rule as the single-set removal dialog).
 */
fun adjustRemovalTouchesData(setsToRemove: List<WorkoutSetUi>): Boolean =
    setsToRemove.any { set ->
        set.weightKg != null || set.actualReps != null ||
            set.actualDurationSeconds != null || set.rir != null ||
            set.weightText.isNotBlank() || set.repsText.isNotBlank() ||
            set.durationText.isNotBlank() || set.rirText.isNotBlank()
    }

/**
 * True when the working sets disagree on one target channel AND at least one of them
 * carries a real target — the sheet then shows "Mixed" placeholders plus the one-line
 * hint. All-empty targets are NOT mixed (the fields simply start empty).
 */
fun targetChannelMixed(pairs: List<Pair<Int?, Int?>>): Boolean {
    if (pairs.size < 2) return false
    val first = pairs.first()
    if (pairs.all { it == first }) return false
    return pairs.any { it.first != null || it.second != null }
}

/** The common target of a channel when every working set agrees on a real one, else null. */
fun commonAdjustTarget(pairs: List<Pair<Int?, Int?>>): AdjustTarget? {
    val first = pairs.firstOrNull() ?: return null
    if (first.first == null && first.second == null) return null
    return if (pairs.all { it == first }) AdjustTarget(first.first, first.second) else null
}

/**
 * Set-count dropdown options: 1..10 plus the CURRENT count when it lies above that range —
 * a workout with more working sets than 10 never hides its own count (mirrors the reps
 * options rule).
 */
fun adjustSetCountOptions(currentCount: Int): List<Int> {
    val options = (1..10).toMutableList()
    if (currentCount > 10) options.add(currentCount)
    return options
}

/**
 * The sheet's starting picture from an exercise's current sets. [showsReps]/[showsDuration]
 * follow the exercise's frozen measurement snapshot: a channel the exercise does not record
 * is never "mixed" and its target stays all-null.
 */
fun adjustSheetInitial(
    sets: List<WorkoutSetUi>,
    noWeightsOn: Boolean,
    showsReps: Boolean,
    showsDuration: Boolean,
    restSeconds: Int? = null,
): AdjustSheetInitial {
    val working = adjustWorkingSets(sets)
    val repPairs = working.map { it.targetRepMin to it.targetRepMax }
    val durationPairs = working.map { it.targetDurationMinSeconds to it.targetDurationMaxSeconds }
    val rep = if (showsReps) commonAdjustTarget(repPairs) else null
    val duration = if (showsDuration) commonAdjustTarget(durationPairs) else null
    return AdjustSheetInitial(
        workingSetCount = working.size,
        repTarget = rep ?: AdjustTarget(null, null),
        durationTarget = duration ?: AdjustTarget(null, null),
        repMixed = showsReps && targetChannelMixed(repPairs),
        durationMixed = showsDuration && targetChannelMixed(durationPairs),
        noWeightsOn = noWeightsOn,
        restSeconds = restSeconds,
    )
}
