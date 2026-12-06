package com.liftlog.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/** Upper bound for the picker list so search + category chips stay reachable on tall lists. */
private val PickerListMaxHeight = 420.dp

/**
 * Exercise picker used wherever the user adds an exercise from the library (routine slots —
 * plan §6.3 — and the active workout — plan §7.1). One implementation keeps search, category
 * chips, built-in/custom labels, and the "No matches" empty state identical everywhere.
 *
 * Archived exercises are excluded by the caller (the repository's default listing).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerSheet(
    exercises: List<Exercise>,
    onDismiss: () -> Unit,
    onPick: (Exercise) -> Unit,
    title: String = "Add exercise",
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    var query by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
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
                text = title,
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