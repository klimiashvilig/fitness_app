package com.liftlog.app.ui.workout

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.weightUnitLabel
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.ExercisePickerSheet
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import java.text.DateFormat
import java.util.Date

/** Scroll cap for the per-set details sheet (bounded + scrollable, as in the routine editor). */
private val SetSheetMaxHeight = 560.dp

/**
 * Active workout screen (plan §7, ARCHITECTURE.md §7): the workout-execution surface used
 * between sets. Everything shown is read from the encrypted database and every edit is written
 * straight back through the repository — there is no Save button and no in-memory source of
 * truth, so rotation, navigation, force-stop, and process death cannot lose logged data (§7.3).
 *
 * Speed rules honored here: one row per set with direct numeric entry plus ± steppers, an
 * explicit completion control that is never implied by entering values, warm-up sets
 * visually distinguished, target ranges shown separately from actual reps, and a collapsed
 * exercise header for scanning the session.
 *
 * Units: weights are stored in canonical kilograms (ARCHITECTURE.md §5.1). A kg/lb preference
 * does not exist yet, so the approved kg default is used and no conversion is applied at the
 * boundary (recorded as a Task 4 limitation rather than inventing a second preference system).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutScreen(
    sessionId: String,
    onBack: () -> Unit,
    viewModel: ActiveWorkoutViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var setDetailsIndex by rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
    var removeExerciseIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var removeSetIndex by rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
    val collapsedExercises = rememberSaveable { mutableStateListOf<String>() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(sessionId) { viewModel.load(sessionId) }

    // Task 5 corrective pass: EVERY exit path — the top-bar back, the completed-session Done,
    // the summary's Done, and the system/gesture back — routes through the ViewModel's flush
    // gate, so pending debounced edits are written through before the screen pops and no route
    // can bypass the flush. Invalid text blocks the exit and stays visible in the editor.
    val requestExit = { viewModel.requestExit(onBack) }
    BackHandler { requestExit() }

    // KI-11 fix (Task 5 final polish): ONE screen-level collector for the ViewModel's buffered
    // one-shot snackbar events. `showSnackbar` suspends until the snackbar is dismissed, so a
    // second event arriving mid-display is queued — never lost, and never cancelling the first
    // (the old consume-then-show LaunchedEffect pattern re-keyed on state and cancelled the
    // suspended showSnackbar, which made these messages effectively invisible).
    //
    // Task 5 final corrective pass: collection is lifecycle-aware. Switching tabs keeps this
    // destination's ViewModel on the nav back stack while its composable is gone; the old
    // unlimited Channel kept buffering every message emitted in that window and could resurface
    // them on return. The stream is now a `replay = 0` SharedFlow AND collection runs only while
    // the lifecycle is at least STARTED — an event emitted while the screen is inactive has no
    // subscriber, so it is discarded and can never be shown later.
    LaunchedEffect(viewModel) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.snackbarMessages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    // Task 5 final polish (issue 1): transient overlays — the exercise picker, the set-details
    // sheet, and both removal confirmations — must not stay interactive while the exit flush is
    // in flight. They are dismissed as soon as `isExiting` is set; the ViewModel's callback
    // guards remain the authoritative second line of defense, and the exit routes are untouched.
    LaunchedEffect(state.isExiting) {
        if (state.isExiting) {
            pickerOpen = false
            setDetailsIndex = null
            removeExerciseIndex = null
            removeSetIndex = null
        }
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = state.sessionName.ifBlank { "Workout" },
                onBack = requestExit,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))

            state.errorMessage != null -> ErrorState(
                message = state.errorMessage!!,
                onRetry = { viewModel.load(sessionId) },
                modifier = Modifier.padding(padding),
            )

            state.showSummary -> WorkoutSummaryView(
                state = state,
                padding = padding,
                onEdit = viewModel::resumeEditing,
                onNotesChange = viewModel::onSessionNotesChange,
                onNotesCommit = viewModel::commitSessionNotes,
                onDone = requestExit,
            )

            else -> ActiveWorkoutList(
                state = state,
                padding = padding,
                focusManager = focusManager,
                collapsedExercises = collapsedExercises,
                onAddExercise = { pickerOpen = true },
                onToggleExercise = { id ->
                    if (!collapsedExercises.remove(id)) collapsedExercises.add(id)
                },
                onMoveExercise = viewModel::moveExercise,
                onRequestRemoveExercise = { index -> removeExerciseIndex = index },
                onAddSet = viewModel::addSet,
                onMoveSet = viewModel::moveSet,
                onOpenSetDetails = { exerciseIndex, setIndex -> setDetailsIndex = exerciseIndex to setIndex },
                onWeightText = viewModel::onWeightTextChange,
                onWeightCommit = viewModel::commitWeight,
                onRepsText = viewModel::onRepsTextChange,
                onRepsCommit = viewModel::commitReps,
                onDurationText = viewModel::onDurationTextChange,
                onDurationCommit = viewModel::commitDuration,
                onAdjustWeight = viewModel::adjustWeight,
                onAdjustReps = viewModel::adjustReps,
                onAdjustDuration = viewModel::adjustDuration,
                onToggleWarmup = viewModel::toggleWarmup,
                onToggleComplete = viewModel::toggleComplete,
                onPrefill = viewModel::prefillFromPrevious,
                onExerciseNotes = viewModel::onExerciseNotesChange,
                onExerciseNotesCommit = viewModel::commitExerciseNotes,
                onSessionNotes = viewModel::onSessionNotesChange,
                onSessionNotesCommit = viewModel::commitSessionNotes,
                onFinish = viewModel::finish,
                onDone = requestExit,
            )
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

    val details = setDetailsIndex
    if (details != null) {
        val (exerciseIndex, setIndex) = details
        val set = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)
        if (set != null) {
            SetDetailsSheet(
                exerciseIndex = exerciseIndex,
                setIndex = setIndex,
                set = set,
                editable = !state.isExiting,
                onDismiss = { setDetailsIndex = null },
                onTargetChange = { min, max ->
                    viewModel.onTargetTextChange(exerciseIndex, setIndex, min, max)
                    viewModel.commitTarget(exerciseIndex, setIndex)
                },
                onTargetDurationChange = { min, max ->
                    viewModel.onTargetDurationTextChange(exerciseIndex, setIndex, min, max)
                    viewModel.commitTargetDuration(exerciseIndex, setIndex)
                },
                onRirChange = { rir ->
                    viewModel.onRirTextChange(exerciseIndex, setIndex, rir)
                    viewModel.commitRir(exerciseIndex, setIndex)
                },
                onRemove = {
                    setDetailsIndex = null
                    removeSetIndex = exerciseIndex to setIndex
                },
            )
        }
    }

    val removingExercise = removeExerciseIndex
    if (removingExercise != null) {
        val exercise = state.exercises.getOrNull(removingExercise)
        if (exercise != null) {
            AlertDialog(
                onDismissRequest = { removeExerciseIndex = null },
                title = { Text("Remove ${exercise.name}?") },
                text = {
                    Text(
                        "The exercise and its ${exercise.sets.size} " +
                            (if (exercise.sets.size == 1) "set" else "sets") +
                            " are removed from this workout. The exercise stays in your library.",
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        removeExerciseIndex = null
                        viewModel.removeExercise(removingExercise)
                    }) {
                        Text("Remove", color = colors.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { removeExerciseIndex = null }) { Text("Cancel") }
                },
            )
        }
    }

    val removingSet = removeSetIndex
    if (removingSet != null) {
        val (exerciseIndex, setIndex) = removingSet
        val set = state.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)
        if (set != null) {
            val hasData = set.weightKg != null || set.actualReps != null ||
                set.actualDurationSeconds != null || set.rir != null ||
                set.isCompleted || set.isWarmup
            AlertDialog(
                onDismissRequest = { removeSetIndex = null },
                title = { Text("Remove set ${set.setNumber}?") },
                text = {
                    Text(
                        if (hasData) {
                            "This set has logged values. Removing it deletes them from this " +
                                "workout — previous workouts are not affected."
                        } else {
                            "The empty set is removed from this exercise."
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        removeSetIndex = null
                        viewModel.removeSet(exerciseIndex, setIndex)
                    }) {
                        Text("Remove", color = colors.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { removeSetIndex = null }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun ActiveWorkoutList(
    state: ActiveWorkoutUiState,
    padding: PaddingValues,
    focusManager: FocusManager,
    collapsedExercises: List<String>,
    onAddExercise: () -> Unit,
    onToggleExercise: (String) -> Unit,
    onMoveExercise: (Int, Int) -> Unit,
    onRequestRemoveExercise: (Int) -> Unit,
    onAddSet: (Int) -> Unit,
    onMoveSet: (Int, Int, Int) -> Unit,
    onOpenSetDetails: (Int, Int) -> Unit,
    onWeightText: (Int, Int, String) -> Unit,
    onWeightCommit: (Int, Int) -> Unit,
    onRepsText: (Int, Int, String) -> Unit,
    onRepsCommit: (Int, Int) -> Unit,
    onDurationText: (Int, Int, String) -> Unit,
    onDurationCommit: (Int, Int) -> Unit,
    onAdjustWeight: (Int, Int, Double) -> Unit,
    onAdjustReps: (Int, Int, Int) -> Unit,
    onAdjustDuration: (Int, Int, Int) -> Unit,
    onToggleWarmup: (Int, Int, Boolean) -> Unit,
    onToggleComplete: (Int, Int, Boolean) -> Unit,
    onPrefill: (Int) -> Unit,
    onExerciseNotes: (Int, String) -> Unit,
    onExerciseNotesCommit: (Int) -> Unit,
    onSessionNotes: (String) -> Unit,
    onSessionNotesCommit: () -> Unit,
    onFinish: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    // Task 5 corrective follow-up: while the exit flush is in flight the whole editor is
    // read-only — every input/mutation control below is disabled (the ViewModel's callback
    // guards are the second line of defense). Exit routes (Done/Back) stay active on purpose.
    val editable = !state.isExiting
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(padding)
            .testTag("workout_list"),
        contentPadding = PaddingValues(
            start = LiftLogSpacing.md,
            end = LiftLogSpacing.md,
            top = LiftLogSpacing.sm,
            bottom = LiftLogSpacing.lg,
        ),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                Text(
                    text = state.sessionName.ifBlank { "Workout" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                Text(
                    text = sessionSubtitle(state),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                )
            }
        }

        if (state.exercises.isEmpty()) {
            item {
                EmptyState(
                    title = "No exercises yet",
                    subtitle = "Add exercises from your library to start logging sets.",
                )
            }
        } else {
            items(state.exercises.size) { index ->
                val exercise = state.exercises[index]
                ExerciseBlock(
                    index = index,
                    total = state.exercises.size,
                    exercise = exercise,
                    weightUnit = state.weightUnit,
                    editable = editable,
                    expanded = exercise.sessionExerciseId !in collapsedExercises,
                    onToggle = { onToggleExercise(exercise.sessionExerciseId) },
                    onMoveUp = { onMoveExercise(index, -1) },
                    onMoveDown = { onMoveExercise(index, 1) },
                    onRemove = { onRequestRemoveExercise(index) },
                    onAddSet = { onAddSet(index) },
                    onMoveSet = { setIndex, delta -> onMoveSet(index, setIndex, delta) },
                    onOpenSetDetails = { setIndex -> onOpenSetDetails(index, setIndex) },
                    onWeightText = { setIndex, value -> onWeightText(index, setIndex, value) },
                    onWeightCommit = { setIndex -> onWeightCommit(index, setIndex) },
                    onRepsText = { setIndex, value -> onRepsText(index, setIndex, value) },
                    onRepsCommit = { setIndex -> onRepsCommit(index, setIndex) },
                    onDurationText = { setIndex, value -> onDurationText(index, setIndex, value) },
                    onDurationCommit = { setIndex -> onDurationCommit(index, setIndex) },
                    onAdjustWeight = { setIndex, delta -> onAdjustWeight(index, setIndex, delta) },
                    onAdjustReps = { setIndex, delta -> onAdjustReps(index, setIndex, delta) },
                    onAdjustDuration = { setIndex, delta -> onAdjustDuration(index, setIndex, delta) },
                    onToggleWarmup = { setIndex, value -> onToggleWarmup(index, setIndex, value) },
                    onToggleComplete = { setIndex, value -> onToggleComplete(index, setIndex, value) },
                    onPrefill = { onPrefill(index) },
                    onNotes = { value -> onExerciseNotes(index, value) },
                    onNotesCommit = { onExerciseNotesCommit(index) },
                    focusManager = focusManager,
                )
            }
        }

        item {
            TextButton(
                onClick = onAddExercise,
                enabled = editable,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("add_exercise_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(LiftLogSpacing.xs))
                Text(text = "Add exercise")
            }
        }

        item {
            OutlinedTextField(
                value = state.sessionNotesText,
                onValueChange = onSessionNotes,
                enabled = editable,
                keyboardActions = KeyboardActions(onDone = { onSessionNotesCommit() }),
                label = { Text("Session notes (optional)") },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("session_notes"),
            )
        }

        item {
            if (state.completedAt != null) {
                // Task 5 (KI-10): a COMPLETED session being edited (post-completion "Edit
                // sets" or the History detail's edit route). The write model is autosave —
                // say so explicitly — and the completion timestamp is never touched here,
                // so there is nothing to "finish": an explicit Done replaces the inert
                // Finish button.
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                    Text(
                        text = "This workout is finished — changes save automatically and the " +
                            "completion date stays as it is.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag("completed_edit_notice"),
                    )
                    Button(
                        onClick = onDone,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                            .testTag("completed_edit_done"),
                    ) {
                        Text(text = "Done")
                    }
                }
            } else {
                Button(
                    onClick = onFinish,
                    enabled = !state.isFinishing && editable,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("finish_workout"),
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(LiftLogSpacing.xs))
                    Text(text = if (state.isFinishing) "Finishing…" else "Finish workout")
                }
            }
        }
    }
}

@Composable
private fun ExerciseBlock(
    index: Int,
    total: Int,
    exercise: WorkoutExerciseUi,
    weightUnit: WeightUnit,
    editable: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onAddSet: () -> Unit,
    onMoveSet: (Int, Int) -> Unit,
    onOpenSetDetails: (Int) -> Unit,
    onWeightText: (Int, String) -> Unit,
    onWeightCommit: (Int) -> Unit,
    onRepsText: (Int, String) -> Unit,
    onRepsCommit: (Int) -> Unit,
    onDurationText: (Int, String) -> Unit,
    onDurationCommit: (Int) -> Unit,
    onAdjustWeight: (Int, Double) -> Unit,
    onAdjustReps: (Int, Int) -> Unit,
    onAdjustDuration: (Int, Int) -> Unit,
    onToggleWarmup: (Int, Boolean) -> Unit,
    onToggleComplete: (Int, Boolean) -> Unit,
    onPrefill: () -> Unit,
    onNotes: (String) -> Unit,
    onNotesCommit: () -> Unit,
    focusManager: FocusManager,
) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exercise_row_$index"),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${index + 1}. ${exercise.name}",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("exercise_name_$index"),
                    )
                    if (exercise.isArchived) {
                        Spacer(Modifier.width(LiftLogSpacing.xxs))
                        MiniTag("Archived")
                    }
                }
                Text(
                    text = setLineSummary(exercise),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("exercise_summary_$index"),
                )
            }
            IconButton(
                onClick = onMoveUp,
                enabled = editable && index > 0,
                modifier = Modifier.testTag("exercise_move_up_$index"),
            ) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move exercise up")
            }
            IconButton(
                onClick = onMoveDown,
                enabled = editable && index < total - 1,
                modifier = Modifier.testTag("exercise_move_down_$index"),
            ) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move exercise down")
            }
            // Collapse/expand is view state, not a data mutation — stays active during a flush.
            IconButton(onClick = onToggle, modifier = Modifier.testTag("exercise_toggle_$index")) {
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse sets" else "Expand sets",
                )
            }
            IconButton(
                onClick = onRemove,
                enabled = editable,
                modifier = Modifier.testTag("exercise_remove_$index"),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Remove exercise from workout")
            }
        }

        // Previous performance (most recent COMPLETED session) + the explicit prefill action.
        val previous = exercise.previous
        if (previous != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("exercise_previous_$index"),
                verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
            ) {
                Text(
                    text = "Previous (${formatDay(previous.completedAt)}): " +
                        previous.setSummaries(weightUnit).joinToString(" · ")
                            .ifBlank { "no logged values" },
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                )
                TextButton(
                    onClick = onPrefill,
                    enabled = editable,
                    modifier = Modifier
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("exercise_prefill_$index"),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(LiftLogSpacing.xxs))
                    Text(text = "Prefill from previous")
                }
            }
        }

        // Task 7: timed sets log their actual duration in seconds — the KI-9 "not logged with
        // reps yet" note is gone; the duration input below is the logging surface.

        if (expanded) {
            exercise.sets.forEachIndexed { setIndex, set ->
                SetRow(
                    exerciseIndex = index,
                    setIndex = setIndex,
                    set = set,
                    weightUnit = weightUnit,
                    editable = editable,
                    onMoveUp = { onMoveSet(setIndex, -1) },
                    onMoveDown = { onMoveSet(setIndex, 1) },
                    onOpenDetails = { onOpenSetDetails(setIndex) },
                    onWeightText = { value -> onWeightText(setIndex, value) },
                    onWeightCommit = { onWeightCommit(setIndex) },
                    onRepsText = { value -> onRepsText(setIndex, value) },
                    onRepsCommit = { onRepsCommit(setIndex) },
                    onDurationText = { value -> onDurationText(setIndex, value) },
                    onDurationCommit = { onDurationCommit(setIndex) },
                    onAdjustWeight = { delta -> onAdjustWeight(setIndex, delta) },
                    onAdjustReps = { delta -> onAdjustReps(setIndex, delta) },
                    onAdjustDuration = { delta -> onAdjustDuration(setIndex, delta) },
                    onToggleWarmup = { value -> onToggleWarmup(setIndex, value) },
                    onToggleComplete = { value -> onToggleComplete(setIndex, value) },
                    focusManager = focusManager,
                )
                HorizontalDivider(color = colors.divider)
            }
            TextButton(
                onClick = onAddSet,
                enabled = editable,
                modifier = Modifier
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("exercise_add_set_$index"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(LiftLogSpacing.xxs))
                Text(text = "Add set")
            }
        }

        OutlinedTextField(
            value = exercise.notesText,
            onValueChange = onNotes,
            enabled = editable,
            keyboardActions = KeyboardActions(onDone = { onNotesCommit() }),
            label = { Text("Exercise notes (optional)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("exercise_notes_$index"),
        )
        HorizontalDivider(color = colors.divider)
    }
}

/**
 * One independent set (plan §7.2). Row 1: explicit completion control, set number, warm-up flag,
 * reordering, and the details sheet. Row 2: weight, reps, and — for duration-capable sets
 * (Task 7) — duration in seconds, each with ± steppers plus direct entry; target ranges and
 * RIR live in the details sheet to keep this row scannable between sets.
 *
 * Entering values never completes a set: only [onToggleComplete] changes completion state.
 * For REPS_AND_DURATION sets both channels are offered and each may be left empty — a set
 * records reps, duration, or both (the channels are inferred from what is populated; the
 * caption says so explicitly so no field is misleading).
 */
@Composable
private fun SetRow(
    exerciseIndex: Int,
    setIndex: Int,
    set: WorkoutSetUi,
    weightUnit: WeightUnit,
    editable: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onOpenDetails: () -> Unit,
    onWeightText: (String) -> Unit,
    onWeightCommit: () -> Unit,
    onRepsText: (String) -> Unit,
    onRepsCommit: () -> Unit,
    onDurationText: (String) -> Unit,
    onDurationCommit: () -> Unit,
    onAdjustWeight: (Double) -> Unit,
    onAdjustReps: (Int) -> Unit,
    onAdjustDuration: (Int) -> Unit,
    onToggleWarmup: (Boolean) -> Unit,
    onToggleComplete: (Boolean) -> Unit,
    focusManager: FocusManager,
) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.xxs)
            .testTag("set_row_${exerciseIndex}_$setIndex"),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { onToggleComplete(!set.isCompleted) },
                enabled = editable,
                modifier = Modifier.testTag("set_complete_${exerciseIndex}_$setIndex"),
            ) {
                Icon(
                    imageVector = if (set.isCompleted) Icons.Filled.CheckCircle else Icons.Filled.Check,
                    contentDescription = if (set.isCompleted) {
                        "Mark set ${set.setNumber} incomplete"
                    } else {
                        "Mark set ${set.setNumber} complete"
                    },
                    tint = if (set.isCompleted) colors.accent else colors.textSecondary,
                )
            }
            Text(
                text = if (set.isWarmup) "Warm-up ${set.setNumber}" else "Set ${set.setNumber}",
                style = MaterialTheme.typography.bodyLarge.tabular(),
                color = if (set.isWarmup) colors.textSecondary else colors.textPrimary,
                modifier = Modifier.testTag("set_label_${exerciseIndex}_$setIndex"),
            )
            Spacer(Modifier.weight(1f))
            FilterChip(
                selected = set.isWarmup,
                onClick = { onToggleWarmup(!set.isWarmup) },
                enabled = editable,
                label = { Text("Warm-up") },
                modifier = Modifier
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("set_warmup_${exerciseIndex}_$setIndex"),
            )
            IconButton(
                onMoveUp,
                enabled = editable,
                modifier = Modifier.testTag("set_move_up_${exerciseIndex}_$setIndex"),
            ) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = "Move set up")
            }
            IconButton(
                onMoveDown,
                enabled = editable,
                modifier = Modifier.testTag("set_move_down_${exerciseIndex}_$setIndex"),
            ) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = "Move set down")
            }
            IconButton(
                onOpenDetails,
                enabled = editable,
                modifier = Modifier.testTag("set_details_${exerciseIndex}_$setIndex"),
            ) {
                Icon(Icons.Filled.Tune, contentDescription = "Edit target reps, RIR, and remove set")
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
        ) {
            if (set.allowsWeight) {
                ValueStepper(
                    modifier = Modifier.weight(1f),
                    enabled = editable,
                    value = set.weightText,
                    label = weightUnitLabel(weightUnit),
                    onValueChange = onWeightText,
                    onCommit = onWeightCommit,
                    onDecrease = { onAdjustWeight(-weightStep(weightUnit)) },
                    onIncrease = { onAdjustWeight(weightStep(weightUnit)) },
                    keyboardType = KeyboardType.Decimal,
                    fieldTag = "weight_field_${exerciseIndex}_$setIndex",
                    decreaseTag = "weight_dec_${exerciseIndex}_$setIndex",
                    increaseTag = "weight_inc_${exerciseIndex}_$setIndex",
                    descriptionLabel = "Weight for set ${set.setNumber} in " +
                        if (weightUnit == WeightUnit.LB) "pounds" else "kilograms",
                    focusManager = focusManager,
                )
            }
            if (set.showsReps) {
                ValueStepper(
                    modifier = Modifier.weight(1f),
                    enabled = editable,
                    value = set.repsText,
                    label = "Reps",
                    onValueChange = onRepsText,
                    onCommit = onRepsCommit,
                    onDecrease = { onAdjustReps(-REPS_STEP) },
                    onIncrease = { onAdjustReps(REPS_STEP) },
                    keyboardType = KeyboardType.Number,
                    fieldTag = "reps_field_${exerciseIndex}_$setIndex",
                    decreaseTag = "reps_dec_${exerciseIndex}_$setIndex",
                    increaseTag = "reps_inc_${exerciseIndex}_$setIndex",
                    descriptionLabel = "Actual repetitions for set ${set.setNumber}",
                    focusManager = focusManager,
                )
            }
            if (set.showsDuration) {
                // Task 7 (plan §24A.6): numeric seconds entry + ± steppers; NO stopwatch
                // (D-T7-3 DEFER). Entry and storage are always plain integer seconds — the
                // canonical value is never ambiguous; m:ss is display formatting only.
                ValueStepper(
                    modifier = Modifier.weight(1f),
                    enabled = editable,
                    value = set.durationText,
                    label = "Duration (s)",
                    onValueChange = onDurationText,
                    onCommit = onDurationCommit,
                    onDecrease = { onAdjustDuration(-DURATION_STEP) },
                    onIncrease = { onAdjustDuration(DURATION_STEP) },
                    keyboardType = KeyboardType.Number,
                    fieldTag = "duration_field_${exerciseIndex}_$setIndex",
                    decreaseTag = "duration_dec_${exerciseIndex}_$setIndex",
                    increaseTag = "duration_inc_${exerciseIndex}_$setIndex",
                    descriptionLabel = "Actual duration in seconds for set ${set.setNumber}",
                    focusManager = focusManager,
                )
            }
        }

        if (set.showsReps && set.showsDuration) {
            // Honest channel communication for REPS_AND_DURATION sets (D-T7-2): each channel
            // is optional per set — leave either empty; a completed set needs at least one.
            Text(
                text = "This set records reps, duration, or both — leave either empty.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("channel_hint_${exerciseIndex}_$setIndex"),
            )
        }

        val inputError = set.inputError
        if (inputError != null) {
            Text(
                text = inputError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.testTag("set_error_${exerciseIndex}_$setIndex"),
            )
        }
    }
}

/**
 * Numeric field with ± steppers: direct entry for speed, explicit increments for gloved hands.
 * The field commits on the IME action (and the ViewModel also debounces typing), so a partially
 * typed value is never written while the last valid stored value stays intact.
 */
@Composable
private fun ValueStepper(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    onCommit: () -> Unit,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    keyboardType: KeyboardType,
    fieldTag: String,
    decreaseTag: String,
    increaseTag: String,
    descriptionLabel: String,
    focusManager: FocusManager,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = {
                onDecrease()
                focusManager.clearFocus()
            },
            enabled = enabled,
            modifier = Modifier.testTag(decreaseTag),
        ) {
            Icon(Icons.Filled.Remove, contentDescription = "Decrease $descriptionLabel")
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    onCommit()
                    focusManager.clearFocus()
                },
            ),
            modifier = Modifier
                .weight(1f)
                .testTag(fieldTag),
        )
        IconButton(
            onClick = {
                onIncrease()
                focusManager.clearFocus()
            },
            enabled = enabled,
            modifier = Modifier.testTag(increaseTag),
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Increase $descriptionLabel")
        }
    }
}

/** Per-set plan fields: target rep range, target duration range (Task 7), and RIR, plus removal. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SetDetailsSheet(
    exerciseIndex: Int,
    setIndex: Int,
    set: WorkoutSetUi,
    editable: Boolean,
    onDismiss: () -> Unit,
    onTargetChange: (String, String) -> Unit,
    onTargetDurationChange: (String, String) -> Unit,
    onRirChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    var minText by remember(set.setId) { mutableStateOf(set.targetMinText) }
    var maxText by remember(set.setId) { mutableStateOf(set.targetMaxText) }
    var durationMinText by remember(set.setId) {
        mutableStateOf(set.targetDurationMinText)
    }
    var durationMaxText by remember(set.setId) {
        mutableStateOf(set.targetDurationMaxText)
    }
    var rirText by remember(set.setId) { mutableStateOf(set.rirText) }

    val targetError = when {
        minText.isBlank() && maxText.isBlank() -> null
        minText.isBlank() || maxText.isBlank() -> "Enter both bounds or leave both empty"
        minText.trim().toIntOrNull() == null || maxText.trim().toIntOrNull() == null -> "Numbers only"
        minText.trim().toInt() > maxText.trim().toInt() -> "Minimum must not exceed maximum"
        else -> null
    }
    // Target duration range (Task 7): same all-or-nothing shape, plus the 1..86 400 s band.
    val durationTargetError = when {
        durationMinText.isBlank() && durationMaxText.isBlank() -> null
        durationMinText.isBlank() || durationMaxText.isBlank() ->
            "Enter both bounds or leave both empty"
        parseDurationTarget(durationMinText.trim(), durationMaxText.trim()) == (null to null) ->
            "Whole seconds within $MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS, minimum not above maximum"
        else -> null
    }
    val rirValue = rirText.trim().toIntOrNull()
    val rirError = when {
        rirText.isBlank() -> null
        rirValue == null || rirValue !in 0..MAX_RIR_UI -> "RIR must be a whole number from 0 to $MAX_RIR_UI"
        else -> null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = SetSheetMaxHeight)
                .padding(horizontal = LiftLogSpacing.md)
                .padding(bottom = LiftLogSpacing.lg)
                .testTag("set_details_sheet"),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
        ) {
            Text(
                text = "Set ${set.setNumber} details",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Text(
                text = "The target range is the plan for this set. It is stored with the set and " +
                    "is never inferred from the reps you actually performed.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )

            if (set.showsReps) {
                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                    OutlinedTextField(
                        value = minText,
                        onValueChange = { minText = it },
                        enabled = editable,
                        label = { Text("Target reps min") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("set_target_min_${exerciseIndex}_$setIndex"),
                    )
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { maxText = it },
                        enabled = editable,
                        label = { Text("Target reps max") },
                        singleLine = true,
                        isError = targetError != null,
                        supportingText = targetError?.let { error -> { Text(error) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("set_target_max_${exerciseIndex}_$setIndex"),
                    )
                }
            }

            if (set.showsDuration) {
                // Task 7: target DURATION range override (seconds) — same all-or-nothing rule
                // as the rep range; copied into the set record, never inferred later.
                Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
                    OutlinedTextField(
                        value = durationMinText,
                        onValueChange = { durationMinText = it },
                        enabled = editable,
                        label = { Text("Target duration min (s)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("set_target_duration_min_${exerciseIndex}_$setIndex"),
                    )
                    OutlinedTextField(
                        value = durationMaxText,
                        onValueChange = { durationMaxText = it },
                        enabled = editable,
                        label = { Text("Target duration max (s)") },
                        singleLine = true,
                        isError = durationTargetError != null,
                        supportingText = durationTargetError?.let { error -> { Text(error) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("set_target_duration_max_${exerciseIndex}_$setIndex"),
                    )
                }
            }

            OutlinedTextField(
                value = rirText,
                onValueChange = { rirText = it },
                enabled = editable,
                label = { Text("RIR — reps in reserve (optional)") },
                singleLine = true,
                isError = rirError != null,
                supportingText = rirError?.let { error -> { Text(error) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("set_rir_${exerciseIndex}_$setIndex"),
            )

            Button(
                onClick = {
                    if (set.showsReps) onTargetChange(minText, maxText)
                    if (set.showsDuration) onTargetDurationChange(durationMinText, durationMaxText)
                    onRirChange(rirText)
                    onDismiss()
                },
                enabled =
                    editable && targetError == null && durationTargetError == null &&
                        rirError == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("set_details_apply"),
            ) {
                Text("Apply")
            }

            OutlinedButton(
                onClick = onRemove,
                enabled = editable,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("set_remove_button"),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.error)
                Spacer(Modifier.width(LiftLogSpacing.xs))
                Text(text = "Remove set", color = colors.error)
            }
        }
    }
}

/** Post-workout summary (plan §7.4) with the optional final note and the edit route. */
@Composable
private fun WorkoutSummaryView(
    state: ActiveWorkoutUiState,
    padding: PaddingValues,
    onEdit: () -> Unit,
    onNotesChange: (String) -> Unit,
    onNotesCommit: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    val summary = state.summary
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .padding(padding)
            .testTag("workout_summary"),
        contentPadding = PaddingValues(
            start = LiftLogSpacing.md,
            end = LiftLogSpacing.md,
            top = LiftLogSpacing.sm,
            bottom = LiftLogSpacing.lg,
        ),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                Text(
                    text = "Workout finished",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                )
                Text(
                    text = state.sessionName.ifBlank { "Workout" },
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                if (state.routineNameSnapshot != null) {
                    Text(
                        text = "Routine: ${state.routineNameSnapshot}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }

        if (summary != null) {
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
                    modifier = Modifier.testTag("summary_counts"),
                ) {
                    Text(
                        text = "Duration ${formatDuration(summary.durationMillis)}",
                        style = MaterialTheme.typography.bodyLarge.tabular(),
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "${summary.exerciseCount} " +
                            (if (summary.exerciseCount == 1) "exercise" else "exercises") +
                            " · ${summary.setCounts.total} sets · " +
                            "${summary.setCounts.completed} completed · " +
                            "${summary.setCounts.incomplete} incomplete",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = colors.textSecondary,
                    )
                    Text(
                        text = "Started ${formatDateTime(state.startedAt)} · " +
                            "Finished ${state.completedAt?.let { formatDateTime(it) } ?: "—"}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = colors.textSecondary,
                    )
                    if (summary.setCounts.incomplete > 0) {
                        Text(
                            text = "Incomplete sets are recorded as incomplete — they are not " +
                                "counted as logged work.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                    state.exercises.forEachIndexed { index, exercise ->
                        val completed = exercise.sets.count { it.isCompleted }
                        Text(
                            text = "${index + 1}. ${exercise.name} — ${exercise.sets.size} " +
                                (if (exercise.sets.size == 1) "set" else "sets") +
                                ", $completed completed",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = colors.textPrimary,
                            modifier = Modifier.testTag("summary_exercise_$index"),
                        )
                    }
                }
            }
        }

        item {
            // Task 5 corrective follow-up: read-only while the exit flush is in flight —
            // the final note is a workout-data buffer like every other editor field.
            OutlinedTextField(
                value = state.sessionNotesText,
                onValueChange = onNotesChange,
                enabled = !state.isExiting,
                keyboardActions = KeyboardActions(onDone = { onNotesCommit() }),
                label = { Text("Final note (optional)") },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("summary_notes"),
            )
        }

        item {
            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("summary_done"),
            ) {
                Text("Done")
            }
        }

        item {
            // Completed sessions stay editable (plan §7.4); editing never reopens the session.
            OutlinedButton(
                onClick = onEdit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("summary_edit"),
            ) {
                Text("Edit sets")
            }
        }
    }
}

/** Exercise summary line: sets, completion, and the explicit weight convention (plan §6.2). */
private fun setLineSummary(exercise: WorkoutExerciseUi): String {
    val total = exercise.sets.size
    val completed = exercise.sets.count { it.isCompleted }
    val warmups = exercise.sets.count { it.isWarmup }
    return buildString {
        append(if (total == 1) "$total set" else "$total sets")
        append(" · $completed complete")
        if (warmups > 0) append(" · $warmups warm-up")
    }
}

private fun sessionSubtitle(state: ActiveWorkoutUiState): String {
    val source = state.routineNameSnapshot?.let { "From routine “$it”" }
        ?: if (state.exercises.isEmpty()) "Empty workout" else "Custom workout"
    return "$source · started ${formatDateTime(state.startedAt)}"
}

private fun formatDay(epochMillis: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMillis))

private fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))

private const val MAX_RIR_UI = 10