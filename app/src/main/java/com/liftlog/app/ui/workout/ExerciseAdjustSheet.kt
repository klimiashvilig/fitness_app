package com.liftlog.app.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.liftlog.app.domain.model.ExerciseAdjustPlan
import com.liftlog.app.ui.components.LiftLogDropdown
import com.liftlog.app.ui.components.LiftLogDropdownOption
import com.liftlog.app.ui.components.validateDurationRangeText
import com.liftlog.app.ui.components.validateRepRangeText
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.LiftLogSpacing

/** Upper bound for the sheet content (scrolls internally beyond it). */
private val AdjustSheetMaxHeight = 560.dp

/** The two confirmations an Apply can require, in the order they are asked. */
private enum class AdjustConfirmation { REMOVE_DATA, NO_WEIGHTS }

/**
 * The exercise "Adjust" sheet: working-set count, target ranges for EVERY working set
 * (warm-ups are never counted or changed), and the no-weights switch — the per-exercise
 * controls that used to live on the card. Nothing is written until Apply; the sheet builds
 * an [ExerciseAdjustPlan] carrying ONLY the aspects the user changed and hands it to the
 * ViewModel, which flushes pending edits and applies the plan atomically.
 *
 * Scrolling-content sheet convention: body-drag dismissal disabled, explicit Close (X) at
 * the top; dismissal paths are the X / Cancel, a scrim tap, and system back. When the
 * working sets carry DIFFERENT targets the fields show "Mixed" placeholders plus one hint
 * line; applying replaces them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseAdjustSheet(
    exercise: WorkoutExerciseUi,
    onDismiss: () -> Unit,
    onApply: (ExerciseAdjustPlan) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    // The starting picture is captured when the sheet opens; the plan compares against it,
    // so untouched fields are never rewritten.
    val initial = remember(exercise.sessionExerciseId) {
        adjustSheetInitial(
            sets = exercise.sets,
            noWeightsOn = exercise.noWeightsOn,
            showsReps = exercise.showsReps,
            showsDuration = exercise.showsDuration,
            restSeconds = exercise.restSeconds,
        )
    }
    var setCount by remember(exercise.sessionExerciseId) {
        mutableIntStateOf(initial.workingSetCount)
    }
    var repMin by remember(exercise.sessionExerciseId) { mutableStateOf(initial.repTarget.min) }
    var repMax by remember(exercise.sessionExerciseId) { mutableStateOf(initial.repTarget.max) }
    var repTouched by remember(exercise.sessionExerciseId) { mutableStateOf(false) }
    var durationMinText by remember(exercise.sessionExerciseId) {
        mutableStateOf(initial.durationTarget.min?.toString().orEmpty())
    }
    var durationMaxText by remember(exercise.sessionExerciseId) {
        mutableStateOf(initial.durationTarget.max?.toString().orEmpty())
    }
    var noWeights by remember(exercise.sessionExerciseId) { mutableStateOf(initial.noWeightsOn) }
    var restText by remember(exercise.sessionExerciseId) {
        mutableStateOf(initial.restSeconds?.toString().orEmpty())
    }
    var pendingConfirmation by remember { mutableStateOf<AdjustConfirmation?>(null) }

    val repError = if (exercise.showsReps) {
        validateRepRangeText(repMin?.toString().orEmpty(), repMax?.toString().orEmpty())
    } else {
        null
    }
    val durationError = if (exercise.showsDuration) {
        validateDurationRangeText(durationMinText, durationMaxText)
    } else {
        null
    }
    val restError = validateRestSecondsText(restText)
    val applyEnabled = repError == null && durationError == null && restError == null

    fun currentValues() = AdjustSheetCurrent(
        workingSetCount = setCount,
        repMin = if (exercise.showsReps) repMin else null,
        repMax = if (exercise.showsReps) repMax else null,
        durationMinText = if (exercise.showsDuration) durationMinText else "",
        durationMaxText = if (exercise.showsDuration) durationMaxText else "",
        noWeights = noWeights,
        restText = restText,
    )

    fun requestApply() {
        val plan = buildAdjustPlan(initial, currentValues())
        val removal = adjustSetsToRemove(exercise.sets, plan)
        val weightedSets = exercise.sets.count { it.weightKg != null }
        pendingConfirmation = when {
            adjustRemovalTouchesData(removal) -> AdjustConfirmation.REMOVE_DATA
            plan.noWeights == true && weightedSets > 0 -> AdjustConfirmation.NO_WEIGHTS
            else -> null
        }
        if (pendingConfirmation == null) onApply(plan)
    }

    fun proceedAfterRemovalConfirmation() {
        val plan = buildAdjustPlan(initial, currentValues())
        val weightedSets = exercise.sets.count { it.weightKg != null }
        pendingConfirmation =
            if (plan.noWeights == true && weightedSets > 0) AdjustConfirmation.NO_WEIGHTS else null
        if (pendingConfirmation == null) onApply(plan)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Content scrolls: a drag inside the sheet must never dismiss or drag it. Dismissal
        // stays available via the Close button, the scrim tap, and system back.
        sheetGesturesEnabled = false,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = AdjustSheetMaxHeight)
                .verticalScroll(rememberScrollState())
                .testTag("exercise_adjust_sheet")
                .padding(horizontal = LiftLogSpacing.md)
                .padding(bottom = LiftLogSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The exercise name in FULL — it wraps, never truncates.
                Text(
                    text = exercise.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("adjust_sheet_title"),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("adjust_close")) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))

            LiftLogDropdown(
                label = "Working sets",
                selectedLabel = setCount.toString(),
                options = adjustSetCountOptions(initial.workingSetCount).map { value ->
                    LiftLogDropdownOption(key = value.toString(), label = value.toString())
                },
                onSelect = { key -> setCount = key.toIntOrNull() ?: setCount },
                testTag = "adjust_sets",
                modifier = Modifier.fillMaxWidth(),
            )

            if (exercise.showsReps) {
                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                    LiftLogDropdown(
                        label = "Target reps min",
                        selectedLabel = adjustTargetLabel(initial.repMixed, repTouched, repMin),
                        options = repDropdownOptions(repMin),
                        onSelect = { key ->
                            repTouched = true
                            repMin = if (key == "none") null else key.toIntOrNull()
                        },
                        testTag = "adjust_rep_min",
                        modifier = Modifier.weight(1f),
                    )
                    LiftLogDropdown(
                        label = "Target reps max",
                        selectedLabel = adjustTargetLabel(initial.repMixed, repTouched, repMax),
                        options = repDropdownOptions(repMax),
                        onSelect = { key ->
                            repTouched = true
                            repMax = if (key == "none") null else key.toIntOrNull()
                        },
                        testTag = "adjust_rep_max",
                        modifier = Modifier.weight(1f),
                    )
                }
                repError?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                    )
                }
            }

            if (exercise.showsDuration) {
                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                    OutlinedTextField(
                        value = durationMinText,
                        onValueChange = { durationMinText = it },
                        label = { Text("Target duration min (s)") },
                        isError = durationError != null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_duration_min"),
                    )
                    OutlinedTextField(
                        value = durationMaxText,
                        onValueChange = { durationMaxText = it },
                        label = { Text("Target duration max (s)") },
                        isError = durationError != null,
                        supportingText = durationError?.let { error -> { Text(error) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("adjust_duration_max"),
                    )
                }
            }

            if (initial.repMixed || initial.durationMixed) {
                Text(
                    text = "Sets have different targets; applying replaces them",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("adjust_mixed_hint"),
                )
            }

            // Rest between sets: a STORED-only value on the session exercise — the app never
            // runs a timer from it. Blank clears a stored rest.
            OutlinedTextField(
                value = restText,
                onValueChange = { restText = it },
                label = { Text("Rest between sets (seconds)") },
                isError = restError != null,
                supportingText = restError?.let { error -> { Text(error) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("adjust_rest"),
            )

            if (exercise.baseAllowsWeight) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "No weights",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                    )
                    Spacer(Modifier.weight(1f))
                    Switch(
                        checked = noWeights,
                        onCheckedChange = { noWeights = it },
                        modifier = Modifier.testTag("adjust_no_weights"),
                    )
                }
            }

            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("adjust_cancel"),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = { requestApply() },
                    enabled = applyEnabled,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("adjust_apply"),
                ) {
                    Text("Apply")
                }
            }
        }
    }

    val confirmation = pendingConfirmation
    if (confirmation == AdjustConfirmation.REMOVE_DATA) {
        val plan = buildAdjustPlan(initial, currentValues())
        val removed = adjustSetsToRemove(exercise.sets, plan).size
        AlertDialog(
            onDismissRequest = { pendingConfirmation = null },
            title = {
                Text(
                    if (removed == 1) "Remove 1 set that contains data?"
                    else "Remove $removed sets that contain data?",
                )
            },
            text = {
                Text(
                    "The last $removed " +
                        (if (removed == 1) "working set holds" else "working sets hold") +
                        " logged or typed values. Removing " +
                        (if (removed == 1) "it" else "them") +
                        " deletes those values from this workout — previous workouts are " +
                        "not affected.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { proceedAfterRemovalConfirmation() },
                    modifier = Modifier.testTag("adjust_remove_confirm"),
                ) {
                    Text("Remove", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingConfirmation = null },
                    modifier = Modifier.testTag("adjust_remove_cancel"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
    if (confirmation == AdjustConfirmation.NO_WEIGHTS) {
        val weighted = exercise.sets.count { it.weightKg != null }
        AlertDialog(
            onDismissRequest = { pendingConfirmation = null },
            title = { Text("Turn off weights?") },
            text = {
                Text(
                    "This clears the logged weights of $weighted " +
                        (if (weighted == 1) "set" else "sets") +
                        " in this exercise. Reps and durations are kept.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingConfirmation = null
                        onApply(buildAdjustPlan(initial, currentValues()))
                    },
                    modifier = Modifier.testTag("adjust_no_weights_confirm"),
                ) {
                    Text("Turn off weights", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingConfirmation = null },
                    modifier = Modifier.testTag("adjust_no_weights_cancel"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

/** The displayed value of a target dropdown: "Mixed" until the user touches a mixed field. */
private fun adjustTargetLabel(mixed: Boolean, touched: Boolean, value: Int?): String = when {
    mixed && !touched -> "Mixed"
    else -> value?.toString() ?: "—"
}

/** Rep dropdown options: the shared 0..100 list plus the current value, with a clear choice. */
private fun repDropdownOptions(current: Int?): List<LiftLogDropdownOption> =
    listOf(LiftLogDropdownOption(key = "none", label = "—")) +
        repsOptions(current).map { value -> LiftLogDropdownOption(key = value.toString(), label = value.toString()) }
