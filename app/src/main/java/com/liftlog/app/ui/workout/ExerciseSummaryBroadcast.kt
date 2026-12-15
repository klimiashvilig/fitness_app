package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.WeightUnit

/**
 * Exercise-level entry ("All N sets"): one typed value is broadcast to EVERY working set
 * through the ViewModel's EXISTING per-set handlers (onWeightTextChange/commitWeight,
 * onRepsTextChange/commitReps, onDurationTextChange/commitDuration and the per-set
 * unit-selection function), so validation, debounce, IME commit, the finish/exit flush, the
 * uncommitted-edit marker and derived completion behave exactly as they do per set. Warm-ups
 * are never touched — exercise-level entry only ever writes working sets.
 *
 * The summary field itself displays the shared value read back from the working sets'
 * buffers, so there is no parallel state to keep in sync.
 */

/** The indices of the working sets inside the exercise's full set list (warm-ups excluded). */
internal fun workingSetIndices(sets: List<WorkoutSetUi>): List<Int> =
    sets.indices.filter { !sets[it].isWarmup }

internal fun broadcastWeightText(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
    value: String,
) {
    workingSetIndices(sets).forEach { viewModel.onWeightTextChange(exerciseIndex, it, value) }
}

internal fun broadcastWeightCommit(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
) {
    workingSetIndices(sets).forEach { viewModel.commitWeight(exerciseIndex, it) }
}

internal fun broadcastRepsText(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
    value: String,
) {
    workingSetIndices(sets).forEach { viewModel.onRepsTextChange(exerciseIndex, it, value) }
}

internal fun broadcastRepsCommit(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
) {
    workingSetIndices(sets).forEach { viewModel.commitReps(exerciseIndex, it) }
}

internal fun broadcastDurationText(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
    value: String,
) {
    workingSetIndices(sets).forEach { viewModel.onDurationTextChange(exerciseIndex, it, value) }
}

internal fun broadcastDurationCommit(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
) {
    workingSetIndices(sets).forEach { viewModel.commitDuration(exerciseIndex, it) }
}

/** Declares the unit of the typed digits for every working set (digits never convert). */
internal fun broadcastWeightUnit(
    viewModel: ActiveWorkoutViewModel,
    exerciseIndex: Int,
    sets: List<WorkoutSetUi>,
    unit: WeightUnit,
) {
    workingSetIndices(sets).forEach { viewModel.onSetWeightUnitSelected(exerciseIndex, it, unit) }
}