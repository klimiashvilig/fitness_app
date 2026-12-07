package com.liftlog.app.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.formatKg
import com.liftlog.app.ui.bodyweight.BodyweightWeightParse
import com.liftlog.app.ui.bodyweight.formatBodyweightForInput
import com.liftlog.app.ui.bodyweight.formatLocalDateText
import com.liftlog.app.ui.bodyweight.formatLocalTimeText
import com.liftlog.app.ui.bodyweight.localDateTimeToUtcMillis
import com.liftlog.app.ui.bodyweight.parseBodyweightWeightText
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Scroll cap for the measurement editor sheet (bounded + scrollable, as elsewhere). */
private val EditorSheetMaxHeight = 560.dp

/**
 * Progress screen (plan §5.3). Since Task 5 the **bodyweight section is real persisted
 * data**: add/edit/delete measurements, a newest-first list preserving irregular
 * timestamps, and the latest weight with its date and the difference from the previous
 * measurement (plan §8.3 — a difference, never called a trend; charts arrive in Task 6).
 * The exercise-progression chart remains an explicitly badged demo until Task 6.
 *
 * Units: kilograms only — the app has no kg/lb preference yet (plan KI-8 deferred); stored
 * values are never converted or rewritten.
 */
@Composable
fun ProgressScreen(
    viewModel: ProgressViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showAddEditor by rememberSaveable { mutableStateOf(false) }
    var editingMeasurementId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteCandidate by rememberSaveable { mutableStateOf<String?>(null) }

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
                SectionCard(title = "Exercise progression", demo = true) {
                    Text(
                        text = "Bench Press",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    DemoSparkline(
                        data = listOf(80f, 82.5f, 85f, 85f, 87.5f, 90f, 92.5f, 95f),
                        color = colors.seriesPalette[0],
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .padding(top = LiftLogSpacing.xs),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = LiftLogSpacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.md),
                    ) {
                        LegendChip("4–6 reps", colors.seriesPalette[0])
                        LegendChip("6–8 reps", colors.seriesPalette[1])
                        LegendChip("Unspecified", colors.textSecondary)
                    }
                    Text(
                        text = "Real charts with per-rep-range series, tooltips and 1M–ALL filters arrive in Task 6.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = LiftLogSpacing.xs),
                    )
                }
            }

            item {
                BodyweightSection(
                    state = state,
                    onAdd = { showAddEditor = true },
                    onEdit = { measurement -> editingMeasurementId = measurement.measurementId },
                    onDelete = { measurement -> deleteCandidate = measurement.measurementId },
                )
            }
        }
    }

    if (showAddEditor) {
        MeasurementEditorSheet(
            initial = null,
            isSaving = state.isSaving,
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
                        "“${formatKg(it.weightKg)} on ${formatDateTime(it.measuredAt)}” will be " +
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

@Composable
private fun BodyweightSection(
    state: ProgressUiState,
    onAdd: () -> Unit,
    onEdit: (BodyweightMeasurement) -> Unit,
    onDelete: (BodyweightMeasurement) -> Unit,
) {
    val colors = LocalLiftLogColors.current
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
            val (latest, previous) = latestAndPrevious
            Text(
                text = formatKg(latest.weightKg),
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
                    text = "${formatDelta(difference)} vs previous measurement",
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
                text = formatKg(measurement.weightKg),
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
 * an edit is prepopulated from the stored instant converted to local date/time. The fields
 * use strict, unambiguous patterns (`yyyy-MM-dd`, 24-hour `HH:mm`) so the stored instant is
 * always exactly the local date/time shown — invalid input blocks the save with an inline
 * message and is never silently replaced by the current time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeasurementEditorSheet(
    initial: BodyweightMeasurement?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (BodyweightMeasurement) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val colors = LocalLiftLogColors.current
    val now = remember { System.currentTimeMillis() }
    var weightText by remember(initial) {
        mutableStateOf(initial?.let { formatBodyweightForInput(it.weightKg) }.orEmpty())
    }
    var dateText by remember(initial) { mutableStateOf(formatLocalDateText(initial?.measuredAt ?: now)) }
    var timeText by remember(initial) { mutableStateOf(formatLocalTimeText(initial?.measuredAt ?: now)) }
    var notesText by remember(initial) { mutableStateOf(initial?.notes.orEmpty()) }
    var weightError by remember(initial) { mutableStateOf<String?>(null) }
    var dateTimeError by remember(initial) { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
        Text(
            text = if (initial == null) "Add measurement" else "Edit measurement",
            style = MaterialTheme.typography.titleLarge,
            color = colors.textPrimary,
        )
        OutlinedTextField(
            value = weightText,
            onValueChange = { weightText = it; weightError = null },
            label = { Text("Weight (kg)") },
            singleLine = true,
            isError = weightError != null,
            supportingText = weightError?.let { error -> { Text(error) } },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bodyweight_weight_input"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm)) {
            OutlinedTextField(
                value = dateText,
                onValueChange = { dateText = it; dateTimeError = null },
                label = { Text("Date (yyyy-mm-dd)") },
                singleLine = true,
                isError = dateTimeError != null,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("bodyweight_date_input"),
            )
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
                    .weight(1f)
                    .testTag("bodyweight_time_input"),
            )
        }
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
                val parsedWeight = parseBodyweightWeightText(weightText)
                val weightProblem = when (parsedWeight) {
                    is BodyweightWeightParse.Valid -> null
                    is BodyweightWeightParse.Empty -> "Enter the weight in kilograms"
                    is BodyweightWeightParse.Invalid -> parsedWeight.message
                }
                weightError = weightProblem
                val measuredAt = localDateTimeToUtcMillis(dateText, timeText)
                dateTimeError = if (measuredAt == null) {
                    "Enter a real date and time, e.g. 2026-12-06 and 07:30"
                } else {
                    null
                }
                if (weightProblem == null && measuredAt != null) {
                    onSave(
                        BodyweightMeasurement(
                            measurementId = initial?.measurementId.orEmpty(),
                            measuredAt = measuredAt,
                            weightKg = (parsedWeight as BodyweightWeightParse.Valid).value,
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

/** Signed one-decimal delta for the summary: "+0.4 kg" / "-0.3 kg" (plan §8.3 semantics). */
private fun formatDelta(kg: Double): String = String.format(Locale.ROOT, "%+.1f kg", kg)

private fun formatDateTime(epochMillis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))

/** Static demo polyline — placeholder geometry only, not backed by any data (Task 6). */
@Composable
private fun DemoSparkline(data: List<Float>, color: Color, modifier: Modifier = Modifier) {
    val colors = LocalLiftLogColors.current
    Canvas(modifier = modifier) {
        if (data.size < 2) return@Canvas
        val minValue = data.min()
        val maxValue = data.max()
        val range = (maxValue - minValue).coerceAtLeast(1f)
        val stepX = size.width / (data.size - 1)
        val path = Path()
        data.forEachIndexed { index, value ->
            val x = index * stepX
            val y = size.height * 0.9f - ((value - minValue) / range) * size.height * 0.8f
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // Muted baseline grid (one line) — muted chart grid treatment per plan §3.3/§8
        drawLine(
            color = colors.divider,
            start = androidx.compose.ui.geometry.Offset(0f, size.height),
            end = androidx.compose.ui.geometry.Offset(size.width, size.height),
            strokeWidth = 1.dp.toPx(),
        )
        drawPath(path = path, color = color, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun LegendChip(label: String, color: Color) {
    val colors = LocalLiftLogColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
        Canvas(Modifier.size(10.dp)) { drawRect(color = color) }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = colors.textSecondary,
        )
    }
}