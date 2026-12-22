package com.liftlog.app.ui.train

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import com.liftlog.app.ui.workout.WorkoutAbortDialog
import com.liftlog.app.ui.workout.WorkoutNameDialog
import java.text.DateFormat
import java.util.Date

/**
 * Train screen (plan §5.2): the workout-launch surface plus routine management. Since Task 4 the
 * workout actions are real — start empty, start from a routine, start from a previous session,
 * and resume an unfinished workout — and they navigate to the active workout screen
 * (ARCHITECTURE.md §7). Routines themselves are still managed in the routine editor (Task 3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainScreen(
    onOpenRoutine: (String) -> Unit,
    onCreateRoutine: () -> Unit,
    onOpenWorkout: (String) -> Unit,
    viewModel: TrainViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var previousSessionPickerOpen by rememberSaveable { mutableStateOf(false) }
    var discardDialogOpen by rememberSaveable { mutableStateOf(false) }
    var workoutNameDialogOpen by rememberSaveable { mutableStateOf(false) }

    // Refresh on every entry: the ViewModel is retained per back-stack entry, so the list may be
    // stale after editing/creating a routine, finishing a workout, or starting one elsewhere.
    LaunchedEffect(Unit) { viewModel.refresh() }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            viewModel.consumeMessage()
            snackbarHostState.showSnackbar(message)
        }
    }
    LaunchedEffect(state.openWorkoutId) {
        val workoutId = state.openWorkoutId
        if (workoutId != null) {
            viewModel.consumeNavigation()
            onOpenWorkout(workoutId)
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("train_list"),
            contentPadding = PaddingValues(
                start = LiftLogSpacing.md,
                end = LiftLogSpacing.md,
                top = LiftLogSpacing.md,
                bottom = LiftLogSpacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.md),
        ) {
            item {
                Text(
                    text = "Train",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }

            item {
                // The resume action exists only while a workout is unfinished, which is also how
                // the screen distinguishes "no active workout" from "workout in progress".
                val unfinished = state.unfinished
                if (unfinished != null) {
                    OutlinedButton(
                        onClick = viewModel::resumeUnfinished,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                            .testTag("resume_workout"),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(LiftLogSpacing.xs))
                        Column(Modifier.testTag("resume_workout_label")) {
                            Text("Continue unfinished workout")
                            Text(
                                text = "${unfinished.name} · started ${formatDateTime(unfinished.startedAt)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = colors.textSecondary,
                            )
                        }
                    }
                    // Throwing the unfinished workout away — confirmed through the same
                    // destructive dialog the live workout's abort action uses.
                    TextButton(
                        onClick = { discardDialogOpen = true },
                        modifier = Modifier.testTag("discard_workout"),
                    ) {
                        Text("Discard", color = colors.error)
                    }
                } else {
                    Text(
                        text = "No workout in progress",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag("no_active_workout"),
                    )
                }
                Button(
                    onClick = { workoutNameDialogOpen = true },
                    // Disabled while a start is in flight so a double tap cannot fire two
                    // requests (the repository transaction is the real enforcement).
                    enabled = !state.isStarting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("start_empty_workout"),
                ) {
                    Text(if (state.isStarting) "Starting…" else "Start empty workout")
                }
                TextButton(
                    onClick = { previousSessionPickerOpen = true },
                    enabled = state.previousSessions.isNotEmpty() && !state.isStarting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("start_from_previous"),
                ) {
                    Icon(Icons.Filled.History, contentDescription = null)
                    Spacer(Modifier.width(LiftLogSpacing.xs))
                    Text("Start from a previous session")
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Routines",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    TextButton(
                        onClick = onCreateRoutine,
                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(LiftLogSpacing.xs))
                        Text(
                            text = "New routine",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }

            when {
                state.isLoading -> item { LoadingState() }

                state.errorMessage != null -> item {
                    ErrorState(message = state.errorMessage!!, onRetry = { viewModel.refresh() })
                }

                state.routines.isEmpty() -> item {
                    EmptyState(
                        title = "No routines yet",
                        subtitle = "Routines are reusable workout templates — exercises, sets, " +
                            "target rep ranges, and rest. Create your first one.",
                    )
                }

                else -> items(state.routines.size) { index ->
                    val routine = state.routines[index]
                    RoutineRow(
                        name = routine.name,
                        summary = "${routine.exerciseCount} " +
                            (if (routine.exerciseCount == 1) "exercise" else "exercises") +
                            " · edited " + formatDay(routine.updatedAt),
                        startTag = "start_routine_$index",
                        startEnabled = !state.isStarting,
                        onStart = { viewModel.startFromRoutine(routine.routineId) },
                        onClick = { onOpenRoutine(routine.routineId) },
                    )
                }
            }
        }
    }

    if (previousSessionPickerOpen) {
        PreviousSessionSheet(
            sessions = state.previousSessions,
            onDismiss = { previousSessionPickerOpen = false },
            onPick = { session ->
                previousSessionPickerOpen = false
                viewModel.startFromPreviousSession(session.sessionId)
            },
        )
    }

    val blocked = state.blockedStart
    if (blocked != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissBlockedStart,
            title = { Text("Workout already in progress") },
            text = {
                Text(
                    "“${blocked.name}” is still unfinished (started " +
                        "${formatDateTime(blocked.startedAt)}). LiftLog keeps one active workout " +
                        "so nothing is lost: resume it, or finish it first and then start a new one.",
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::resumeUnfinished) { Text("Resume it") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissBlockedStart) { Text("Not now") }
            },
        )
    }

    if (discardDialogOpen) {
        WorkoutAbortDialog(
            title = "Discard workout?",
            confirmLabel = "Discard",
            confirmTag = "discard_workout_confirm",
            onDismiss = { discardDialogOpen = false },
            onConfirm = {
                discardDialogOpen = false
                viewModel.discardUnfinished()
            },
        )
    }

    // Naming the empty workout BEFORE it starts: a blank name falls back to the default.
    if (workoutNameDialogOpen) {
        WorkoutNameDialog(
            title = "Start empty workout",
            initialName = "",
            confirmLabel = "Start",
            onDismiss = { workoutNameDialogOpen = false },
            onConfirm = { name ->
                workoutNameDialogOpen = false
                viewModel.startEmptyWorkout(name)
            },
        )
    }
}

@Composable
private fun RoutineRow(
    name: String,
    summary: String,
    startTag: String,
    startEnabled: Boolean,
    onStart: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .padding(vertical = LiftLogSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
            )
        }
        IconButton(
            onClick = onStart,
            enabled = startEnabled,
            modifier = Modifier.testTag(startTag),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = "Start $name")
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open routine",
            tint = colors.textSecondary,
        )
    }
}

/** Recent completed sessions offered as the source of a new workout (plan §7.1). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviousSessionSheet(
    sessions: List<PreviousSessionSummary>,
    onDismiss: () -> Unit,
    onPick: (PreviousSessionSummary) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LiftLogSpacing.md)
                .padding(bottom = LiftLogSpacing.lg)
                .testTag("previous_session_sheet"),
        ) {
            Text(
                text = "Start from a previous session",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            Text(
                text = "The new workout copies the exercise order and set structure as editable " +
                    "suggestions. Your logged sets and the previous workout stay unchanged.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            Spacer(Modifier.heightIn(min = LiftLogSpacing.sm))
            if (sessions.isEmpty()) {
                EmptyState(
                    title = "No completed workouts yet",
                    subtitle = "Finish a workout and it becomes available here.",
                )
            } else {
                sessions.forEach { session ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(session) }
                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                            .padding(vertical = LiftLogSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = session.name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                            )
                            Text(
                                text = "${formatDay(session.completedAt)} · " +
                                    "${session.exerciseCount} " +
                                    (if (session.exerciseCount == 1) "exercise" else "exercises"),
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = colors.textSecondary,
                            )
                        }
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = "Start a workout based on ${session.name}",
                            tint = colors.accent,
                        )
                    }
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
    }
}

private fun formatDay(epochMillis: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMillis))

private fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))