package com.liftlog.app.ui.routines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.showsReps
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.common.TrackUnsavedEditorChanges
import com.liftlog.app.ui.common.UnsavedChangesDialog
import com.liftlog.app.ui.common.isRoutineDraftDirty
import com.liftlog.app.ui.common.routineDraftOf
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.ExercisePickerSheet
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.components.validateDurationRangeText
import com.liftlog.app.ui.components.validateRepRangeText
import com.liftlog.app.ui.components.validateSetCountText
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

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
    onSaved: (String) -> Unit = {},
    viewModel: RoutineEditorViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var slotEditorIndex by rememberSaveable { mutableIntStateOf(-1) }
    var deleteDialogOpen by rememberSaveable { mutableStateOf(false) }
    var discardDialogOpen by rememberSaveable { mutableStateOf(false) }

    // Unsaved-changes guard: every in-editor exit (top-bar back, system back) confirms first
    // while the draft differs from the loaded snapshot; a clean draft leaves immediately.
    // The same flag is registered with the shell's bottom-bar tab gate.
    val isDirty = isRoutineDraftDirty(state.initialDraft, routineDraftOf(state))
    val hasUnsavedDraft = isDirty && !state.closed
    val requestExit = {
        if (hasUnsavedDraft) discardDialogOpen = true else onBack()
    }
    BackHandler { requestExit() }
    TrackUnsavedEditorChanges(hasUnsavedDraft)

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
        if (state.closed) {
            // A successful save reports its confirmation on the screen the editor returns to;
            // a delete leaves silently.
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
                title = if (routineId == null) "New routine" else "Edit routine",
                onBack = requestExit,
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
            allowCreateCustom = true,
        )
    }

    val editingSlot = state.slots.getOrNull(slotEditorIndex)
    if (editingSlot != null) {
        SlotDefaultsSheet(
            slot = editingSlot,
            onDismiss = { slotEditorIndex = -1 },
            onApply = { sets, repMin, repMax, durationMin, durationMax, rest, noWeights ->
                viewModel.updateSlotDefaults(
                    slotEditorIndex,
                    sets,
                    repMin,
                    repMax,
                    durationMin,
                    durationMax,
                    rest,
                    noWeights,
                )
                slotEditorIndex = -1
            },
        )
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

@OptIn(ExperimentalLayoutApi::class)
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
                // The exercise name wraps in full — never truncated; the "Archived" tag
                // flows onto its own line when it does not fit beside it.
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
                ) {
                    Text(
                        text = slot.exerciseName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                        modifier = Modifier.testTag("slot_name_$index"),
                    )
                    if (slot.isArchived) {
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
    if (slot.noWeights) append(" · no weights")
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
    onApply: (
        targetSets: Int,
        repMin: Int?,
        repMax: Int?,
        durationMin: Int?,
        durationMax: Int?,
        restSeconds: Int?,
        noWeights: Boolean,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var setsText by remember { mutableStateOf(slot.targetSets.toString()) }
    var repMinText by remember { mutableStateOf(slot.defaultRepMin?.toString().orEmpty()) }
    var repMaxText by remember { mutableStateOf(slot.defaultRepMax?.toString().orEmpty()) }
    var durationMinText by remember {
        mutableStateOf(slot.defaultDurationMin?.toString().orEmpty())
    }
    var durationMaxText by remember {
        mutableStateOf(slot.defaultDurationMax?.toString().orEmpty())
    }
    var restText by remember { mutableStateOf(slot.defaultRestSeconds?.toString().orEmpty()) }
    var noWeights by remember { mutableStateOf(slot.noWeights) }

    val setsError = validateSetCountText(setsText)
    val setsValue = setsText.trim().toIntOrNull()

    val repMinValue = repMinText.trim().toIntOrNull()
    val repMaxValue = repMaxText.trim().toIntOrNull()
    val repError = validateRepRangeText(repMinText, repMaxText)

    // Target DURATION defaults (seconds) follow the same all-or-nothing rule inside the
    // 1..86 400 s engineering band (repository validation boundary).
    val durationMinValue = durationMinText.trim().toIntOrNull()
    val durationMaxValue = durationMaxText.trim().toIntOrNull()
    val durationError = validateDurationRangeText(durationMinText, durationMaxText)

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
        // Content scrolls: a drag inside the sheet must never dismiss or drag it. Dismissal
        // stays available via the Close button, the scrim tap, and system back.
        sheetGesturesEnabled = false,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Exercise defaults",
                    style = MaterialTheme.typography.titleLarge,
                    color = LocalLiftLogColors.current.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("slot_sheet_close")) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }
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

            if (slot.measurementMode.showsReps) {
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
            }

            if (slot.measurementMode.showsDuration) {
                // Routine-slot duration defaults are copied into set rows at session start
                // exactly like the rep defaults.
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
                            .testTag("slot_duration_min"),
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
                            .testTag("slot_duration_max"),
                    )
                }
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

            // "No weights" for THIS slot — offered only when the exercise's base load mode
            // allows load, mirroring the in-workout toggle. Sessions started from the routine
            // snapshot the flag into their session exercise.
            if (slot.baseAllowsWeight) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("slot_no_weights_row"),
                ) {
                    Text(
                        "No weights",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalLiftLogColors.current.textPrimary,
                    )
                    Spacer(Modifier.weight(1f))
                    Switch(
                        noWeights,
                        onCheckedChange = { noWeights = it },
                        modifier = Modifier.testTag("slot_no_weights"),
                    )
                }
            }

            Button(
                onClick = {
                    // Positional: onApply is a function-typed parameter (named args are
                    // prohibited for function-type values in Kotlin).
                    onApply(
                        setsValue!!,
                        if (repMinText.isBlank() || !slot.measurementMode.showsReps) null else repMinValue,
                        if (repMaxText.isBlank() || !slot.measurementMode.showsReps) null else repMaxValue,
                        if (durationMinText.isBlank() || !slot.measurementMode.showsDuration) {
                            null
                        } else {
                            durationMinValue
                        },
                        if (durationMaxText.isBlank() || !slot.measurementMode.showsDuration) {
                            null
                        } else {
                            durationMaxValue
                        },
                        if (restText.isBlank()) null else restValue,
                        noWeights,
                    )
                },
                enabled =
                    setsError == null && repError == null && durationError == null &&
                        restError == null,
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
