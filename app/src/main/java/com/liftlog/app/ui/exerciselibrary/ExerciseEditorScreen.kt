package com.liftlog.app.ui.exerciselibrary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.tracksWeightConvention
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.descriptionLabel
import com.liftlog.app.ui.components.displayLabel
import com.liftlog.app.ui.common.TrackUnsavedEditorChanges
import com.liftlog.app.ui.common.UnsavedChangesDialog
import com.liftlog.app.ui.common.exerciseDraftOf
import com.liftlog.app.ui.common.isExerciseDraftDirty
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.showsReps
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import kotlinx.coroutines.launch

/** Task 7 (plan §24A.3): load handling and measurement mode are INDEPENDENT choices for
 * custom exercises — every combination is selectable (a weighted timed exercise is
 * representable). Built-in exercises stay frozen (D-T7-4) and never reach these pickers. */

/**
 * Exercise editor (plan §6.2, Task 7 §24A). Custom exercises: full edit (name, category,
 * equipment, load mode, measurement mode, weight convention, optional exercise-level target
 * ranges — reps and/or seconds, archive). Built-in exercises: rename + archive only —
 * configuration is catalog-owned and shown read-only (ARCHITECTURE.md §5.5, D-T7-4).
 * The dumbbell convention is always explicit (PER_ITEM = one dumbbell vs COMBINED_TOTAL =
 * total load); BODYWEIGHT_ONLY / NO_EXTERNAL_LOAD are NONE.
 * `exerciseType` is the deprecated legacy classification: not editable, shown read-only.
 * There is no delete — archiving preserves historical references.
 */
@Composable
fun ExerciseEditorScreen(
    exerciseId: String?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit = {},
    viewModel: ExerciseEditorViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var discardDialogOpen by rememberSaveable { mutableStateOf(false) }

    // Unsaved-changes guard: every exit (top-bar back, system back) confirms first while the
    // draft differs from the loaded snapshot; a clean draft leaves immediately. The same flag
    // is registered with the shell's bottom-bar tab gate.
    val isDirty = isExerciseDraftDirty(state.initialDraft, exerciseDraftOf(state))
    val hasUnsavedDraft = isDirty && !state.saved
    val requestExit = {
        if (hasUnsavedDraft) discardDialogOpen = true else onBack()
    }
    BackHandler { requestExit() }
    TrackUnsavedEditorChanges(hasUnsavedDraft)

    LaunchedEffect(exerciseId) { viewModel.load(exerciseId) }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            viewModel.consumeMessage()
            scope.launch { snackbarHostState.showSnackbar(message) }
        }
    }
    LaunchedEffect(state.saved) {
        if (state.saved) {
            // The confirmation is reported on the screen the editor returns to.
            state.savedConfirmation?.let { confirmation ->
                viewModel.consumeSavedConfirmation()
                onSaved(confirmation)
            }
            onBack()
        }
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = when {
                    exerciseId == null -> "New exercise"
                    state.isBuiltIn -> "Built-in exercise"
                    else -> "Edit exercise"
                },
                onBack = requestExit,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))

            state.errorMessage != null -> ErrorState(
                message = state.errorMessage!!,
                onRetry = { viewModel.load(exerciseId) },
                modifier = Modifier.padding(padding),
            )

            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag("exercise_editor_list"),
                contentPadding = PaddingValues(
                    start = LiftLogSpacing.md,
                    end = LiftLogSpacing.md,
                    top = LiftLogSpacing.sm,
                    bottom = LiftLogSpacing.lg,
                ),
                verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
            ) {
                item {
                    OutlinedTextField(
                        value = state.name,
                        onValueChange = viewModel::onNameChange,
                        label = { Text("Name") },
                        isError = state.nameError != null,
                        supportingText = state.nameError?.let { error -> { Text(error) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("exercise_name"),
                    )
                }

                if (state.isBuiltIn) {
                    item {
                        BuiltInInfoCard(state = state)
                    }
                } else {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                            SectionLabel("Category")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                                items(ExerciseCategory.entries.toList()) { exerciseCategory ->
                                    FilterChip(
                                        selected = state.category == exerciseCategory,
                                        onClick = { viewModel.onCategoryChange(exerciseCategory) },
                                        label = { Text(exerciseCategory.displayLabel()) },
                                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                                    )
                                }
                            }
                        }
                    }

                    item {
                        OutlinedTextField(
                            value = state.equipment,
                            onValueChange = viewModel::onEquipmentChange,
                            label = { Text("Equipment (optional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                            SectionLabel("Load handling")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                                items(LoadMode.entries.toList()) { loadMode ->
                                    FilterChip(
                                        selected = state.loadMode == loadMode,
                                        onClick = { viewModel.onLoadModeChange(loadMode) },
                                        label = { Text(loadMode.displayLabel()) },
                                        modifier = Modifier
                                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                                            .testTag("load_mode_chip_${loadMode.name}"),
                                    )
                                }
                            }
                            Caption(state.loadMode.descriptionLabel())
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                            SectionLabel("Measures")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                                items(MeasurementMode.entries.toList()) { measurementMode ->
                                    FilterChip(
                                        selected = state.measurementMode == measurementMode,
                                        onClick = { viewModel.onMeasurementModeChange(measurementMode) },
                                        label = { Text(measurementMode.displayLabel()) },
                                        modifier = Modifier
                                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                                            .testTag("measurement_mode_chip_${measurementMode.name}"),
                                    )
                                }
                            }
                            Caption(state.measurementMode.descriptionLabel())
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                            SectionLabel("Weight tracking")
                            if (state.loadMode.tracksWeightConvention) {
                                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                                    FilterChip(
                                        selected = state.weightConvention == WeightConvention.PER_ITEM,
                                        onClick = { viewModel.onWeightConventionChange(WeightConvention.PER_ITEM) },
                                        label = { Text("Per item") },
                                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                                    )
                                    FilterChip(
                                        selected = state.weightConvention == WeightConvention.COMBINED_TOTAL,
                                        onClick = { viewModel.onWeightConventionChange(WeightConvention.COMBINED_TOTAL) },
                                        label = { Text("Total load") },
                                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                                    )
                                }
                                Caption(state.weightConvention.displayLabel())
                            } else {
                                Caption(WeightConvention.NONE.displayLabel())
                            }
                        }
                    }

                    if (state.measurementMode.showsReps) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                                SectionLabel("Default target reps (optional)")
                                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                                    OutlinedTextField(
                                        value = state.defaultRepMinText,
                                        onValueChange = viewModel::onRepMinChange,
                                        label = { Text("Min") },
                                        isError = state.repRangeError != null,
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("exercise_rep_min"),
                                    )
                                    OutlinedTextField(
                                        value = state.defaultRepMaxText,
                                        onValueChange = viewModel::onRepMaxChange,
                                        label = { Text("Max") },
                                        isError = state.repRangeError != null,
                                        supportingText = state.repRangeError?.let { error -> { Text(error) } },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("exercise_rep_max"),
                                    )
                                }
                                Caption("Leave both empty for an unspecified target range.")
                            }
                        }
                    }

                    if (state.measurementMode.showsDuration) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                                SectionLabel("Default target duration, seconds (optional)")
                                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                                    OutlinedTextField(
                                        value = state.defaultDurationMinText,
                                        onValueChange = viewModel::onDurationMinChange,
                                        label = { Text("Min") },
                                        isError = state.durationRangeError != null,
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("exercise_duration_min"),
                                    )
                                    OutlinedTextField(
                                        value = state.defaultDurationMaxText,
                                        onValueChange = viewModel::onDurationMaxChange,
                                        label = { Text("Max") },
                                        isError = state.durationRangeError != null,
                                        supportingText = state.durationRangeError?.let { error -> { Text(error) } },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("exercise_duration_max"),
                                    )
                                }
                                Caption("Leave both empty for an unspecified target range.")
                            }
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LiftLogSpacing.touchTargetMin),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Archived",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                            )
                            Caption(
                                "Archived exercises are hidden from pickers but keep their " +
                                    "history. Exercises are never deleted.",
                            )
                        }
                        Switch(
                            checked = state.isArchived,
                            onCheckedChange = viewModel::onArchivedChange,
                            modifier = Modifier.testTag("exercise_archived_switch"),
                        )
                    }
                }

                item {
                    Button(
                        onClick = viewModel::save,
                        enabled = !state.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LiftLogSpacing.touchTargetMin),
                    ) {
                        Text(
                            when {
                                state.isArchived && exerciseId != null -> "Save & archive"
                                exerciseId == null -> "Create exercise"
                                else -> "Save changes"
                            },
                        )
                    }
                }
            }
        }
    }

    if (discardDialogOpen) {
        UnsavedChangesDialog(
            onKeepEditing = { discardDialogOpen = false },
            onDiscard = {
                discardDialogOpen = false
                onBack()
            },
        )
    }
}

/** Read-only catalog facts for built-in exercises (rename + archive are the only edits). */
@Composable
private fun BuiltInInfoCard(state: ExerciseEditorUiState) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
    ) {
        Caption(
            "Built-in exercise — category, load handling, measurement mode, and weight " +
                "convention are fixed by the catalog. You can rename it or archive it; " +
                "renaming propagates to history.",
        )
        InfoRow("Category", state.category.displayLabel())
        HorizontalDivider(color = colors.divider)
        InfoRow("Load handling", state.loadMode.displayLabel())
        HorizontalDivider(color = colors.divider)
        InfoRow("Measures", state.measurementMode.displayLabel())
        HorizontalDivider(color = colors.divider)
        InfoRow("Weight tracking", state.weightConvention.displayLabel())
        if (state.defaultRepMinText.isNotBlank() && state.defaultRepMaxText.isNotBlank()) {
            HorizontalDivider(color = colors.divider)
            InfoRow("Default target reps", "${state.defaultRepMinText}–${state.defaultRepMaxText}")
        }
        if (state.defaultDurationMinText.isNotBlank() && state.defaultDurationMaxText.isNotBlank()) {
            HorizontalDivider(color = colors.divider)
            InfoRow(
                "Default target duration",
                "${state.defaultDurationMinText}–${state.defaultDurationMaxText} s",
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalLiftLogColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = colors.textPrimary,
    )
}

@Composable
private fun Caption(text: String) {
    val colors = LocalLiftLogColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
    )
}