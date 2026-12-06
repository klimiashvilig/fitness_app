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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

/**
 * Train screen (plan §5.2). Task 3 replaces the demo routine cards with the real saved-
 * routine list (create/edit/reorder/duplicate/delete live in the routine editor); the
 * workout-start actions remain clearly-marked Task 4 placeholders until active workouts
 * exist (plan §7).
 */
@Composable
fun TrainScreen(
    onOpenRoutine: (String) -> Unit,
    onCreateRoutine: () -> Unit,
    viewModel: TrainViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val placeholderAction: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    // Refresh on every entry: the ViewModel is retained per back-stack entry, so the list
    // may be stale after editing/creating a routine elsewhere.
    LaunchedEffect(Unit) { viewModel.refresh() }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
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
                // Task 4 placeholders (plan §7): workout execution does not exist yet.
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                    Button(
                        onClick = { placeholderAction("Active workout arrives in Task 4 (project plan §7).") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LiftLogSpacing.touchTargetMin),
                    ) {
                        Text("Start empty workout")
                    }
                    OutlinedButton(
                        onClick = { placeholderAction("No unfinished workout — resume arrives with Task 4.") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = LiftLogSpacing.touchTargetMin),
                    ) {
                        Text("Continue unfinished workout")
                    }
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

                else -> items(state.routines, key = { it.routineId }) { routine ->
                    RoutineRow(
                        name = routine.name,
                        summary = "${routine.exerciseCount} " +
                            (if (routine.exerciseCount == 1) "exercise" else "exercises") +
                            " · edited " + formatDay(routine.updatedAt),
                        onClick = { onOpenRoutine(routine.routineId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RoutineRow(name: String, summary: String, onClick: () -> Unit) {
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
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open routine",
            tint = colors.textSecondary,
        )
    }
}

private fun formatDay(epochMillis: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMillis))