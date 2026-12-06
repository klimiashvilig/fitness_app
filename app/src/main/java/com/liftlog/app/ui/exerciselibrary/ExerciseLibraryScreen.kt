package com.liftlog.app.ui.exerciselibrary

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * Exercise library browser (plan §6.1/§5.5): seeded built-ins + custom exercises with
 * name search and category filtering (composing with AND), an archived-visibility toggle,
 * and clear built-in/custom distinction. Opening a row goes to the exercise editor;
 * exercises are never deleted here — archiving lives in the editor.
 */
@Composable
fun ExerciseLibraryScreen(
    onBack: () -> Unit,
    onOpenExercise: (String) -> Unit,
    onOpenNewExercise: () -> Unit,
    viewModel: ExerciseLibraryViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current

    // Refresh on every entry so exercises created/edited/archived elsewhere are current.
    LaunchedEffect(Unit) { viewModel.refresh() }

    Scaffold(
        topBar = { BackTopBar(title = "Exercise library", onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = LiftLogSpacing.md),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                label = { Text("Search exercises") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = LiftLogSpacing.sm)
                    .testTag("library_search"),
            )

            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                item {
                    FilterChip(
                        selected = state.category == null,
                        onClick = { viewModel.setCategory(null) },
                        label = { Text("All") },
                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                    )
                }
                items(ExerciseCategory.entries.toList()) { exerciseCategory ->
                    FilterChip(
                        selected = state.category == exerciseCategory,
                        onClick = { viewModel.setCategory(exerciseCategory) },
                        label = { Text(exerciseCategory.displayLabel()) },
                        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = LiftLogSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = if (state.showArchived) "Showing archived too" else "Hide archived",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
                Switch(
                    checked = state.showArchived,
                    onCheckedChange = viewModel::setShowArchived,
                    modifier = Modifier.testTag("library_archived_switch"),
                )
            }

            when {
                state.isLoading -> LoadingState()

                state.errorMessage != null -> ErrorState(
                    message = state.errorMessage!!,
                    onRetry = { viewModel.refresh() },
                )

                state.visibleExercises.isEmpty() -> EmptyState(
                    title = if (state.query.isBlank() && state.category == null) {
                        "No exercises"
                    } else {
                        "No matches"
                    },
                    subtitle = if (state.query.isBlank() && state.category == null) {
                        null
                    } else {
                        "Try a different search or category."
                    },
                )

                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(bottom = LiftLogSpacing.lg),
                ) {
                    item {
                        Text(
                            text = "${state.visibleExercises.size} " +
                                (if (state.visibleExercises.size == 1) "exercise" else "exercises"),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(vertical = LiftLogSpacing.xxs),
                        )
                    }
                    items(state.visibleExercises, key = { it.exerciseId }) { exercise ->
                        ExerciseRow(
                            exercise = exercise,
                            onClick = { onOpenExercise(exercise.exerciseId) },
                        )
                        HorizontalDivider(color = colors.divider)
                    }
                }
            }

            TextButton(
                onClick = onOpenNewExercise,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .padding(bottom = LiftLogSpacing.sm),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(LiftLogSpacing.xs))
                Text(text = "New custom exercise")
            }
        }
    }
}

@Composable
private fun ExerciseRow(exercise: Exercise, onClick: () -> Unit) {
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
                text = exercise.name,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
            Text(
                text = exercise.subtitleLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        if (exercise.isArchived) {
            MiniTag("Archived")
            Spacer(Modifier.width(LiftLogSpacing.xxs))
        }
        MiniTag(if (exercise.isCustom) "Custom" else "Built-in")
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open exercise",
            tint = colors.textSecondary,
        )
    }
}

/** "Chest · Weighted · Total load (e.g. barbell + plates)" style detail line. */
private fun Exercise.subtitleLabel(): String =
    "${category.displayLabel()} · ${exerciseType.displayLabel()} · ${weightConvention.displayLabel()}"