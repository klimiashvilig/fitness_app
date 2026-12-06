package com.liftlog.app.ui.routines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.components.displayLabel
import com.liftlog.app.ui.components.filterExercises
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/** Upper bound for the picker list so search + category chips stay reachable on tall lists. */
private val PickerListMaxHeight = 420.dp

/** Upper bound for the slot-defaults sheet content (scrolls internally beyond it). */
private val SheetContentMaxHeight = 640.dp

/**
 * Routine editor (plan §6.3): create/rename/edit a routine, add/remove/reorder its
 * exercises, and configure each slot's default set count, target rep range, and optional
 * rest seconds. Duplicate creates an independent copy; delete is confirmed. Saving is
 * transactional in the repository, and routine edits never mutate completed sessions
 * (`workout_sessions.routine_id` is provenance-only with no FK, ARCHITECTURE.md §5.2).
 *
 * Reordering uses explicit move up/down controls (reliable, accessible, no drag-and-drop
 * gesture dependency); order is renumbered 1..n and persisted on save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineEditorScreen(
    routineId: String?,
    onBack: () -> Unit,
    onOpenRoutine: (String, Boolean) -> Unit,
    viewModel: RoutineEditorViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var slotEditorIndex by rememberSaveable { mutableIntStateOf(-1) }
    var deleteDialogOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(routineId) { viewModel.load(routineId) }

    // One-shot events: consume BEFORE acting so re-keying the effect cannot cancel the
    // in-flight snackbar/navigation.
    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            viewModel.consumeMessage()
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(state.openRoutineId) {
        val id = state.openRoutineId
        if (id != null) {
            val replace = state.replaceCurrent
            viewModel.consumeNavigation()
            onOpenRoutine(id, replace)
        }
    }
    LaunchedEffect(state.closed) {
        if (state.closed) onBack()
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = if (routineId == null) "New routine" else "Edit routine",
                onBack = onBack,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))

            state.errorMessage != null -> ErrorState(
                message = state.errorMessage!!,
                onRetry = { viewModel.load(routineId) },
                modifier = Modifier.padding(padding),
            )

            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(padding)
                    .testTag("routine_editor_list"),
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
                        label = { Text("Routine name") },
                        isError = state.nameError != null,
                        supportingText = state.nameError?.let { error -> { Text(error) } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("routine_name"),
                    )
                }

                item {
                    OutlinedTextField(
                        value = state.description,
                        onValueChange = viewModel::onDescriptionChange,
                        label = { Text("Description (optional)") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Exercises",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                        )
                        TextButton(
                            onClick = { pickerOpen = true },
                            enabled = state.availableExercises.isNotEmpty(),
                            modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(LiftLogSpacing.xs))
                            Text(text = "Add exercise")
                        }
                    }
                }

                if (state.slots.isEmpty()) {
                    item {
                        EmptyState(
                            title = "No exercises yet",
                            subtitle = "Add exercises to define the routine's order, default " +
                                "sets, target rep range, and rest.",
                        )
                    }
                } else {
                    // Positional keys: the same exercise may legitimately appear twice, and
                    // move up/down changes positions — index keys keep rows stable.
                    items(state.slots.size) { index ->
                        SlotRow(
                            index = index,
                            total = state.slots.size,
                            slot = state.slots[index],
                            onMoveUp = { viewModel.moveSlot(index, -1) },
                            onMoveDown = { viewModel.moveSlot(index, 1) },
                            onEditDefaults = { slotEditorIndex = index },
                            onRemove = { viewModel.removeSlot(index) },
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
                        Text(if (routineId == null) "Create routine" else "Save changes")
                    }
                }

                if (routineId != null) {
                    item {
                        OutlinedButton(
                            onClick = viewModel::duplicate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = LiftLogSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null)
                            Spacer(Modifier.width(LiftLogSpacing.xs))
                            Text(text = "Duplicate routine")
                        }
                    }
                    item {
                        TextButton(
                            onClick = { deleteDialogOpen = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = LiftLogSpacing.touchTargetMin),
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.error)
                            Spacer(Modifier.width(LiftLogSpacing.xs))
                            Text(
                                text = "Delete routine",
                                color = colors.error,
                            )
                        }
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        ExercisePickerSheet(
            exercises = state.availableExercises,
            onDismiss = { pickerOpen = false },
            onPick = { exercise ->
                viewModel.addExercise(exercise)
                pickerOpen = false
            },
        )
    }

    val editingSlot = state.slots.getOrNull(slotEditorIndex)
    if (editingSlot != null) {
        SlotDefaultsSheet(
            slot = editingSlot,
            onDismiss = { slotEditorIndex = -1 },
            onApply = { sets, repMin, repMax, rest ->
                viewModel.updateSlotDefaults(slotEditorIndex, sets, repMin, repMax, rest)
                slotEditorIndex = -1
            },
        )
    }

    if (deleteDialogOpen) {
        AlertDialog(
            onDismissRequest = { deleteDialogOpen = false },
            title = { Text("Delete routine?") },
            text = {
                Text(
                    "The routine and its exercise settings are deleted. Completed workouts " +
                        "keep their own records — your history is not affected.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteDialogOpen = false
                    viewModel.delete()
                }) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogOpen = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SlotRow(
    index: Int,
    total: Int,
    slot: RoutineSlotUi,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEditDefaults: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = LiftLogSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}.",
                style = MaterialTheme.typography.bodyLarge.tabular(),
                color = colors.textSecondary,
                modifier = Modifier.width(LiftLogSpacing.lg),
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = slot.exerciseName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("slot_name_$index"),
                    )
                    if (slot.isArchived) {
                        Spacer(Modifier.width(LiftLogSpacing.xxs))
                        MiniTag("Archived")
                    }
                }
                Text(
                    text = slotSummary(slot),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                )
            }
            IconButton(
                onClick = onMoveUp,
                enabled = index > 0,
                modifier = Modifier.testTag("slot_move_up_$index"),
            ) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up")
            }
            IconButton(
                onClick = onMoveDown,
                enabled = index < total - 1,
                modifier = Modifier.testTag("slot_move_down_$index"),
            ) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down")
            }
            IconButton(
                onClick = onEditDefaults,
                modifier = Modifier.testTag("slot_tune_$index"),
            ) {
                Icon(Icons.Filled.Tune, contentDescription = "Edit sets, target reps, and rest")
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.testTag("slot_remove_$index"),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Remove exercise from routine")
            }
        }
        HorizontalDivider(color = colors.divider)
    }
}

/** "3 × 6–8 · 90 s rest" style summary (tabular numerals). */
private fun slotSummary(slot: RoutineSlotUi): String = buildString {
    append(slot.targetSets)
    append(if (slot.targetSets == 1) " set" else " sets")
    val min = slot.defaultRepMin
    val max = slot.defaultRepMax
    if (min != null && max != null) {
        append(" × $min–$max")
    }
    slot.defaultRestSeconds?.let { append(" · $it s rest") }
}

/**
 * Per-slot defaults editor: target set count, optional target rep range (both bounds or
 * neither), optional rest seconds. Validation mirrors the repository boundary (plan §6.3,
 * ARCHITECTURE.md §5.3): sets >= 1, full-or-none rep range with min <= max, rest >= 0.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotDefaultsSheet(
    slot: RoutineSlotUi,
    onDismiss: () -> Unit,
    onApply: (targetSets: Int, repMin: Int?, repMax: Int?, restSeconds: Int?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var setsText by remember { mutableStateOf(slot.targetSets.toString()) }
    var repMinText by remember { mutableStateOf(slot.defaultRepMin?.toString().orEmpty()) }
    var repMaxText by remember { mutableStateOf(slot.defaultRepMax?.toString().orEmpty()) }
    var restText by remember { mutableStateOf(slot.defaultRestSeconds?.toString().orEmpty()) }

    val setsValue = setsText.trim().toIntOrNull()
    val setsError = when {
        setsText.isBlank() -> "Enter a set count"
        setsValue == null -> "Numbers only"
        setsValue < 1 -> "At least 1 set"
        else -> null
    }

    val repMinValue = repMinText.trim().toIntOrNull()
    val repMaxValue = repMaxText.trim().toIntOrNull()
    val repError = when {
        repMinText.isBlank() && repMaxText.isBlank() -> null // Unspecified target range
        repMinText.isBlank() || repMaxText.isBlank() -> "Enter both bounds or leave both empty"
        repMinValue == null || repMaxValue == null -> "Numbers only"
        repMinValue < 0 || repMaxValue < 0 -> "Reps must be 0 or more"
        repMinValue > repMaxValue -> "Minimum must not exceed maximum"
        else -> null
    }

    val restValue = restText.trim().toIntOrNull()
    val restError = when {
        restText.isBlank() -> null // No rest configured
        restValue == null -> "Numbers only"
        restValue < 0 -> "Rest must be 0 seconds or more"
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Scrollable + bounded content: on small screens (verified on the API 24 emulator)
        // an unbounded Column can extend past the sheet's viewport and clip the Apply
        // button out of reach. heightIn keeps the sheet predictable; verticalScroll
        // guarantees every control stays reachable at any screen size.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = SheetContentMaxHeight)
                .verticalScroll(rememberScrollState())
                .testTag("slot_defaults_sheet")
                .padding(horizontal = LiftLogSpacing.md)
                .padding(bottom = LiftLogSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
        ) {
            Text(
                text = "Exercise defaults",
                style = MaterialTheme.typography.titleLarge,
                color = LocalLiftLogColors.current.textPrimary,
            )
            Text(
                text = slot.exerciseName,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalLiftLogColors.current.textSecondary,
            )
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))

            OutlinedTextField(
                value = setsText,
                onValueChange = { setsText = it },
                label = { Text("Default sets") },
                isError = setsError != null,
                supportingText = setsError?.let { error -> { Text(error) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slot_sets"),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                OutlinedTextField(
                    value = repMinText,
                    onValueChange = { repMinText = it },
                    label = { Text("Target reps min") },
                    isError = repError != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slot_rep_min"),
                )
                OutlinedTextField(
                    value = repMaxText,
                    onValueChange = { repMaxText = it },
                    label = { Text("Target reps max") },
                    isError = repError != null,
                    supportingText = repError?.let { error -> { Text(error) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slot_rep_max"),
                )
            }

            OutlinedTextField(
                value = restText,
                onValueChange = { restText = it },
                label = { Text("Rest seconds (optional)") },
                isError = restError != null,
                supportingText = restError?.let { error -> { Text(error) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("slot_rest"),
            )

            Button(
                onClick = {
                    // Positional: onApply is a function-typed parameter (named args are
                    // prohibited for function-type values in Kotlin).
                    onApply(
                        setsValue!!,
                        if (repMinText.isBlank()) null else repMinValue,
                        if (repMaxText.isBlank()) null else repMaxValue,
                        if (restText.isBlank()) null else restValue,
                    )
                },
                enabled = setsError == null && repError == null && restError == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("sheet_apply"),
            ) {
                Text("Apply")
            }
        }
    }
}

/**
 * Exercise picker for routine slots: search + category filter (composing with AND),
 * built-in/custom labels, archived exercises excluded (the repository's default listing).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExercisePickerSheet(
    exercises: List<Exercise>,
    onDismiss: () -> Unit,
    onPick: (Exercise) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    var query by remember { mutableStateOf("") }
    var categoryName by remember { mutableStateOf<String?>(null) }
    val category = categoryName?.let { name ->
        ExerciseCategory.entries.firstOrNull { it.name == name }
    }
    val visible = filterExercises(exercises, query, category)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LiftLogSpacing.md),
        ) {
            Text(
                text = "Add exercise",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search exercises") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("picker_search"),
            )
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                item {
                    FilterChip(
                        selected = category == null,
                        onClick = { categoryName = null },
                        label = { Text("All") },
                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                    )
                }
                items(ExerciseCategory.entries.toList()) { exerciseCategory ->
                    FilterChip(
                        selected = category == exerciseCategory,
                        onClick = { categoryName = exerciseCategory.name },
                        label = { Text(exerciseCategory.displayLabel()) },
                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                    )
                }
            }
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
            if (visible.isEmpty()) {
                EmptyState(
                    title = "No matches",
                    subtitle = "Try a different search or category.",
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = PickerListMaxHeight)) {
                    items(visible, key = { it.exerciseId }) { exercise ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(exercise) }
                                .heightIn(min = LiftLogSpacing.touchTargetMin)
                                .padding(vertical = LiftLogSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = exercise.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.textPrimary,
                                )
                                Text(
                                    text = "${exercise.category.displayLabel()} · ${exercise.exerciseType.displayLabel()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                )
                            }
                            MiniTag(if (exercise.isCustom) "Custom" else "Built-in")
                        }
                        HorizontalDivider(color = colors.divider)
                    }
                }
            }
            Spacer(Modifier.heightIn(min = LiftLogSpacing.md))
        }
    }
}