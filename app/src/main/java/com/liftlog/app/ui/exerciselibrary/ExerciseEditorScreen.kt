package com.liftlog.app.ui.exerciselibrary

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
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.allowsExternalLoad
import com.liftlog.app.ui.components.descriptionLabel
import com.liftlog.app.ui.components.displayLabel
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import kotlinx.coroutines.launch

/** Types offered when creating/editing a CUSTOM exercise. TIMED is a later enhancement
 * (plan §6.2 item 4) and is deliberately not selectable here; seeded TIMED rows (planks,
 * cardio machines) display read-only when opened. */
private val CUSTOM_SELECTABLE_TYPES = listOf(
    ExerciseType.WEIGHTED,
    ExerciseType.BODYWEIGHT_PLUS_LOAD,
    ExerciseType.BODYWEIGHT_ONLY,
    ExerciseType.REP_ONLY,
)

/**
 * Exercise editor (plan §6.2). Custom exercises: full edit (name, category, equipment,
 * type, weight convention, optional exercise-level target range, archive). Built-in
 * exercises: rename + archive only — type/category/convention are catalog-owned and shown
 * read-only (ARCHITECTURE.md §5.5). The dumbbell convention is always explicit
 * (PER_ITEM = one dumbbell vs COMBINED_TOTAL = total load); non-loaded types are NONE.
 * There is no delete — archiving preserves historical references.
 */
@Composable
fun ExerciseEditorScreen(
    exerciseId: String?,
    onBack: () -> Unit,
    viewModel: ExerciseEditorViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(exerciseId) { viewModel.load(exerciseId) }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            viewModel.consumeMessage()
            scope.launch { snackbarHostState.showSnackbar(message) }
        }
    }
    LaunchedEffect(state.saved) {
        if (state.saved) onBack()
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = when {
                    exerciseId == null -> "New exercise"
                    state.isBuiltIn -> "Built-in exercise"
                    else -> "Edit exercise"
                },
                onBack = onBack,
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
                            SectionLabel("Exercise type")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                                items(CUSTOM_SELECTABLE_TYPES) { exerciseType ->
                                    FilterChip(
                                        selected = state.exerciseType == exerciseType,
                                        onClick = { viewModel.onExerciseTypeChange(exerciseType) },
                                        label = { Text(exerciseType.displayLabel()) },
                                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                                    )
                                }
                            }
                            Caption(state.exerciseType.descriptionLabel())
                            // Timed exercises are a later enhancement (plan §6.2); seeded
                            // timed rows exist in the catalog but are not user-creatable yet.
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                            SectionLabel("Weight tracking")
                            if (state.exerciseType.allowsExternalLoad()) {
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
            "Built-in exercise — category, type, and weight convention are fixed by the " +
                "catalog. You can rename it or archive it; renaming propagates to history.",
        )
        InfoRow("Category", state.category.displayLabel())
        HorizontalDivider(color = colors.divider)
        InfoRow("Type", state.exerciseType.displayLabel())
        HorizontalDivider(color = colors.divider)
        InfoRow("Weight tracking", state.weightConvention.displayLabel())
        if (state.defaultRepMinText.isNotBlank() && state.defaultRepMaxText.isNotBlank()) {
            HorizontalDivider(color = colors.divider)
            InfoRow("Default target reps", "${state.defaultRepMinText}–${state.defaultRepMaxText}")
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