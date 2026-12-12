package com.liftlog.app.ui.history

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.setOutcome
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.formatWeight
import com.liftlog.app.domain.model.formatSeconds
import com.liftlog.app.domain.model.sessionDurationMillis
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import com.liftlog.app.ui.workout.formatDuration
import java.text.DateFormat
import java.util.Date

/**
 * Historical session detail (Task 5, plan §9.1): every persisted exercise and set exactly as
 * stored — weight/reps only when present, the target range stated explicitly (including
 * "unspecified"), the warm-up distinction, and the DERIVED set status (not logged /
 * completed / failed: below target) as text, never color alone. Nothing is invented: absent
 * values stay visibly absent and target ranges are never inferred from actual reps.
 *
 * The presentation is a compact logbook, not a card dashboard (plan §3.4). Edit opens the
 * Task 4 editor over the completed session (KI-10 resolution); Delete is behind an explicit
 * confirmation that names the workout and states the deletion is permanent.
 */
@Composable
fun SessionDetailScreen(
    sessionId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    viewModel: SessionDetailViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    // Reload on every entry: the screen is re-composed when returning from the editor, and
    // the persisted values must be what is shown after an edit (database is the source of truth).
    LaunchedEffect(sessionId) { viewModel.load(sessionId) }

    // After a successful deletion, pop straight back to History — the reactive list query
    // has already dropped the row, which is the feedback (no snackbar that would be cut
    // off by the navigation).
    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    Scaffold(
        topBar = {
            BackTopBar(
                title = state.session?.sessionName ?: "Workout details",
                onBack = onBack,
            )
        },
    ) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))

            state.isMissing -> EmptyState(
                title = "Workout not found",
                subtitle = "This workout no longer exists — it may have been deleted.",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag("detail_missing"),
            )

            state.errorMessage != null -> ErrorState(
                message = state.errorMessage!!,
                onRetry = { viewModel.load(sessionId) },
                modifier = Modifier.padding(padding),
            )

            else -> {
                val session = state.session ?: return@Scaffold
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .testTag("detail_list"),
                    contentPadding = PaddingValues(
                        start = LiftLogSpacing.md,
                        end = LiftLogSpacing.md,
                        top = LiftLogSpacing.sm,
                        bottom = LiftLogSpacing.lg,
                    ),
                    verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
                ) {
                    item { SessionHeader(session = session) }

                    if (state.exercises.isEmpty()) {
                        item {
                            EmptyState(
                                title = "No exercises in this workout",
                                subtitle = "This session was finished without any exercises.",
                            )
                        }
                    } else {
                        items(state.exercises.size) { index ->
                            val block = state.exercises[index]
                            ExerciseDetailBlock(
                                index = index,
                                block = block,
                                weightUnit = state.weightUnit,
                            )
                            HorizontalDivider(color = colors.divider)
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = onEdit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = LiftLogSpacing.touchTargetMin)
                                .testTag("detail_edit"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                            Text(
                                "Edit workout",
                                modifier = Modifier.padding(start = LiftLogSpacing.xs),
                            )
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = { confirmDelete = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = LiftLogSpacing.touchTargetMin)
                                .testTag("detail_delete"),
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = colors.error)
                            Text(
                                "Delete workout",
                                color = colors.error,
                                modifier = Modifier.padding(start = LiftLogSpacing.xs),
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete && state.session != null) {
        val session = state.session!!
        val totalSets = state.exercises.sumOf { it.sets.size }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this workout?") },
            text = {
                Text(
                    "“${session.sessionName}” and its ${state.exercises.size} " +
                        (if (state.exercises.size == 1) "exercise" else "exercises") +
                        " and $totalSets " +
                        (if (totalSets == 1) "set" else "sets") +
                        " will be permanently deleted. This cannot be undone. " +
                        "Routines, other workouts, and your exercise library are not affected.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(sessionId)
                    },
                    modifier = Modifier.testTag("detail_delete_confirm"),
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmDelete = false },
                    modifier = Modifier.testTag("detail_delete_cancel"),
                ) {
                    Text("Cancel")
                }
            },
            modifier = Modifier.testTag("detail_delete_dialog"),
        )
    }
}

@Composable
private fun SessionHeader(session: WorkoutSession) {
    val colors = LocalLiftLogColors.current
    Column(
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
        modifier = Modifier.testTag("detail_header"),
    ) {
        Text(
            text = session.sessionName,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.textPrimary,
        )
        if (session.routineNameSnapshot != null) {
            Text(
                text = "From routine “${session.routineNameSnapshot}”",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        Text(
            text = "Started ${formatDateTime(session.startedAt)}",
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = colors.textSecondary,
            modifier = Modifier.testTag("detail_started"),
        )
        Text(
            text = "Finished ${session.completedAt?.let { formatDateTime(it) } ?: "—"}",
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = colors.textSecondary,
            modifier = Modifier.testTag("detail_finished"),
        )
        Text(
            text = "Duration ${formatDuration(sessionDurationMillis(session.startedAt, session.completedAt))}",
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = colors.textPrimary,
            modifier = Modifier.testTag("detail_duration"),
        )
        val notes = session.notes
        if (!notes.isNullOrBlank()) {
            Text(
                text = "Notes: $notes",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
                modifier = Modifier.testTag("detail_session_notes"),
            )
        }
    }
}

@Composable
private fun ExerciseDetailBlock(
    index: Int,
    block: SessionExerciseDetail,
    weightUnit: WeightUnit,
) {
    val colors = LocalLiftLogColors.current
    Column(
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detail_exercise_$index"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${index + 1}. ${block.exercise?.name ?: "Unknown exercise"}",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            if (block.exercise?.isArchived == true) {
                Spacer(Modifier.width(LiftLogSpacing.xxs))
                MiniTag("Archived")
            }
        }
        val exerciseNotes = block.sessionExercise.notes
        if (!exerciseNotes.isNullOrBlank()) {
            Text(
                text = "Notes: $exerciseNotes",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("detail_exercise_notes_$index"),
            )
        }
        if (block.sets.isEmpty()) {
            Text(
                text = "No sets logged for this exercise.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        block.sets.forEachIndexed { setIndex, set ->
            SetDetailLine(
                set = set,
                snapshot = block.sessionExercise,
                tagIndex = "${index}_$setIndex",
                weightUnit = weightUnit,
            )
        }
    }
}

/**
 * One historical set as a compact logbook line. Every element is explicit text: warm-up
 * distinction, weight/reps/duration only when present (Task 7: the stored duration channel is
 * displayed accurately — seconds, `m:ss` at a minute and above — and never reinterpreted),
 * the target range(s) (or "unspecified"), and the derived set status — never conveyed by
 * color alone.
 */
@Composable
private fun SetDetailLine(
    set: SetEntry,
    snapshot: SessionExercise,
    tagIndex: String,
    weightUnit: WeightUnit,
) {
    val colors = LocalLiftLogColors.current
    // The set's status is DERIVED from what was logged against its target — the same rule
    // the workout editor and the summary counts use.
    val outcome = setOutcome(set, snapshot)
    val line = buildString {
        append(if (set.isWarmup) "Warm-up ${set.setNumber}" else "Set ${set.setNumber}")
        val weight = set.weightKg?.let { formatWeight(it, weightUnit) }
        if (weight != null) append(" · $weight")
        if (set.actualReps != null) append(" · ${set.actualReps} reps")
        if (set.actualDurationSeconds != null) {
            append(" · ${formatSeconds(set.actualDurationSeconds)}")
        }
        val min = set.targetRepMin
        val max = set.targetRepMax
        if (min != null && max != null) {
            append(" · target $min–$max")
        } else if (set.actualDurationSeconds == null) {
            // Duration sets do not carry a rep target; their target is stated below (or the
            // rep-target line is omitted rather than shown as "unspecified").
            append(" · target unspecified")
        }
        val durMin = set.targetDurationMinSeconds
        val durMax = set.targetDurationMaxSeconds
        if (durMin != null && durMax != null) {
            append(" · target ${formatSeconds(durMin)}–${formatSeconds(durMax)}")
        }
        if (set.rir != null) append(" · RIR ${set.rir}")
        append(" · ")
        append(
            when (outcome) {
                SetOutcome.NOT_LOGGED -> "not logged"
                SetOutcome.COMPLETED -> "completed"
                SetOutcome.FAILED -> "failed: below target"
            },
        )
    }
    Text(
        text = line,
        style = MaterialTheme.typography.bodyMedium.tabular(),
        color = when (outcome) {
            SetOutcome.NOT_LOGGED -> colors.textSecondary
            SetOutcome.COMPLETED -> colors.textPrimary
            SetOutcome.FAILED -> colors.error
        },
        modifier = Modifier
            .padding(start = LiftLogSpacing.sm)
            .testTag("detail_set_$tagIndex"),
    )
}

private fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))