package com.liftlog.app.ui.progress

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.displayWeightValue
import com.liftlog.app.domain.model.formatWeight
import com.liftlog.app.domain.model.formatWeightDelta
import com.liftlog.app.domain.model.weightUnitLabel
import com.liftlog.app.ui.bodyweight.BodyweightWeightParse
import com.liftlog.app.ui.bodyweight.clampDay
import com.liftlog.app.ui.bodyweight.daysInMonth
import com.liftlog.app.ui.bodyweight.formatBodyweightForInput
import com.liftlog.app.ui.bodyweight.formatLocalTimeText
import com.liftlog.app.ui.bodyweight.localDateParts
import com.liftlog.app.ui.bodyweight.localDateTimeToUtcMillis
import com.liftlog.app.ui.bodyweight.parseBodyweightWeightText
import com.liftlog.app.ui.bodyweight.yearOptions
import com.liftlog.app.ui.components.ExercisePickerSheet
import com.liftlog.app.ui.components.LiftLogDropdown
import com.liftlog.app.ui.components.LiftLogDropdownOption
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.components.WeightUnitSelector
import com.liftlog.app.ui.components.charts.LiftLogChartPoint
import com.liftlog.app.ui.components.charts.LiftLogChartSeries
import com.liftlog.app.ui.components.charts.LiftLogLineChart
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Scroll cap for the measurement editor sheet (bounded + scrollable, as elsewhere). */
private val EditorSheetMaxHeight = 560.dp

/** Month labels for the bodyweight date dropdowns (index 0 = January). */
private val MONTH_NAMES = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

/**
 * Progress screen (plan §5.3). Since Task 6 BOTH sections are real:
 * - Exercise progression: pick an exercise with historical data (custom and archived included)
 *   and open its chart destination (per-rep-range series, filters, tooltips, records).
 * - Bodyweight: the Task 5 CRUD plus a date-based chart with 1M–ALL filters, the latest
 *   measurement, the previous-measurement difference (always from the FULL dataset), and the
 *   change over the selected period.
 *
 * Units: values are stored in canonical kilograms; the kg/lb preference (Task 6, KI-8) is
 * applied at every input/display boundary and never rewrites a stored value.
 */
@Composable
fun ProgressScreen(
    onOpenExerciseProgress: (exerciseId: String, exerciseName: String) -> Unit,
    viewModel: ProgressViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddEditor by rememberSaveable { mutableStateOf(false) }
    var showExercisePicker by rememberSaveable { mutableStateOf(false) }
    var editingMeasurementId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteCandidate by rememberSaveable { mutableStateOf<String?>(null) }

    // The picker's candidate list reflects workouts logged elsewhere; refresh on entry.
    LaunchedEffect(Unit) { viewModel.refreshTrainedExercises() }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            viewModel.consumeMessage()
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("progress_list"),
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
                    text = "Progress",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }

            item {
                ExerciseProgressionCard(
                    state = state,
                    onChoose = { showExercisePicker = true },
                    onReopen = { exerciseId, exerciseName ->
                        viewModel.markExerciseViewed(exerciseId, exerciseName)
                        onOpenExerciseProgress(exerciseId, exerciseName)
                    },
                )
            }

            item {
                BodyweightSection(
                    state = state,
                    onAdd = { showAddEditor = true },
                    onEdit = { measurement -> editingMeasurementId = measurement.measurementId },
                    onDelete = { measurement -> deleteCandidate = measurement.measurementId },
                    onRangeChange = viewModel::setBodyweightRange,
                )
            }
        }
    }

    if (showExercisePicker) {
        ExercisePickerSheet(
            exercises = state.trainedExercises,
            onDismiss = { showExercisePicker = false },
            onPick = { exercise ->
                showExercisePicker = false
                viewModel.markExerciseViewed(exercise.exerciseId, exercise.name)
                onOpenExerciseProgress(exercise.exerciseId, exercise.name)
            },
            title = "Exercise with logged history",
        )
    }

    if (showAddEditor) {
        MeasurementEditorSheet(
            initial = null,
            isSaving = state.isSaving,
            weightUnit = state.weightUnit,
            onDismiss = { showAddEditor = false },
            onSave = { measurement ->
                showAddEditor = false
                viewModel.saveMeasurement(measurement)
            },
        )
    }

    val editing = editingMeasurementId
    if (editing != null) {
        val measurement = state.measurements.firstOrNull { it.measurementId == editing }
        if (measurement != null) {
            MeasurementEditorSheet(
                initial = measurement,
                isSaving = state.isSaving,
                weightUnit = state.weightUnit,
                onDismiss = { editingMeasurementId = null },
                onSave = { updated ->
                    editingMeasurementId = null
                    viewModel.saveMeasurement(updated)
                },
            )
        } else {
            // The record vanished (deleted elsewhere) — close the sheet gracefully.
            LaunchedEffect(Unit) { editingMeasurementId = null }
        }
    }

    val deleting = deleteCandidate
    if (deleting != null) {
        val measurement = state.measurements.firstOrNull { it.measurementId == deleting }
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete this measurement?") },
            text = {
                Text(
                    measurement?.let {
                        "“${formatWeight(it.weightKg, state.weightUnit)} on " +
                            "${formatDateTime(it.measuredAt)}” will be " +
                            "permanently deleted. This cannot be undone."
                    } ?: "This measurement no longer exists.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteCandidate = null
                        viewModel.deleteMeasurement(deleting)
                    },
                    modifier = Modifier.testTag("bodyweight_delete_confirm"),
                ) {
                    Text("Delete", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteCandidate = null },
                    modifier = Modifier.testTag("bodyweight_delete_cancel"),
                ) {
                    Text("Cancel")
                }
            },
            modifier = Modifier.testTag("bodyweight_delete_dialog"),
        )
    }
}

/**
 * The real exercise-progression entry card (replaces the Task 1–5 badged demo): pick an
 * exercise with historical data — including custom and archived exercises — and open its
 * chart destination. Re-opens the last viewed exercise when there is one.
 */
@Composable
private fun ExerciseProgressionCard(
    state: ProgressUiState,
    onChoose: () -> Unit,
    onReopen: (exerciseId: String, exerciseName: String) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    SectionCard(title = "Exercise progression") {
        Text(
            text = "Weight over time per target rep range, with tooltips, date filters, " +
                "and personal records.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        val lastId = state.lastViewedExerciseId
        val lastName = state.lastViewedExerciseName
        if (lastId != null && lastName != null) {
            OutlinedButton(
                onClick = { onReopen(lastId, lastName) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("exercise_progress_reopen"),
            ) {
                Text("View $lastName progression")
            }
        }
        OutlinedButton(
            onClick = onChoose,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LiftLogSpacing.touchTargetMin)
                .testTag("exercise_progress_select"),
        ) {
            Text(if (lastId != null) "Choose a different exercise" else "Select exercise")
        }
        if (state.trainedExercises.isEmpty()) {
            Text(
                text = "No exercise has logged history yet — finish a workout with weights " +
                    "first.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.testTag("exercise_progress_no_history"),
            )
        }
    }
}

@Composable
private fun BodyweightSection(
    state: ProgressUiState,
    onAdd: () -> Unit,
    onEdit: (BodyweightMeasurement) -> Unit,
    onDelete: (BodyweightMeasurement) -> Unit,
    onRangeChange: (ChartDateRange) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    var selectedPointText by remember(state.bodyweightRange) { mutableStateOf<String?>(null) }
    SectionCard(title = "Bodyweight") {
        val latestAndPrevious = state.latestAndPrevious
        if (state.isLoading) {
            Text(
                text = "Loading…",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
            )
        } else if (latestAndPrevious == null) {
            Text(
                text = "No measurements yet — record your first bodyweight measurement.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("bodyweight_empty"),
            )
        } else {
            // Summary stays based on the FULL chronological dataset — never the chart filter.
            val (latest, previous) = latestAndPrevious
            Text(
                text = formatWeight(latest.weightKg, latest.weightUnit ?: state.weightUnit),
                style = MaterialTheme.typography.headlineSmall.tabular(),
                color = colors.textPrimary,
                modifier = Modifier.testTag("bodyweight_latest"),
            )
            Text(
                text = formatDateTime(latest.measuredAt),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
                modifier = Modifier.testTag("bodyweight_latest_date"),
            )
            val difference = state.differenceKg
            if (previous != null && difference != null) {
                Text(
                    text = "${formatWeightDelta(difference, state.weightUnit)} vs previous measurement",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("bodyweight_delta"),
                )
            } else {
                Text(
                    text = "First measurement",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("bodyweight_delta"),
                )
            }
        }

        if (!state.isLoading && state.measurements.isNotEmpty()) {
            HorizontalDivider(color = colors.divider)
            Text(
                text = "Chart",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                ChartDateRange.entries.forEach { range ->
                    FilterChip(
                        selected = state.bodyweightRange == range,
                        onClick = { onRangeChange(range) },
                        label = { Text(range.label) },
                        modifier = Modifier
                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                            .testTag("bodyweight_filter_${range.label}"),
                    )
                }
            }
            val chartSeries = bodyweightChartSeries(state)
            if (chartSeries.firstOrNull()?.points?.isNotEmpty() != true) {
                Text(
                    text = "No measurements in the selected period.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("bodyweight_chart_empty"),
                )
            } else {
                LiftLogLineChart(
                    series = chartSeries,
                    dateRange = state.bodyweightRange,
                    xAxisLabel = { ExerciseProgressScreenDates.formatAxisLabel(it.toLong()) },
                    yAxisLabel = { value ->
                        "${trimOneDecimal(value)} ${weightUnitLabel(state.weightUnit)}"
                    },
                    tooltipFor = { _, x, _ ->
                        bodyweightTooltip(state.measurements, x.toLong(), state.weightUnit)
                    },
                    onSelection = { selectedPointText = it },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val selection = selectedPointText
            if (selection != null) {
                Text(
                    text = selection,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = colors.textPrimary,
                    modifier = Modifier
                        .testTag("bodyweight_point_detail")
                        .padding(top = LiftLogSpacing.xxs),
                )
            }
            val periodChange = state.periodChangeKg
            if (periodChange != null) {
                Text(
                    text = "Change over selected period: " +
                        "${formatWeightDelta(periodChange, state.weightUnit)}",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = colors.textPrimary,
                    modifier = Modifier
                        .padding(top = LiftLogSpacing.xxs)
                        .testTag("bodyweight_period_change"),
                )
            } else {
                Text(
                    text = "At least two measurements in the period are needed for a period change.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("bodyweight_period_change"),
                )
            }
        }

        OutlinedButton(
            onClick = onAdd,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LiftLogSpacing.touchTargetMin)
                .padding(top = LiftLogSpacing.xs)
                .testTag("bodyweight_add"),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(
                "Add measurement",
                modifier = Modifier.padding(start = LiftLogSpacing.xs),
            )
        }

        if (!state.isLoading && state.measurements.isNotEmpty()) {
            HorizontalDivider(color = colors.divider)
            state.measurements.forEachIndexed { index, measurement ->
                MeasurementRow(
                    index = index,
                    measurement = measurement,
                    weightUnit = state.weightUnit,
                    onEdit = { onEdit(measurement) },
                    onDelete = { onDelete(measurement) },
                )
                HorizontalDivider(color = colors.divider)
            }
        }
    }
}

@Composable
private fun MeasurementRow(
    index: Int,
    measurement: BodyweightMeasurement,
    weightUnit: WeightUnit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .padding(vertical = LiftLogSpacing.xxs)
            .testTag("bodyweight_row_$index"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = formatWeight(measurement.weightKg, measurement.weightUnit ?: weightUnit),
                style = MaterialTheme.typography.bodyLarge.tabular(),
                color = colors.textPrimary,
                modifier = Modifier.testTag("bodyweight_row_weight_$index"),
            )
            Text(
                text = formatDateTime(measurement.measuredAt),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
                modifier = Modifier.testTag("bodyweight_row_date_$index"),
            )
            val notes = measurement.notes
            if (!notes.isNullOrBlank()) {
                Text(
                    text = "Note: $notes",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                    modifier = Modifier.testTag("bodyweight_row_notes_$index"),
                )
            }
        }
        IconButton(
            onClick = onEdit,
            modifier = Modifier.testTag("bodyweight_edit_$index"),
        ) {
            Icon(Icons.Filled.Edit, contentDescription = "Edit measurement")
        }
        IconButton(
            onClick = onDelete,
            modifier = Modifier.testTag("bodyweight_delete_$index"),
        ) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete measurement", tint = colors.error)
        }
    }
}

/**
 * Add/edit measurement sheet. A new measurement defaults to the **current local date/time**;
 * an edit is prepopulated from the stored instant converted to local date/time. The date is
 * chosen from year/month/day dropdowns (a dropdown-built date is always a real calendar date),
 * and the time stays a typed 24-hour `HH:mm` field — a malformed time blocks the save with an
 * inline message and is never silently replaced. The weight field is typed in the display unit
 * with an in-field kg/lb selector; switching the unit CONVERTS the typed text (it never resets
 * it) and the value is stored as canonical kilograms on save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeasurementEditorSheet(
    initial: BodyweightMeasurement?,
    isSaving: Boolean,
    weightUnit: WeightUnit,
    onDismiss: () -> Unit,
    onSave: (BodyweightMeasurement) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    val now = remember { System.currentTimeMillis() }
    val initialDateParts = remember(initial, now) { localDateParts(initial?.measuredAt ?: now) }
    // The in-field selector DECLARES the typed number's unit and never converts the digits,
    // and it never touches the app-wide preference. A new entry starts from the global
    // preference; an edit starts from the stored row's own (declared) unit.
    var selectedUnit by remember(initial) {
        mutableStateOf(initial?.weightUnit ?: weightUnit)
    }
    var weightText by remember(initial) {
        mutableStateOf(
            initial?.let {
                formatBodyweightForInput(it.weightKg, it.weightUnit ?: weightUnit)
            }.orEmpty(),
        )
    }
    var selectedYear by remember(initial) { mutableStateOf(initialDateParts.first) }
    var selectedMonth by remember(initial) { mutableStateOf(initialDateParts.second) }
    var selectedDay by remember(initial) { mutableStateOf(initialDateParts.third) }
    var timeText by remember(initial) { mutableStateOf(formatLocalTimeText(initial?.measuredAt ?: now)) }
    var notesText by remember(initial) { mutableStateOf(initial?.notes.orEmpty()) }
    var weightError by remember(initial) { mutableStateOf<String?>(null) }
    var dateTimeError by remember(initial) { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Content scrolls: a drag inside the sheet must never dismiss or drag it. Dismissal
        // stays available via the Close button, the scrim tap, and system back.
        sheetGesturesEnabled = false,
        modifier = Modifier.fillMaxWidth(),
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = EditorSheetMaxHeight)
            // Internally scrollable: the sheet stays bounded on small screens (the Task 3
            // API 24 sheet-clipping lesson applies here too).
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LiftLogSpacing.md)
            .padding(bottom = LiftLogSpacing.lg)
            .testTag("bodyweight_editor"),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (initial == null) "Add measurement" else "Edit measurement",
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("bodyweight_editor_close")) {
                Icon(Icons.Filled.Close, contentDescription = "Close")
            }
        }
        OutlinedTextField(
            value = weightText,
            onValueChange = { weightText = it; weightError = null },
            label = { Text("Weight") },
            singleLine = true,
            isError = weightError != null,
            supportingText = weightError?.let { error -> { Text(error) } },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
            trailingIcon = {
                WeightUnitSelector(
                    unit = selectedUnit,
                    onSelect = { selectedUnit = it },
                    testTag = "bodyweight_weight_unit",
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bodyweight_weight_input"),
        )
        // Date as three dropdowns: an impossible date can never be built, so the day list
        // always matches the selected year/month (Mar 31 → Feb clamps to 28/29).
        val currentYear = remember(now) { localDateParts(now).first }
        Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
            LiftLogDropdown(
                label = "Year",
                selectedLabel = selectedYear.toString(),
                options = yearOptions(currentYear, selectedYear).map { year ->
                    LiftLogDropdownOption(key = year.toString(), label = year.toString())
                },
                onSelect = { key ->
                    selectedYear = key.toInt()
                    selectedDay = clampDay(selectedYear, selectedMonth, selectedDay)
                    dateTimeError = null
                },
                testTag = "bodyweight_year",
                modifier = Modifier.weight(1.2f),
            )
            LiftLogDropdown(
                label = "Month",
                selectedLabel = MONTH_NAMES[selectedMonth - 1],
                options = (1..12).map { month ->
                    LiftLogDropdownOption(key = month.toString(), label = MONTH_NAMES[month - 1])
                },
                onSelect = { key ->
                    selectedMonth = key.toInt()
                    selectedDay = clampDay(selectedYear, selectedMonth, selectedDay)
                    dateTimeError = null
                },
                testTag = "bodyweight_month",
                modifier = Modifier.weight(1f),
            )
            LiftLogDropdown(
                label = "Day",
                selectedLabel = selectedDay.toString(),
                options = (1..daysInMonth(selectedYear, selectedMonth)).map { day ->
                    LiftLogDropdownOption(key = day.toString(), label = day.toString())
                },
                onSelect = { key ->
                    selectedDay = key.toInt()
                    dateTimeError = null
                },
                testTag = "bodyweight_day",
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = timeText,
            onValueChange = { timeText = it; dateTimeError = null },
            label = { Text("Time (HH:MM)") },
            singleLine = true,
            isError = dateTimeError != null,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bodyweight_time_input"),
        )
        if (dateTimeError != null) {
            Text(
                text = dateTimeError!!,
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
                modifier = Modifier.testTag("bodyweight_datetime_error"),
            )
        }
        OutlinedTextField(
            value = notesText,
            onValueChange = { notesText = it },
            label = { Text("Note (optional)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bodyweight_notes_input"),
        )
        Button(
            onClick = {
                val parsedWeight = parseBodyweightWeightText(weightText, selectedUnit)
                val weightProblem = when (parsedWeight) {
                    is BodyweightWeightParse.Valid -> null
                    is BodyweightWeightParse.Empty ->
                        "Enter the weight in ${weightUnitLabel(selectedUnit)}"
                    is BodyweightWeightParse.Invalid -> parsedWeight.message
                }
                weightError = weightProblem
                val measuredAt = localDateTimeToUtcMillis(selectedYear, selectedMonth, selectedDay, timeText)
                dateTimeError = if (measuredAt == null) {
                    "Enter a real time, e.g. 07:30"
                } else {
                    null
                }
                if (weightProblem == null && measuredAt != null) {
                    onSave(
                        BodyweightMeasurement(
                            measurementId = initial?.measurementId.orEmpty(),
                            measuredAt = measuredAt,
                            // Canonical kilograms (converted at the input boundary, §5.1).
                            weightKg = (parsedWeight as BodyweightWeightParse.Valid).value,
                            // The typed number's declared unit travels with the row.
                            weightUnit = selectedUnit,
                            notes = notesText.trim().ifBlank { null },
                            createdAt = 0L,
                            updatedAt = 0L,
                        ),
                    )
                }
            },
            enabled = !isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = LiftLogSpacing.touchTargetMin)
                .testTag("bodyweight_save"),
        ) {
            Text(if (isSaving) "Saving…" else "Save measurement")
        }
    }
    }
}

/** Single-series bodyweight chart model over ALL measurements: x = the actual (irregular)
 *  measurement instant. The chart component windows the points per the selected range chip. */
@Composable
private fun bodyweightChartSeries(state: ProgressUiState): List<LiftLogChartSeries> {
    val colors = LocalLiftLogColors.current
    return listOf(
        LiftLogChartSeries(
            key = BODYWEIGHT_SERIES_KEY,
            label = "Bodyweight",
            color = colors.accent,
            points = state.measurements.map { measurement ->
                LiftLogChartPoint(
                    x = measurement.measuredAt.toDouble(),
                    y = displayWeightValue(measurement.weightKg, state.weightUnit),
                )
            },
        ),
    )
}

private const val BODYWEIGHT_SERIES_KEY = "bodyweight"

/** Tooltip for one plotted measurement: date + actual time + weight in the display unit. */
internal fun bodyweightTooltip(
    measurements: List<BodyweightMeasurement>,
    measuredAt: Long,
    unit: WeightUnit,
): String? {
    val measurement = measurements.firstOrNull { it.measuredAt == measuredAt } ?: return null
    return "${ExerciseProgressScreenDates.formatDateTimeLabel(measurement.measuredAt)} · " +
        formatWeight(measurement.weightKg, unit)
}

/** Date labels for the bodyweight chart axes (device locale; formatters created per call —
 *  a statically cached SimpleDateFormat would capture the locale at class-load time). */
internal object ExerciseProgressScreenDates {

    fun formatAxisLabel(epochMillis: Long): String {
        val calendar = java.util.Calendar.getInstance()
        calendar.timeInMillis = epochMillis
        val currentYear = calendar.get(java.util.Calendar.YEAR)
        return if (calendar.get(java.util.Calendar.YEAR) == currentYear) {
            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMillis))
        } else {
            SimpleDateFormat("MMM d, yy", Locale.getDefault()).format(Date(epochMillis))
        }
    }

    fun formatDateTimeLabel(epochMillis: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))
}

/** One-decimal trim for axis values: "85" not "85.0". */
private fun trimOneDecimal(value: Double): String {
    val rounded = Math.round(value * 10) / 10.0
    return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
}

private fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))
