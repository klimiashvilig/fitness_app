package com.liftlog.app.ui.components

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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.showsReps
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.workout.repsOptions

/** Upper bound for the setup sheet content (scrolls internally beyond it). */
private val SetupSheetMaxHeight = 560.dp

/** Options for the set-count dropdown: 1..10 working sets. */
private val SetupSetCountOptions = (1..10).toList()

/**
 * The "Set up exercise" step shown after an exercise is picked (or created) for a live
 * workout: how many working sets to create, and the target ranges the exercise records —
 * rep min/max chosen from dropdowns, duration min/max typed in seconds. Targets are prefilled
 * from the exercise's own defaults when present and stay optional (an empty target can never
 * mark a set failed). Confirming delivers the [ExerciseSetupPlan]; dismissing adds nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseSetupSheet(
    exercise: Exercise,
    onDismiss: () -> Unit,
    onConfirm: (ExerciseSetupPlan) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    var setCount by rememberSaveable { mutableStateOf(DEFAULT_SETUP_SETS) }
    var repMin by rememberSaveable { mutableStateOf(exercise.defaultRepMin?.toString()) }
    var repMax by rememberSaveable { mutableStateOf(exercise.defaultRepMax?.toString()) }
    var durationMinText by rememberSaveable {
        mutableStateOf(exercise.defaultDurationMinSeconds?.toString().orEmpty())
    }
    var durationMaxText by rememberSaveable {
        mutableStateOf(exercise.defaultDurationMaxSeconds?.toString().orEmpty())
    }

    val durationError =
        if (exercise.measurementMode.showsDuration) {
            validateDurationRangeText(durationMinText, durationMaxText)
        } else {
            null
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
                .heightIn(max = SetupSheetMaxHeight)
                .verticalScroll(rememberScrollState())
                .testTag("exercise_setup_sheet")
                .padding(horizontal = LiftLogSpacing.md)
                .padding(bottom = LiftLogSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Set up exercise",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("setup_close")) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }
            Text(
                text = exercise.name,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))

            LiftLogDropdown(
                label = "Sets",
                selectedLabel = setCount.toString(),
                options = SetupSetCountOptions.map { value ->
                    LiftLogDropdownOption(key = value.toString(), label = value.toString())
                },
                onSelect = { key -> setCount = key.toIntOrNull() ?: DEFAULT_SETUP_SETS },
                testTag = "setup_sets",
                modifier = Modifier.fillMaxWidth(),
            )

            if (exercise.measurementMode.showsReps) {
                // Rep targets are CHOSEN from the same dropdown options as the in-workout
                // reps field; "—" keeps the target empty (optional).
                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                    LiftLogDropdown(
                        label = "Target reps min",
                        selectedLabel = repMin ?: "—",
                        options = targetRepDropdownOptions(repMin?.toIntOrNull()),
                        onSelect = { key -> repMin = if (key == "none") null else key },
                        testTag = "setup_rep_min",
                        modifier = Modifier.weight(1f),
                    )
                    LiftLogDropdown(
                        label = "Target reps max",
                        selectedLabel = repMax ?: "—",
                        options = targetRepDropdownOptions(repMax?.toIntOrNull()),
                        onSelect = { key -> repMax = if (key == "none") null else key },
                        testTag = "setup_rep_max",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (exercise.measurementMode.showsDuration) {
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
                            .testTag("setup_duration_min"),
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
                            .testTag("setup_duration_max"),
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
                        .testTag("setup_cancel"),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        onConfirm(
                            ExerciseSetupPlan(
                                setCount = setCount,
                                targetRepMin =
                                    if (exercise.measurementMode.showsReps) repMin?.toIntOrNull() else null,
                                targetRepMax =
                                    if (exercise.measurementMode.showsReps) repMax?.toIntOrNull() else null,
                                targetDurationMinSeconds =
                                    if (exercise.measurementMode.showsDuration && durationMinText.isNotBlank()) {
                                        durationMinText.trim().toInt()
                                    } else {
                                        null
                                    },
                                targetDurationMaxSeconds =
                                    if (exercise.measurementMode.showsDuration && durationMaxText.isNotBlank()) {
                                        durationMaxText.trim().toInt()
                                    } else {
                                        null
                                    },
                            ),
                        )
                    },
                    enabled = durationError == null,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("setup_confirm"),
                ) {
                    Text("Add")
                }
            }
        }
    }
}

/** Rep dropdown options for a target bound: the explicit "—" (empty) plus every rep value. */
private fun targetRepDropdownOptions(current: Int?): List<LiftLogDropdownOption> =
    listOf(LiftLogDropdownOption(key = "none", label = "—")) +
        repsOptions(current).map { value ->
            LiftLogDropdownOption(key = value.toString(), label = value.toString())
        }

private const val DEFAULT_SETUP_SETS = 3