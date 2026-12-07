package com.liftlog.app.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.CompletedSessionSummary
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import com.liftlog.app.ui.workout.formatDuration
import java.text.DateFormat
import java.util.Date

/**
 * History screen (Task 5, plan §5.4/§9.1): completed workouts in reverse-chronological order
 * over real persisted data — no demo entries. Unfinished sessions never appear here; they
 * stay in Train/resume (plan §7.2).
 *
 * Each row is a compact logbook line: name, localized completion date, duration when valid,
 * exercise count, and set counts with completed sets stated explicitly (incomplete sets are
 * never counted as completed work). Selecting a row opens the session detail.
 */
@Composable
fun HistoryScreen(
    onStartWorkout: () -> Unit,
    onOpenSession: (String) -> Unit,
    viewModel: HistoryViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("history_list"),
            contentPadding = PaddingValues(
                start = LiftLogSpacing.md,
                end = LiftLogSpacing.md,
                top = LiftLogSpacing.md,
                bottom = LiftLogSpacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
        ) {
            item {
                Text(
                    text = "History",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }

            when {
                state.isLoading -> item { LoadingState() }

                state.errorMessage != null -> item {
                    ErrorState(
                        message = state.errorMessage!!,
                        onRetry = viewModel::retry,
                    )
                }

                state.sessions.isEmpty() -> item {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
                        modifier = Modifier.testTag("history_empty"),
                    ) {
                        EmptyState(
                            title = "No completed workouts yet",
                            subtitle = "Finish a workout and it will appear here with every " +
                                "logged set.",
                        )
                        Button(
                            onClick = onStartWorkout,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = LiftLogSpacing.touchTargetMin)
                                .testTag("history_start_workout"),
                        ) {
                            Icon(Icons.Filled.FitnessCenter, contentDescription = null)
                            Text(
                                "Start a workout",
                                modifier = Modifier.padding(start = LiftLogSpacing.xs),
                            )
                        }
                    }
                }

                else -> items(state.sessions.size) { index ->
                    val session = state.sessions[index]
                    HistoryRow(
                        session = session,
                        onClick = { onOpenSession(session.sessionId) },
                    )
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    session: CompletedSessionSummary,
    onClick: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .padding(vertical = LiftLogSpacing.xs)
            .testTag("history_row_${session.sessionId}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The row-level testTag above is the queryable identity: tags on text inside a
        // clickable row are absorbed by the merged semantics tree (the Task 3 Compose
        // lesson), so tests target the row and assert its merged text.
        Column(Modifier.weight(1f)) {
            Text(
                text = session.sessionName,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Text(
                text = buildString {
                    append(formatDay(session.completedAt))
                    val duration = session.durationMillis
                    if (duration != null) append(" · ${formatDuration(duration)}")
                },
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
            )
            Text(
                text = buildString {
                    append("${session.exerciseCount} " +
                        (if (session.exerciseCount == 1) "exercise" else "exercises"))
                    append(" · ${session.totalSetCount} " +
                        (if (session.totalSetCount == 1) "set" else "sets"))
                    append(" · ${session.completedSetCount} completed")
                },
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open ${session.sessionName}",
            tint = colors.textSecondary,
        )
    }
}

private fun formatDay(epochMillis: Long?): String =
    epochMillis?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) } ?: "—"