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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.tracksWeightConvention
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/** Upper bound for the picker list so search + category chips stay reachable on tall lists. */
private val PickerListMaxHeight = 420.dp

/**
 * Exercise picker used wherever the user adds an exercise from the library (routine slots and
 * the active workout; the Progress screen reuses it read-only). One implementation keeps
 * search, category chips, built-in/custom labels, and the "No matches" empty state identical
 * everywhere.
 *
 * Archived exercises are excluded by the caller (the repository's default listing).
 *
 * With [allowCreateCustom], the FIRST row is always "＋ Custom exercise" — under every category
 * chip, while searching, and even when the list is empty. Tapping it opens an inline create
 * form (name, category, measures, load, and the weight convention when weighted); while the
 * user types the name, up to five SIMILAR existing exercises are offered as a duplicate guard
 * ([similarExercises]). Creating saves through the exercise editor's repository path and
 * delivers the saved exercise to [onPick] exactly like choosing an existing one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisePickerSheet(
    exercises: List<Exercise>,
    onDismiss: () -> Unit,
    onPick: (Exercise) -> Unit,
    title: String = "Add exercise",
    allowCreateCustom: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    var query by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    var creatingCustom by rememberSaveable { mutableStateOf(false) }
    val createViewModel: ExercisePickerCreateViewModel = viewModel()
    val category = categoryName?.let { name ->
        ExerciseCategory.entries.firstOrNull { it.name == name }
    }
    val visible = filterExercises(exercises, query, category)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Content scrolls: a drag inside the list must never dismiss or drag the sheet.
        // Dismissal stays available via the Close button, the scrim tap, and system back.
        sheetGesturesEnabled = false,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LiftLogSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("picker_close")) {
                    Icon(Icons.Filled.Close, contentDescription = "Close")
                }
            }
            Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
            if (creatingCustom && allowCreateCustom) {
                CustomExerciseForm(
                    exercises = exercises,
                    initialCategory = category ?: ExerciseCategory.OTHER,
                    createViewModel = createViewModel,
                    onBack = {
                        createViewModel.reset()
                        creatingCustom = false
                    },
                    onPick = onPick,
                )
            } else {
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
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
                    modifier = Modifier.testTag("picker_category_row"),
                ) {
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
                            modifier = Modifier
                                .heightIn(min = LiftLogSpacing.touchTargetMin)
                                .testTag("picker_category_${exerciseCategory.name}"),
                        )
                    }
                }
                Spacer(Modifier.heightIn(min = LiftLogSpacing.xs))
                if (allowCreateCustom) {
                    // The custom row is ALWAYS first — under every chip, while searching,
                    // and even when the exercise list is empty.
                    CustomExerciseRow(onClick = {
                        createViewModel.reset()
                        creatingCustom = true
                    })
                    HorizontalDivider(color = colors.divider)
                }
                if (visible.isEmpty() && !allowCreateCustom) {
                    EmptyState(
                        title = "No matches",
                        subtitle = "Try a different search or category.",
                    )
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = PickerListMaxHeight)
                            .testTag("picker_list"),
                    ) {
                        items(visible, key = { it.exerciseId }) { exercise ->
                            ExerciseRow(exercise = exercise, onPick = onPick)
                            HorizontalDivider(color = colors.divider)
                        }
                    }
                }
                if (visible.isEmpty() && allowCreateCustom) {
                    EmptyState(
                        title = "No matches",
                        subtitle = "Try a different search or category — or create the " +
                            "exercise above.",
                    )
                }
            }
            Spacer(Modifier.heightIn(min = LiftLogSpacing.md))
        }
    }
}

@Composable
private fun ExerciseRow(exercise: Exercise, onPick: (Exercise) -> Unit) {
    val colors = LocalLiftLogColors.current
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
}

@Composable
private fun CustomExerciseRow(onClick: () -> Unit) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .padding(vertical = LiftLogSpacing.xs)
            .testTag("picker_custom_row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "＋ Custom exercise",
            style = MaterialTheme.typography.bodyLarge,
            color = colors.accent,
        )
    }
}

/**
 * The inline create form. The category starts from the active chip (OTHER on "All"); the
 * convention row appears only for load modes that track one. While the name is typed, the
 * similar-exercise suggestions render above the fields — tapping one picks that EXISTING
 * exercise (and never creates a duplicate).
 */
@Composable
private fun CustomExerciseForm(
    exercises: List<Exercise>,
    initialCategory: ExerciseCategory,
    createViewModel: ExercisePickerCreateViewModel,
    onBack: () -> Unit,
    onPick: (Exercise) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val createState by createViewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(initialCategory.name) }
    var measurementMode by rememberSaveable { mutableStateOf(MeasurementMode.REPS.name) }
    var loadMode by rememberSaveable { mutableStateOf(LoadMode.EXTERNAL_WEIGHT.name) }
    var weightConvention by rememberSaveable { mutableStateOf(WeightConvention.COMBINED_TOTAL.name) }

    val currentLoadMode = loadMode.toEnumLoadMode()
    val suggestions = remember(name, exercises) {
        similarExercises(name, exercises)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = PickerListMaxHeight + 120.dp)
            .verticalScroll(rememberScrollState())
            .testTag("picker_custom_form"),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "New custom exercise",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onBack, modifier = Modifier.testTag("picker_custom_back")) {
                Text("Back")
            }
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Name") },
            singleLine = true,
            isError = createState.errorMessage != null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("picker_custom_name"),
        )
        if (suggestions.isNotEmpty()) {
            Text(
                text = "Similar exercises — tap to use an existing one:",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
            suggestions.forEach { suggestion ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(suggestion) }
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .padding(vertical = LiftLogSpacing.xxs)
                        .testTag("picker_similar_${suggestion.exerciseId}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = suggestion.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = suggestion.category.displayLabel(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    MiniTag("Existing")
                }
                HorizontalDivider(color = colors.divider)
            }
        }
        LiftLogDropdown(
            label = "Category",
            selectedLabel = category.toEnumCategory().displayLabel(),
            options = ExerciseCategory.entries.map { cat ->
                LiftLogDropdownOption(key = cat.name, label = cat.displayLabel())
            },
            onSelect = { key -> category = key },
            testTag = "picker_custom_category",
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "Measures",
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
            items(MeasurementMode.entries.toList()) { mode ->
                FilterChip(
                    selected = measurementMode == mode.name,
                    onClick = { measurementMode = mode.name },
                    label = { Text(mode.displayLabel()) },
                    modifier = Modifier
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("picker_measure_${mode.name}"),
                )
            }
        }
        Text(
            text = "Load",
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
            items(LoadMode.entries.toList()) { mode ->
                FilterChip(
                    selected = loadMode == mode.name,
                    onClick = {
                        loadMode = mode.name
                        weightConvention =
                            conventionForLoadMode(mode, weightConvention.toEnumConvention())
                                .name
                    },
                    label = { Text(mode.displayLabel()) },
                    modifier = Modifier
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("picker_load_${mode.name}"),
                )
            }
        }
        if (currentLoadMode.tracksWeightConvention) {
            Text(
                text = "Weight convention",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                listOf(WeightConvention.PER_ITEM, WeightConvention.COMBINED_TOTAL).forEach {
                    convention ->
                    FilterChip(
                        selected = weightConvention == convention.name,
                        onClick = { weightConvention = convention.name },
                        label = { Text(convention.displayLabel()) },
                        modifier = Modifier
                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                            .testTag("picker_convention_${convention.name}"),
                    )
                }
            }
        }
        createState.errorMessage?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.testTag("picker_custom_error"),
            )
        }
        Button(
            onClick = {
                createViewModel.create(
                    CustomExerciseDraft(
                        name = name,
                        category = category.toEnumCategory(),
                        measurementMode = measurementMode.toEnumMeasurementMode(),
                        loadMode = currentLoadMode,
                        weightConvention = weightConvention.toEnumConvention(),
                    ),
                    onCreated = onPick,
                )
            },
            enabled = !createState.isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LiftLogSpacing.touchTargetMin)
                .testTag("picker_custom_create"),
        ) {
            Text(if (createState.isSaving) "Creating…" else "Create exercise")
        }
    }
}

private fun String.toEnumCategory(): ExerciseCategory =
    ExerciseCategory.entries.firstOrNull { it.name == this } ?: ExerciseCategory.OTHER

private fun String.toEnumMeasurementMode(): MeasurementMode =
    MeasurementMode.entries.firstOrNull { it.name == this } ?: MeasurementMode.REPS

private fun String.toEnumLoadMode(): LoadMode =
    LoadMode.entries.firstOrNull { it.name == this } ?: LoadMode.EXTERNAL_WEIGHT

private fun String.toEnumConvention(): WeightConvention =
    WeightConvention.entries.firstOrNull { it.name == this } ?: WeightConvention.COMBINED_TOTAL