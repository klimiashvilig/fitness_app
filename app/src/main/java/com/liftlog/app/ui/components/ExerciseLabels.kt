package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.allowsExternalWeight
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

// ---- Task 7 dimensions (plan §24A.3): the authoritative configuration ----

internal fun LoadMode.displayLabel(): String = when (this) {
    LoadMode.EXTERNAL_WEIGHT -> "External weight"
    LoadMode.BODYWEIGHT_PLUS_LOAD -> "Bodyweight + load"
    LoadMode.BODYWEIGHT_ONLY -> "Bodyweight only"
    LoadMode.NO_EXTERNAL_LOAD -> "No external load"
}

internal fun LoadMode.descriptionLabel(): String = when (this) {
    LoadMode.EXTERNAL_WEIGHT -> "Logged load is the primary metric (barbell, machine, cable, dumbbell)."
    LoadMode.BODYWEIGHT_PLUS_LOAD ->
        "Bodyweight movement plus optional external load, e.g. weighted pull-ups."
    LoadMode.BODYWEIGHT_ONLY -> "Bodyweight movement; no external load is logged."
    LoadMode.NO_EXTERNAL_LOAD -> "No external load is recorded for this exercise."
}

internal fun MeasurementMode.displayLabel(): String = when (this) {
    MeasurementMode.REPS -> "Repetitions"
    MeasurementMode.DURATION -> "Duration (seconds)"
    MeasurementMode.REPS_AND_DURATION -> "Reps and duration"
}

internal fun MeasurementMode.descriptionLabel(): String = when (this) {
    MeasurementMode.REPS -> "Sets are counted in repetitions."
    MeasurementMode.DURATION -> "Sets are timed — actual duration in seconds per set."
    MeasurementMode.REPS_AND_DURATION ->
        "Each set records reps, duration, or both."
}

/** Whether a load mode's sets may record an external weight (mirrors the validation boundary). */
internal fun LoadMode.allowsWeightInput(): Boolean = allowsExternalWeight

/**
 * Explicit weight label for the set row, derived from the SESSION-EXERCISE SNAPSHOTS (Task 7,
 * plan §24A.5), so the dumbbell convention is never ambiguous while training and a later
 * exercise-library edit can never change how an existing session's weights are labelled.
 * Bodyweight-plus-load means *additional* external load on top of bodyweight, not total system
 * load. The unit label reflects the user's kg/lb preference (Task 6, KI-8) — the stored value
 * stays canonical kilograms.
 */
internal fun weightInputLabelFor(
    loadMode: LoadMode,
    convention: WeightConvention,
    unit: WeightUnit = WeightUnit.KG,
): String {
    val unitLabel = weightUnitLabel(unit)
    return when {
        loadMode == LoadMode.BODYWEIGHT_PLUS_LOAD -> "Added load ($unitLabel)"
        convention == WeightConvention.PER_ITEM -> "Weight per item ($unitLabel)"
        convention == WeightConvention.COMBINED_TOTAL -> "Total load ($unitLabel)"
        else -> "Weight ($unitLabel)"
    }
}