package com.liftlog.app.ui.workout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.HighlightOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.copyPreviousWeightKg
import com.liftlog.app.domain.model.copyPreviousWeightDescription
import com.liftlog.app.domain.model.copyPreviousWeightLabel
import com.liftlog.app.domain.model.previousSameKindSet
import com.liftlog.app.domain.model.previousSummary

import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.ExercisePickerSheet
import com.liftlog.app.ui.components.ExerciseSetupSheet
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.components.LiftLogDropdown
import com.liftlog.app.ui.components.LiftLogDropdownOption
import com.liftlog.app.ui.components.WeightUnitSelector
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import java.text.DateFormat
import java.util.Date

/** Scroll cap for the per-set details sheet (bounded + scrollable, as in the routine editor). */
private val SetSheetMaxHeight = 560.dp

/**
 * Active workout screen: the workout-execution surface used between sets. Everything shown is
 * read from the encrypted database and every edit is written straight back through the
 * repository — there is no Save button and no in-memory source of truth. Weights are stored in
 * canonical kilograms; each row carries the unit its weight was entered in, and the global
 * kg/lb preference defaults new entries and displays legacy rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActiveWorkoutScreen(
    sessionId: String,
    onBack: () -> Unit,
    onConfirmation: (String) -> Unit = {},
    viewModel: ActiveWorkoutViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    // The picked exercise for the setup step is transient UI state (the picker hands it
    // over directly, including freshly created custom exercises that the loaded exercise
    // list does not contain yet), so it is not saved across configuration changes.
    var setupExercise by remember { mutableStateOf<Exercise?>(null) }
    var setDetailsIndex by rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
    var removeExerciseIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var removeSetIndex by rememberSaveable { mutableStateOf<Pair<Int, Int>?>(null) }
    var adjustIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var abortDialogOpen by rememberSaveable { mutableStateOf(false) }
    var renameDialogOpen by rememberSaveable { mutableStateOf(false) }
    val collapsedExercises = rememberSaveable { mutableStateListOf<String>() }
    // Individual-sets visibility per session exercise: UI-only, survives rotation, defaults
    // per the mixed/uniform rule until the user toggles.
    val setsOverrides = rememberSaveable { mutableStateOf(mapOf<String, Boolean>()) }
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    var pendingFocusExerciseId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sessionId) { viewModel.load(sessionId) }

    // Recreation re-attaches the window and the framework's one-time initial-focus pass then
    // lands on the first focusable input. The workout ViewModel survives recreation, so the
    // cards would already be composed and that pass would park focus on the first card — a
    // jump-back the user never asked for. Hold the cards back until the host window has focus
    // (the pass fires then) plus a couple of frames of slack, so the pass finds nothing to
    // focus; the add-exercise choreography stays the only legitimate card-input focus.
    val hostView = LocalView.current
    var cardsReady by remember { mutableStateOf(false) }
    LaunchedEffect(sessionId) {
        var frames = 0
        while (!hostView.hasWindowFocus() && frames++ < 300) { withFrameNanos { } }
        repeat(2) { withFrameNanos { } }
        cardsReady = true
    }

    // EVERY exit path routes through the ViewModel's flush gate, so no route can bypass the
    // flush. Invalid text blocks the exit and stays visible in the editor.
    val requestExit = { viewModel.requestExit(onBack) }
    BackHandler { requestExit() }

    // ONE lifecycle-aware snackbar collector: bursts queue (`showSnackbar` suspends), and
    // events emitted while the screen is inactive are discarded — nothing resurfaces on return.
    LaunchedEffect(viewModel) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.snackbarMessages.collect { message ->
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    LaunchedEffect(viewModel) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.exerciseAdded.collect { pendingFocusExerciseId = it }
        }
    }
    ExerciseAddedFocusHandler(
        pendingExerciseId = pendingFocusExerciseId,
        currentExercises = { state.exercises },
        listState = listState,
        onFocused = { pendingFocusExerciseId = null },
    )

    // Transient overlays are dismissed as soon as `isExiting` is set; the ViewModel's callback
    // guards remain the authoritative second line of defense.
    LaunchedEffect(state.isExiting) {
        if (state.isExiting) {
            pickerOpen = false
            setupExercise = null
            setDetailsIndex = null
            removeExerciseIndex = null
            removeSetIndex = null
            adjustIndex = null
            abortDialogOpen = false
            renameDialogOpen = false
        }
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = state.sessionName.ifBlank { "Workout" },
                onBack = requestExit,
                actions = if (!state.isLoading && state.completedAt == null && !state.showSummary) {
                    {
                        WorkoutOverflowActions(
                            onRename = { renameDialogOpen = true },
                            onAbort = { abortDialogOpen = true },
                        )
                    }
                } else null,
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

            !cardsReady -> LoadingState(Modifier.padding(padding))

            else -> ActiveWorkoutList(
                state = state,
                padding = padding,
                focusManager = focusManager,
                listState = listState,
                pendingFocusExerciseId = pendingFocusExerciseId,
                onFirstInputFocused = { pendingFocusExerciseId = null },
                collapsedExercises = collapsedExercises,
                viewModel = viewModel,
                setsOverrides = setsOverrides.value,
                onSetsOverride = { id, value -> setsOverrides.value = setsOverrides.value + (id to value) },
                onAddExercise = { pickerOpen = true },
                onToggleExercise = { id ->
                    if (!collapsedExercises.remove(id)) collapsedExercises.add(id)
                },
                onMoveExercise = viewModel::moveExercise,
                onRequestRemoveExercise = { index -> removeExerciseIndex = index },
                onAddSet = viewModel::addSet,
                onAddWarmUpSet = viewModel::addWarmUpSet,
                onAdjust = { index -> adjustIndex = index },
                onOpenSetDetails = { exerciseIndex, setIndex -> setDetailsIndex = exerciseIndex to setIndex },
                onWeightText = viewModel::onWeightTextChange,
                onWeightCommit = viewModel::commitWeight,
                onRepsText = viewModel::onRepsTextChange,
                onRepsCommit = viewModel::commitReps,
                onDurationText = viewModel::onDurationTextChange,
                onDurationCommit = viewModel::commitDuration,
                onSetWeightUnit = viewModel::onSetWeightUnitSelected,
                onCopyPreviousWeight = viewModel::copyPreviousWeight,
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
                // Every pick (existing or freshly created) goes through the "Set up
                // exercise" step so the new exercise's sets carry targets from the start.
                pickerOpen = false
                setupExercise = exercise
            },
            allowCreateCustom = true,
        )
    }

    val exerciseToSetup = setupExercise
    if (exerciseToSetup != null) {
        ExerciseSetupSheet(
            exercise = exerciseToSetup,
            onDismiss = { setupExercise = null },
            onConfirm = { plan ->
                viewModel.addExerciseWithSetup(exerciseToSetup, plan)
                setupExercise = null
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
                set.actualDurationSeconds != null || set.rir != null || set.isWarmup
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

    // The per-exercise Adjust sheet: working-set count, targets and no weights, reached from
    // the card's adjust icon. Nothing is written until Apply.
    val adjusting = adjustIndex
    if (adjusting != null) {
        val exercise = state.exercises.getOrNull(adjusting)
        if (exercise != null) {
            ExerciseAdjustSheet(
                exercise = exercise,
                onDismiss = { adjustIndex = null },
                onApply = { plan ->
                    viewModel.applyExerciseAdjustments(adjusting, plan)
                    adjustIndex = null
                },
            )
        }
    }

    // Aborting discards the workout for good: confirm first, then the ViewModel deletes the
    // session and hands back — the confirmation rides the shell-level channel so it survives
    // the pop, exactly like an editor save's.
    if (abortDialogOpen) {
        WorkoutAbortDialog(
            title = "Abort workout?",
            confirmLabel = "Abort",
            confirmTag = "workout_abort_confirm",
            onDismiss = { abortDialogOpen = false },
            onConfirm = {
                abortDialogOpen = false
                viewModel.abortWorkout { onConfirmation("Workout aborted"); onBack() }
            },
        )
    }

    // Renaming a live workout: the dialog is prefilled with the current name; a blank
    // confirm keeps it (the ViewModel ignores empty names).
    if (renameDialogOpen) {
        WorkoutNameDialog(
            title = "Rename workout",
            initialName = state.sessionName,
            confirmLabel = "Rename",
            onDismiss = { renameDialogOpen = false },
            onConfirm = { name ->
                renameDialogOpen = false
                viewModel.renameWorkout(name)
            },
        )
    }
}

@Composable
private fun ActiveWorkoutList(
    state: ActiveWorkoutUiState,
    padding: PaddingValues,
    focusManager: FocusManager,
    listState: LazyListState,
    pendingFocusExerciseId: String?,
    onFirstInputFocused: (String) -> Unit,
    collapsedExercises: List<String>,
    viewModel: ActiveWorkoutViewModel,
    setsOverrides: Map<String, Boolean>,
    onSetsOverride: (String, Boolean) -> Unit,
    onAddExercise: () -> Unit,
    onToggleExercise: (String) -> Unit,
    onMoveExercise: (Int, Int) -> Unit,
    onRequestRemoveExercise: (Int) -> Unit,
    onAddSet: (Int) -> Unit,
    onAddWarmUpSet: (Int) -> Unit,
    onAdjust: (Int) -> Unit,
    onOpenSetDetails: (Int, Int) -> Unit,
    onWeightText: (Int, Int, String) -> Unit,
    onWeightCommit: (Int, Int) -> Unit,
    onRepsText: (Int, Int, String) -> Unit,
    onRepsCommit: (Int, Int) -> Unit,
    onDurationText: (Int, Int, String) -> Unit,
    onDurationCommit: (Int, Int) -> Unit,
    onSetWeightUnit: (Int, Int, WeightUnit) -> Unit,
    onCopyPreviousWeight: (Int, Int) -> Unit,
    onPrefill: (Int) -> Unit,
    onExerciseNotes: (Int, String) -> Unit,
    onExerciseNotesCommit: (Int) -> Unit,
    onSessionNotes: (String) -> Unit,
    onSessionNotesCommit: () -> Unit,
    onFinish: () -> Unit,
    onDone: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    // While the exit flush is in flight the whole editor is read-only — every input/mutation
    // control below is disabled. Exit routes (Done/Back) stay active on purpose.
    val editable = !state.isExiting
    LazyColumn(
        state = listState,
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
                    viewModel = viewModel,
                    setsOverride = setsOverrides[exercise.sessionExerciseId],
                    onSetsOverride = { value -> onSetsOverride(exercise.sessionExerciseId, value) },
                    onToggle = { onToggleExercise(exercise.sessionExerciseId) },
                    onMoveUp = { onMoveExercise(index, -1) },
                    onMoveDown = { onMoveExercise(index, 1) },
                    onRemove = { onRequestRemoveExercise(index) },
                    onAddSet = { onAddSet(index) },
                    onAddWarmUpSet = { onAddWarmUpSet(index) },
                    onAdjust = { onAdjust(index) },
                    onOpenSetDetails = { setIndex -> onOpenSetDetails(index, setIndex) },
                    onWeightText = { setIndex, value -> onWeightText(index, setIndex, value) },
                    onWeightCommit = { setIndex -> onWeightCommit(index, setIndex) },
                    onRepsText = { setIndex, value -> onRepsText(index, setIndex, value) },
                    onRepsCommit = { setIndex -> onRepsCommit(index, setIndex) },
                    onDurationText = { setIndex, value -> onDurationText(index, setIndex, value) },
                    onDurationCommit = { setIndex -> onDurationCommit(index, setIndex) },
                    onSetWeightUnit = { setIndex, unit -> onSetWeightUnit(index, setIndex, unit) },
                    onCopyPreviousWeight = { setIndex -> onCopyPreviousWeight(index, setIndex) },
                    onPrefill = { onPrefill(index) },
                    onNotes = { value -> onExerciseNotes(index, value) },
                    onNotesCommit = { onExerciseNotesCommit(index) },
                    focusManager = focusManager,
                    pendingFirstInputFocus = pendingFocusExerciseId == exercise.sessionExerciseId,
                    onFirstInputFocused = { onFirstInputFocused(exercise.sessionExerciseId) },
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
                // A COMPLETED session being edited: autosave, and an explicit Done replaces
                // the inert Finish button.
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseBlock(
    index: Int,
    total: Int,
    exercise: WorkoutExerciseUi,
    weightUnit: WeightUnit,
    editable: Boolean,
    expanded: Boolean,
    viewModel: ActiveWorkoutViewModel,
    setsOverride: Boolean?,
    onSetsOverride: (Boolean) -> Unit,
    onToggle: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onAddSet: () -> Unit,
    onAddWarmUpSet: () -> Unit,
    onAdjust: () -> Unit,
    onOpenSetDetails: (Int) -> Unit,
    onWeightText: (Int, String) -> Unit,
    onWeightCommit: (Int) -> Unit,
    onRepsText: (Int, String) -> Unit,
    onRepsCommit: (Int) -> Unit,
    onDurationText: (Int, String) -> Unit,
    onDurationCommit: (Int) -> Unit,
    onSetWeightUnit: (Int, WeightUnit) -> Unit,
    onCopyPreviousWeight: (Int) -> Unit,
    onPrefill: () -> Unit,
    onNotes: (String) -> Unit,
    onNotesCommit: () -> Unit,
    focusManager: FocusManager,
    pendingFirstInputFocus: Boolean,
    onFirstInputFocused: () -> Unit,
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
                // The name wraps onto as many lines as it needs — never truncated; the
                // "Archived" tag flows onto its own line when it does not fit beside it.
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
                ) {
                    Text(
                        text = "${index + 1}. ${exercise.name}",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.testTag("exercise_name_$index"),
                    )
                    if (exercise.isArchived) {
                        MiniTag("Archived")
                    }
                }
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

        // Previous performance (most recent COMPLETED session) + the prefill action.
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
                        (previousSummary(previous.sets, weightUnit) ?: "no logged values"),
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

        // The ONE aggregate line of the card, in BOTH modes: the individual-sets view keeps
        // its totals (the header no longer carries a second aggregate line).
        ExerciseStatusLine(index, exercise.sets)

        val setsExpanded = setsOverride
            ?: initialSetsExpanded(exercise.sets, exercise.allowsWeight, exercise.showsReps, exercise.showsDuration)

        if (expanded) {
            if (setsExpanded) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        IndividualSetsToggle(
                            expanded = true,
                            onClick = { onSetsOverride(false) },
                            exerciseIndex = index,
                        )
                    }
                    ExerciseAdjustButton(
                        exerciseIndex = index,
                        editable = editable,
                        onAdjust = onAdjust,
                    )
                }
            // "Add warm-up set" sits above the first working set (after any warm-ups).
            val warmUpInsertAt = exercise.sets.indexOfFirst { !it.isWarmup }
                .let { if (it == -1) exercise.sets.size else it }
            val addWarmUp: @Composable () -> Unit = {
                TextButton(
                    onClick = onAddWarmUpSet,
                    enabled = editable,
                    modifier = Modifier
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("exercise_add_warmup_$index"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(LiftLogSpacing.xxs))
                    Text(text = "Add warm-up set")
                }
            }
            exercise.sets.forEachIndexed { setIndex, set ->
                if (setIndex == warmUpInsertAt) addWarmUp()
                SetRow(
                    exerciseIndex = index,
                    setIndex = setIndex,
                    set = set,
                    editable = editable,
                    onOpenDetails = { onOpenSetDetails(setIndex) },
                    onWeightText = { value -> onWeightText(setIndex, value) },
                    onWeightCommit = { onWeightCommit(setIndex) },
                    onRepsText = { value -> onRepsText(setIndex, value) },
                    onRepsCommit = { onRepsCommit(setIndex) },
                    onDurationText = { value -> onDurationText(setIndex, value) },
                    onDurationCommit = { onDurationCommit(setIndex) },
                    onSetWeightUnit = { unit -> onSetWeightUnit(setIndex, unit) },
                    copyPreviousWeightKg = copyPreviousWeightKg(
                        set.allowsWeight, set.weightKg == null && set.weightText.isBlank(),
                        previousSameKindSet(exercise.sets, setIndex) { it.isWarmup }?.weightKg,
                        editable,
                    ),
                    onCopyPreviousWeight = { onCopyPreviousWeight(setIndex) },
                    focusManager = focusManager,
                )
                HorizontalDivider(color = colors.divider)
            }
            if (warmUpInsertAt == exercise.sets.size) addWarmUp()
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
            } else {
                ExerciseSummaryView(
                    exerciseIndex = index,
                    exercise = exercise,
                    editable = editable,
                    viewModel = viewModel,
                    onShowIndividualSets = { onSetsOverride(true) },
                    onAdjust = onAdjust,
                    focusManager = focusManager,
                    pendingFirstInputFocus = pendingFirstInputFocus,
                    onFirstInputFocused = onFirstInputFocused,
                )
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
 * One independent set row: a read-only STATUS indicator, the set label ("Warm-up 1…n",
 * "Set 1…m"), the details button, and the channels the snapshot allows. The in-field selector
 * declares the unit of the TYPED NUMBER; the set logs when its required channels are filled
 * and un-logs when one is cleared, with the status indicator following live.
 */
@Composable
private fun SetRow(
    exerciseIndex: Int,
    setIndex: Int,
    set: WorkoutSetUi,
    editable: Boolean,
    onOpenDetails: () -> Unit,
    onWeightText: (String) -> Unit,
    onWeightCommit: () -> Unit,
    onRepsText: (String) -> Unit,
    onRepsCommit: () -> Unit,
    onDurationText: (String) -> Unit,
    onDurationCommit: () -> Unit,
    onSetWeightUnit: (WeightUnit) -> Unit,
    /** Non-null only when the copy-previous-weight action applies (pure rule in the domain). */
    copyPreviousWeightKg: Double?,
    onCopyPreviousWeight: () -> Unit,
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
            SetStatusIcon(exerciseIndex, setIndex, set)
            Spacer(Modifier.width(LiftLogSpacing.xxs))
            Text(
                text = set.label,
                style = MaterialTheme.typography.bodyLarge.tabular(),
                color = if (set.isWarmup) colors.textSecondary else colors.textPrimary,
                modifier = Modifier.testTag("set_label_${exerciseIndex}_$setIndex"),
            )
            Spacer(Modifier.weight(1f))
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
                // Typed weight entry; the selector declares the unit of the number typed.
                OutlinedTextField(
                    value = set.weightText,
                    onValueChange = onWeightText,
                    enabled = editable,
                    label = { Text("Weight") }, // typed under the selector's unit
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            onWeightCommit()
                            focusManager.clearFocus()
                        },
                    ),
                    trailingIcon = {
                        WeightUnitSelector(
                            unit = set.displayUnit,
                            onSelect = onSetWeightUnit,
                            enabled = editable,
                            testTag = "weight_unit_${exerciseIndex}_$setIndex",
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("weight_field_${exerciseIndex}_$setIndex"),
                )
            }
            if (set.showsReps) {
                // Reps are CHOSEN from a dropdown; "—" clears the stored repetitions.
                val currentReps = set.repsText.trim().toIntOrNull()
                LiftLogDropdown(
                    label = "Reps",
                    selectedLabel = currentReps?.toString() ?: "—",
                    options = listOf(LiftLogDropdownOption(key = "none", label = "—")) +
                        repsOptions(currentReps).map { value ->
                            LiftLogDropdownOption(key = value.toString(), label = value.toString())
                        },
                    onSelect = { key ->
                        onRepsText(if (key == "none") "" else key)
                        onRepsCommit()
                    },
                    testTag = "reps_field_${exerciseIndex}_$setIndex",
                    enabled = editable,
                    modifier = Modifier.weight(1f),
                )
            }
            if (set.showsDuration) {
                // Typed duration entry: plain integer seconds (m:ss is display-only).
                OutlinedTextField(
                    value = set.durationText,
                    onValueChange = onDurationText,
                    enabled = editable,
                    label = { Text("Duration (s)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            onDurationCommit()
                            focusManager.clearFocus()
                        },
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("duration_field_${exerciseIndex}_$setIndex"),
                )
            }
        }

        if (copyPreviousWeightKg != null) {
            // A tonal button with a copy icon so the purpose is obvious; the label builder
            // puts the unit exactly once ("Copy 40 lb"), never duplicated.
            FilledTonalButton(
                onClick = onCopyPreviousWeight,
                enabled = editable,
                modifier = Modifier
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .semantics {
                        contentDescription = copyPreviousWeightDescription(
                            copyPreviousWeightKg, set.displayUnit,
                        )
                    }
                    .testTag("copy_prev_weight_${exerciseIndex}_$setIndex"),
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                Spacer(Modifier.width(LiftLogSpacing.xxs))
                Text(
                    text = copyPreviousWeightLabel(copyPreviousWeightKg, set.displayUnit),
                    style = MaterialTheme.typography.labelLarge.tabular(),
                )
            }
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

/** The read-only set status indicator: not logged / logged-met / logged-failed, never color-only. */
@Composable
private fun SetStatusIcon(exerciseIndex: Int, setIndex: Int, set: WorkoutSetUi) {
    val colors = LocalLiftLogColors.current
    val (icon, tint, description) = when (set.outcome) {
        SetOutcome.NOT_LOGGED -> Triple(
            Icons.Filled.Check, colors.textSecondary, "not logged",
        )
        SetOutcome.COMPLETED -> Triple(
            Icons.Filled.CheckCircle, colors.accent, "logged, met target",
        )
        SetOutcome.FAILED -> Triple(
            Icons.Filled.HighlightOff, colors.error, "failed: below target",
        )
    }
    Icon(
        imageVector = icon,
        contentDescription = "${set.label}: $description",
        tint = tint,
        modifier = Modifier.testTag("set_status_${exerciseIndex}_$setIndex"),
    )
}

/** Per-set plan fields: target rep/duration ranges and RIR, plus removal. */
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
                // Target DURATION range override (seconds) — same all-or-nothing rule as the
                // rep range; copied into the set record, never inferred later.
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

/** Post-workout summary with the optional final note and the edit route. */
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
                            "${summary.setCounts.failed} failed",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = colors.textSecondary,
                    )
                    Text(
                        text = "Started ${formatDateTime(state.startedAt)} · " +
                            "Finished ${state.completedAt?.let { formatDateTime(it) } ?: "—"}",
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = colors.textSecondary,
                    )
                    if (summary.setCounts.notLogged > 0) {
                        Text(
                            text = "${summary.setCounts.notLogged} not-logged " +
                                (if (summary.setCounts.notLogged == 1) "set is" else "sets are") +
                                " recorded as not logged — they are not counted as logged work.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                    state.exercises.forEachIndexed { index, exercise ->
                        Text(
                            text = "${index + 1}. ${exercise.name} — ${setLineSummary(exercise)}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = colors.textPrimary,
                            modifier = Modifier.testTag("summary_exercise_$index"),
                        )
                    }
                }
            }
        }

        item {
            // Read-only while the exit flush is in flight — the final note is a workout-data
            // buffer like every other editor field.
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
            // Completed sessions stay editable; editing never reopens the session.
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

/** Exercise summary line: working-set counts (completed/failed/not logged) + warm-up count. */
private fun setLineSummary(exercise: WorkoutExerciseUi): String {
    val working = exercise.sets.filterNot { it.isWarmup }
    val completed = working.count { it.outcome == SetOutcome.COMPLETED }
    val failed = working.count { it.outcome == SetOutcome.FAILED }
    val notLogged = working.size - completed - failed
    val warmups = exercise.sets.size - working.size
    return buildString {
        append("${working.size} sets · $completed completed · $failed failed")
        if (notLogged > 0) append(" · $notLogged not logged")
        if (warmups > 0) append(" · + $warmups warm-up")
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