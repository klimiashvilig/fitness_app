package com.liftlog.app.ui.workout

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HighlightOff
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.ui.components.LiftLogDropdown
import com.liftlog.app.ui.components.LiftLogDropdownOption
import com.liftlog.app.ui.components.WeightUnitSelector
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.tabular

/**
 * The exercise-level SUMMARY row: one "All N sets" row carrying ONLY the channels the
 * exercise records and allows (weight + in-field kg/lb selector, reps dropdown, typed
 * duration), the warm-up count line and the "Show individual sets" toggle. Every typed
 * value is broadcast to all working sets through the ViewModel's per-set handlers, so
 * validation/debounce/flush/derived completion are the per-set ones; warm-ups are never
 * written here. The aggregate status line and the per-exercise adjustments (set count,
 * targets, no weights) live elsewhere: [ExerciseStatusLine] renders the ONE status line in
 * both card modes, and the Adjust sheet ([ExerciseAdjustSheet]) carries the rest.
 *
 * A MIXED channel shows a non-editable "Mixed" placeholder — tapping it (or the warm-up
 * line, or the toggle) opens the individual set rows instead of overwriting values.
 */
@Composable
fun ExerciseSummaryView(
    exerciseIndex: Int,
    exercise: WorkoutExerciseUi,
    editable: Boolean,
    viewModel: ActiveWorkoutViewModel,
    onShowIndividualSets: () -> Unit,
    onAdjust: () -> Unit,
    focusManager: FocusManager,
    pendingFirstInputFocus: Boolean = false,
    onFirstInputFocused: () -> Unit = {},
) {
    val colors = LocalLiftLogColors.current
    val summary = summarizeWorkingSets(exercise.sets)
    val warmUpCount = exercise.sets.count { it.isWarmup }

    // One-shot focus after an exercise is added: the FIRST input the exercise offers, in
    // layout order, takes focus. A MIXED channel is a placeholder, not an input — skipped.
    val weightFocusRequester = remember { FocusRequester() }
    val repsFocusRequester = remember { FocusRequester() }
    val durationFocusRequester = remember { FocusRequester() }
    LaunchedEffect(pendingFirstInputFocus) {
        if (pendingFirstInputFocus) {
            val target = when {
                exercise.allowsWeight && summary.weight.state != ChannelState.MIXED -> weightFocusRequester
                exercise.showsReps && summary.reps.state != ChannelState.MIXED -> repsFocusRequester
                exercise.showsDuration && summary.duration.state != ChannelState.MIXED -> durationFocusRequester
                else -> null
            }
            if (target != null) {
                // Focusing the new input IS the hand-off: the previously focused field loses
                // focus here, so no separate clear can race it.
                target.requestFocus()
            } else {
                // Nothing focusable on this card — clear the stale focus instead.
                focusManager.clearFocus()
            }
            onFirstInputFocused()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("exercise_summary_view_$exerciseIndex"),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "All ${summary.workingSetCount} sets",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("exercise_all_sets_$exerciseIndex"),
            )
            ExerciseAdjustButton(
                exerciseIndex = exerciseIndex,
                editable = editable,
                onAdjust = onAdjust,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
        ) {
            if (exercise.allowsWeight) {
                if (summary.weight.state == ChannelState.MIXED) {
                    MixedSummaryField(
                        label = "Weight",
                        testTag = "exercise_weight_all_$exerciseIndex",
                        onExpand = onShowIndividualSets,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    OutlinedTextField(
                        value = summary.weight.value.orEmpty(),
                        onValueChange = { value ->
                            broadcastWeightText(viewModel, exerciseIndex, exercise.sets, value)
                        },
                        enabled = editable,
                        label = { Text("Weight") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                broadcastWeightCommit(viewModel, exerciseIndex, exercise.sets)
                                focusManager.clearFocus()
                            },
                        ),
                        trailingIcon = {
                            WeightUnitSelector(
                                unit = summary.weightUnit ?: WeightUnit.KG,
                                onSelect = { unit ->
                                    broadcastWeightUnit(viewModel, exerciseIndex, exercise.sets, unit)
                                },
                                enabled = editable,
                                testTag = "exercise_weight_unit_all_$exerciseIndex",
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exercise_weight_all_$exerciseIndex")
                            .focusRequester(weightFocusRequester),
                    )
                }
            }
            if (exercise.showsReps) {
                val currentReps = summary.reps.value?.trim()?.toIntOrNull()
                if (summary.reps.state == ChannelState.MIXED) {
                    MixedSummaryField(
                        label = "Reps",
                        testTag = "exercise_reps_all_$exerciseIndex",
                        onExpand = onShowIndividualSets,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LiftLogDropdown(
                        label = "Reps",
                        selectedLabel = currentReps?.toString() ?: "—",
                        options = listOf(LiftLogDropdownOption(key = "none", label = "—")) +
                            repsOptions(currentReps).map { value ->
                                LiftLogDropdownOption(key = value.toString(), label = value.toString())
                            },
                        onSelect = { key ->
                            val text = if (key == "none") "" else key
                            broadcastRepsText(viewModel, exerciseIndex, exercise.sets, text)
                            broadcastRepsCommit(viewModel, exerciseIndex, exercise.sets)
                        },
                        testTag = "exercise_reps_all_$exerciseIndex",
                        enabled = editable,
                        modifier = Modifier.weight(1f),
                        focusRequester = repsFocusRequester,
                    )
                }
            }
            if (exercise.showsDuration) {
                if (summary.duration.state == ChannelState.MIXED) {
                    MixedSummaryField(
                        label = "Duration (s)",
                        testTag = "exercise_duration_all_$exerciseIndex",
                        onExpand = onShowIndividualSets,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    OutlinedTextField(
                        value = summary.duration.value.orEmpty(),
                        onValueChange = { value ->
                            broadcastDurationText(viewModel, exerciseIndex, exercise.sets, value)
                        },
                        enabled = editable,
                        label = { Text("Duration (s)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                broadcastDurationCommit(viewModel, exerciseIndex, exercise.sets)
                                focusManager.clearFocus()
                            },
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exercise_duration_all_$exerciseIndex")
                            .focusRequester(durationFocusRequester),
                    )
                }
            }
        }

        if (warmUpCount > 0) {
            TextButton(
                onClick = onShowIndividualSets,
                enabled = editable,
                modifier = Modifier
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("exercise_warmup_line_$exerciseIndex"),
            ) {
                Text(
                    text = if (warmUpCount == 1) "1 warm-up set" else "$warmUpCount warm-up sets",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        IndividualSetsToggle(
            expanded = false,
            onClick = onShowIndividualSets,
            exerciseIndex = exerciseIndex,
        )
    }
}

/**
 * The ONE aggregate line of an exercise card — status icon + "N of M sets logged" (+ failed
 * count + common target) — rendered in BOTH card modes so the expanded view never loses its
 * totals. The icon category never relies on color alone.
 */
@Composable
fun ExerciseStatusLine(exerciseIndex: Int, sets: List<WorkoutSetUi>) {
    val colors = LocalLiftLogColors.current
    val summary = summarizeWorkingSets(sets)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("exercise_status_row_$exerciseIndex"),
    ) {
        val (icon, tint) = when (summaryStatusIcon(summary)) {
            SummaryStatusIcon.NOT_LOGGED -> Icons.Filled.Check to colors.textSecondary
            SummaryStatusIcon.ALL_MET -> Icons.Filled.CheckCircle to colors.accent
            SummaryStatusIcon.SOME_FAILED -> Icons.Filled.HighlightOff to colors.error
        }
        Icon(
            imageVector = icon,
            contentDescription = summaryStatusText(summary),
            tint = tint,
        )
        Spacer(Modifier.width(LiftLogSpacing.xxs))
        Text(
            text = summaryStatusText(summary),
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = colors.textSecondary,
            modifier = Modifier.testTag("exercise_status_$exerciseIndex"),
        )
        val targetText = formatCommonRepTarget(summary.commonRepTarget)
            ?: formatCommonDurationTarget(summary.commonDurationTarget)
        if (targetText != null) {
            Spacer(Modifier.width(LiftLogSpacing.xxs))
            Text(
                text = targetText,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
            )
        }
    }
}

/**
 * The card's single "Adjust exercise" icon button: the entry point to the [ExerciseAdjustSheet]
 * (set count, targets, rest, no weights). Disabled while the workout is not editable.
 */
@Composable
fun ExerciseAdjustButton(
    exerciseIndex: Int,
    editable: Boolean,
    onAdjust: () -> Unit,
) {
    IconButton(
        onClick = onAdjust,
        enabled = editable,
        modifier = Modifier.testTag("exercise_adjust_$exerciseIndex"),
    ) {
        Icon(Icons.Outlined.Tune, contentDescription = "Adjust exercise")
    }
}

/**
 * The show/hide toggle for the individual set rows: "Show individual sets" while collapsed,
 * "Hide individual sets" at the top of the expanded list. The state is UI-only.
 */
@Composable
fun IndividualSetsToggle(expanded: Boolean, onClick: () -> Unit, exerciseIndex: Int) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .testTag("exercise_toggle_sets_$exerciseIndex"),
    ) {
        Icon(
            if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = null,
        )
        Spacer(Modifier.width(LiftLogSpacing.xxs))
        Text(
            text = if (expanded) "Hide individual sets" else "Show individual sets",
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/**
 * A non-editable field-shaped placeholder for a MIXED channel: it shows "Mixed", never
 * overwrites the individual values, and tapping it opens the individual set rows. The
 * transparent overlay above the disabled field receives the tap.
 */
@Composable
private fun MixedSummaryField(
    label: String,
    testTag: String,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        OutlinedTextField(
            value = "Mixed",
            onValueChange = {},
            enabled = false,
            readOnly = true,
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
        )
        // The transparent tap target above the disabled field opens the individual sets.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(onClick = onExpand),
        )
    }
}
