package com.liftlog.app.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.formatKg
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import com.liftlog.app.ui.workout.formatDuration
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Home overview (Task 5, plan §5.1 — deliberately limited): two concise, database-backed,
 * reactive summaries. The most recent completed workout (tap → its History detail) and the
 * latest bodyweight with its previous-measurement difference (tap → the Progress bodyweight
 * section). Demo cards are gone; weekly summaries, records, and chart previews remain later
 * tasks and are not faked here.
 */
@Composable
fun HomeScreen(
    onStartWorkout: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenProgress: () -> Unit,
    viewModel: HomeViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("home_list"),
            contentPadding = PaddingValues(
                start = LiftLogSpacing.md,
                end = LiftLogSpacing.md,
                top = LiftLogSpacing.md,
                bottom = LiftLogSpacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.md),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Your training overview.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }
            }

            item {
                Button(
                    onClick = onStartWorkout,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("home_start_workout"),
                ) {
                    Icon(Icons.Filled.FitnessCenter, contentDescription = null)
                    Text(
                        "Start workout",
                        modifier = Modifier.padding(start = LiftLogSpacing.xs),
                    )
                }
            }

            when {
                state.isLoading -> item {
                    Text(
                        text = "Loading…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }

                state.errorMessage != null -> item {
                    Text(
                        text = state.errorMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.error,
                        modifier = Modifier.testTag("home_error"),
                    )
                    Button(onClick = viewModel::retry) { Text("Retry") }
                }

                else -> {
                    item { LastWorkoutCard(state, onOpenSession) }
                    item { BodyweightCard(state, onOpenProgress) }
                }
            }
        }
    }
}

@Composable
private fun LastWorkoutCard(
    state: HomeUiState,
    onOpenSession: (String) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    val session = state.latestSession
    SectionCard(title = "Last workout") {
        if (session == null) {
            Text(
                text = "No completed workouts yet — start one and finish it to see it here.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("home_no_workouts"),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenSession(session.sessionId) }
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("home_last_workout"),
                verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
            ) {
                Text(
                    text = session.sessionName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = buildString {
                        append("Completed ")
                        append(session.completedAt?.let { formatDateTime(it) } ?: "—")
                        val duration = session.durationMillis
                        if (duration != null) append(" · ${formatDuration(duration)}")
                    },
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("home_last_workout_date"),
                )
                Text(
                    text = "${session.exerciseCount} " +
                        (if (session.exerciseCount == 1) "exercise" else "exercises") +
                        " · ${session.completedSetCount} completed sets",
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun BodyweightCard(
    state: HomeUiState,
    onOpenProgress: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    val latestAndPrevious = state.latestAndPrevious
    SectionCard(title = "Bodyweight") {
        if (latestAndPrevious == null) {
            Text(
                text = "No measurements yet — add one in the Progress tab.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("home_no_measurements"),
            )
        } else {
            val (latest, previous) = latestAndPrevious
            val difference = state.bodyweightDifferenceKg
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenProgress)
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("home_bodyweight"),
                verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
            ) {
                Text(
                    text = formatKg(latest.weightKg),
                    style = MaterialTheme.typography.bodyLarge.tabular(),
                    color = colors.textPrimary,
                )
                Text(
                    text = formatDateTime(latest.measuredAt),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                )
                Text(
                    text = if (previous != null && difference != null) {
                        "${formatDelta(difference)} vs previous measurement"
                    } else {
                        "First measurement"
                    },
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("home_bodyweight_delta"),
                )
            }
        }
    }
}

/** Signed one-decimal delta: "+0.4 kg" / "-0.3 kg" (plan §8.3 semantics). */
private fun formatDelta(kg: Double): String = String.format(Locale.ROOT, "%+.1f kg", kg)

private fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))