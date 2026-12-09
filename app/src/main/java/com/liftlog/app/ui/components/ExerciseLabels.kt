package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.weightUnitLabel

/**
 * User-facing labels for the exercise enums (plan §6.1/§6.2). Shared by the exercise
 * library, the exercise editor, and the routine editor's exercise picker so wording is
 * consistent everywhere — especially the dumbbell convention, which must always be explicit
 * (plan §6.2: "Do not mix conventions").
 */

/** CHEST → "Chest", … (all categories are single words). */
internal fun ExerciseCategory.displayLabel(): String =
    name.lowercase().replaceFirstChar { it.uppercase() }

internal fun ExerciseType.displayLabel(): String = when (this) {
    ExerciseType.WEIGHTED -> "Weighted"
    ExerciseType.BODYWEIGHT_PLUS_LOAD -> "Bodyweight + load"
    ExerciseType.BODYWEIGHT_ONLY -> "Bodyweight only"
    ExerciseType.REP_ONLY -> "Reps only"
    ExerciseType.TIMED -> "Timed"
}

/** Short explanation of the selected exercise type (shown under the type picker). */
internal fun ExerciseType.descriptionLabel(): String = when (this) {
    ExerciseType.WEIGHTED -> "Logged load is the primary metric (barbell, machine, cable, dumbbell)."
    ExerciseType.BODYWEIGHT_PLUS_LOAD ->
        "Bodyweight movement plus optional external load, e.g. weighted pull-ups."
    ExerciseType.BODYWEIGHT_ONLY -> "Bodyweight movement; no external load is logged."
    ExerciseType.REP_ONLY -> "Counted repetitions; weight is never recorded."
    ExerciseType.TIMED -> "Duration-based; actual reps stay empty."
}

internal fun WeightConvention.displayLabel(): String = when (this) {
    WeightConvention.NONE -> "No external load"
    WeightConvention.PER_ITEM -> "Per item (e.g. one dumbbell)"
    WeightConvention.COMBINED_TOTAL -> "Total load (e.g. barbell + plates)"
}

/**
 * Whether a type tracks external load at all. Loaded types must state PER_ITEM or
 * COMBINED_TOTAL; the others are NONE (mirrors the repository validation boundary).
 */
internal fun ExerciseType.allowsExternalLoad(): Boolean =
    this == ExerciseType.WEIGHTED || this == ExerciseType.BODYWEIGHT_PLUS_LOAD

// ---- set-logging semantics (Task 4, plan §7.2) ----

/**
 * Whether the active-workout set row shows a weight input. Only loaded types do: a
 * bodyweight-only, reps-only, or timed exercise has no external load to record, so no irrelevant
 * weight field is shown.
 */
internal fun ExerciseType.allowsWeightInput(): Boolean = allowsExternalLoad()

/** Whether the set row shows a repetition input. Timed exercises log duration, not reps. */
internal fun ExerciseType.showsRepsInput(): Boolean = this != ExerciseType.TIMED

internal fun Exercise.isTimedExercise(): Boolean = exerciseType == ExerciseType.TIMED

/**
 * Explicit weight label for the set row, so the dumbbell convention is never ambiguous while
 * training (plan §6.2: "do not mix conventions"). Bodyweight-plus-load means *additional*
 * external load on top of bodyweight, not total system load. The unit label reflects the
 * user's kg/lb preference (Task 6, KI-8) — the stored value stays canonical kilograms.
 */
internal fun Exercise.weightInputLabel(unit: WeightUnit = WeightUnit.KG): String {
    val unitLabel = weightUnitLabel(unit)
    return when {
        exerciseType == ExerciseType.BODYWEIGHT_PLUS_LOAD -> "Added load ($unitLabel)"
        weightConvention == WeightConvention.PER_ITEM -> "Weight per item ($unitLabel)"
        weightConvention == WeightConvention.COMBINED_TOTAL -> "Total load ($unitLabel)"
        else -> "Weight ($unitLabel)"
    }
}