package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention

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