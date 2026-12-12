package com.liftlog.app.ui.progress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.domain.analytics.ChartPoint
import com.liftlog.app.domain.analytics.DurationBucket
import com.liftlog.app.domain.analytics.DurationChart
import com.liftlog.app.domain.analytics.DurationChartPoint
import com.liftlog.app.domain.analytics.ExerciseChart
import com.liftlog.app.domain.analytics.RepRangeBucket
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.displayWeightValue
import com.liftlog.app.domain.model.formatWeight
import com.liftlog.app.domain.model.weightUnitLabel
import com.liftlog.app.ui.components.BackTopBar
import com.liftlog.app.ui.components.EmptyState
import com.liftlog.app.ui.components.ErrorState
import com.liftlog.app.ui.components.LoadingState
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.components.charts.LiftLogChartLegend
import com.liftlog.app.ui.components.charts.LiftLogChartPoint
import com.liftlog.app.ui.components.charts.LiftLogChartSeries
import com.liftlog.app.ui.components.charts.LiftLogLineChart
import com.liftlog.app.ui.theme.LiftLogColors
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exercise-progression screen (Task 6, plan §5.3/§8.1): one exercise's weight-over-time chart
 * with separate series per exact target-repetition-range bucket, an explicit Unspecified
 * series, 1M–ALL date filters, tap tooltips showing the underlying set, an always-visible
 * text legend with per-series visibility toggles, and a compact all-time records section
 * (personal records + clearly-labelled Epley 1RM estimates).
 *
 * The chart plots the recorded `weight_kg` **as logged** — bodyweight is never added to
 * historical external loads, and exercises without a meaningful logged weight get an honest
 * unavailable state instead of a misleading zero-weight chart (ARCHITECTURE.md §8.1).
 */
@Composable
fun ExerciseProgressScreen(
    exerciseId: String,
    onBack: () -> Unit,
    viewModel: ExerciseProgressViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current
    // Selection mirror for the tapped chart point (canvas-drawn markers have no Compose
    // semantics — the text card below is the accessible/testable presentation of a point).
    var selectedPointText by remember(exerciseId, state.dateRange) { mutableStateOf<String?>(null) }

    LaunchedEffect(exerciseId) { viewModel.load(exerciseId) }

    Scaffold(topBar = {
        BackTopBar(
            title = state.exercise?.name ?: "Exercise progression",
            onBack = onBack,
        )
    }) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))
            state.errorMessage != null && state.exercise == null -> ErrorState(
                message = state.errorMessage!!,
                onRetry = { viewModel.retry() },
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag("exercise_progress_list"),
                contentPadding = PaddingValues(
                    start = LiftLogSpacing.md,
                    end = LiftLogSpacing.md,
                    top = LiftLogSpacing.sm,
                    bottom = LiftLogSpacing.lg,
                ),
                verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.md),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                            state.exercise?.let { exercise ->
                                if (exercise.isArchived) MiniTag("Archived")
                            }
                        }
                        Text(
                            text = "Weight progression by target rep range",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                        )
                        state.exercise?.let { exercise ->
                            Text(
                                text = plottedValueNote(exercise),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                                modifier = Modifier.testTag("plotted_value_note"),
                            )
                        }
                    }
                }

                item {
                    DateRangeFilterRow(
                        selected = state.dateRange,
                        onSelect = { range ->
                            selectedPointText = null
                            viewModel.setDateRange(range)
                        },
                    )
                }

                item {
                    ChartCard(
                        state = state,
                        onSelection = { selectedPointText = it },
                        onToggleSeries = viewModel::toggleSeries,
                    )
                }

                // Task 7 (ARCHITECTURE.md §20.5): the DURATION channel gets its own chart,
                // legend, and point mirror — routed by the stored duration channel, never
                // mixed with the weight chart above, and shown only when the exercise has
                // duration data at all.
                if (state.hasAnyDurationData) {
                    item {
                        DurationChartCard(
                            state = state,
                            onSelection = { selectedPointText = it },
                            onToggleDurationSeries = viewModel::toggleDurationSeries,
                        )
                    }
                }

                val selection = selectedPointText
                if (selection != null) {
                    item {
                        SectionCard(title = "Selected point") {
                            Text(
                                text = selection,
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                color = colors.textPrimary,
                                modifier = Modifier.testTag("chart_point_detail"),
                            )
                            Text(
                                text = "Tap another point to inspect it.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.textSecondary,
                            )
                        }
                    }
                }

                if (state.records.isNotEmpty() || state.estimates.isNotEmpty() ||
                    state.durationRecords.isNotEmpty()
                ) {
                    item {
                        RecordsCard(state = state)
                    }
                }
            }
        }
    }
}

@Composable
private fun DateRangeFilterRow(
    selected: ChartDateRange,
    onSelect: (ChartDateRange) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
        ChartDateRange.entries.forEach { range ->
            FilterChip(
                selected = selected == range,
                onClick = { onSelect(range) },
                label = { Text(range.label) },
                modifier = Modifier
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("date_filter_${range.label}"),
            )
        }
    }
}

@Composable
private fun ChartCard(
    state: ExerciseProgressUiState,
    onSelection: (String) -> Unit,
    onToggleSeries: (RepRangeBucket) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    SectionCard(title = "Progression") {
        val allLines = chartLinesFor(state, colors)
        val drawn = allLines.filter { it.key !in state.hiddenSeries }
        when {
            !state.hasAnyChartData -> Text(
                text = "No chartable data yet. This exercise has no completed sessions " +
                    "with recorded weights.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("chart_no_data"),
            )

            allLines.isEmpty() -> Text(
                text = "No data in the selected period.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("chart_empty_range"),
            )

            else -> {
                // The legend is ALWAYS visible while the exercise has series data — including
                // when every series is hidden, so a hidden series can never become
                // unreachable (the chip that hid it must stay tappable).
                if (drawn.isNotEmpty()) {
                    LiftLogLineChart(
                        series = drawn,
                        dateRange = state.dateRange,
                        xAxisLabel = { LiftLogChartDates.formatAxisLabel(it.toLong()) },
                        yAxisLabel = { value ->
                            "${trimOneDecimal(value)} ${weightUnitLabel(state.weightUnit)}"
                        },
                        tooltipFor = { key, x, _ ->
                            tooltipForPoint(state.chart, key as RepRangeBucket, x.toLong(), state.weightUnit)
                        },
                        onSelection = onSelection,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = "All series are hidden — tap a legend chip to show one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        modifier = Modifier
                            .testTag("chart_empty_range")
                            .padding(vertical = LiftLogSpacing.md),
                    )
                }
                LiftLogChartLegend(
                    series = allLines,
                    hiddenKeys = state.hiddenSeries,
                    onToggle = { key -> onToggleSeries(key as RepRangeBucket) },
                    modifier = Modifier.padding(top = LiftLogSpacing.xs),
                )
            }
        }
    }
}

/** Arrow icon size matching the record text (vertically centered with it). */
private val RepRecordArrowSize = 14.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordsCard(state: ExerciseProgressUiState) {
    val colors = LocalLiftLogColors.current
    SectionCard(title = "Records & estimates") {
        Text(
            text = "All completed sessions — recalculated from your logged sets.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
        if (state.records.isNotEmpty()) {
            Text(
                text = "Best working-set weight",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = LiftLogSpacing.xs),
            )
            state.records.forEach { record ->
                Text(
                    text = "${record.bucket.label()} · ${formatWeight(record.weightKg, state.weightUnit)}" +
                        " · ${LiftLogChartDates.formatDayLabel(record.startedAt)}",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("record_${record.bucket.label()}"),
                )
            }
        }
        if (state.estimates.isNotEmpty()) {
            Text(
                text = "Estimated 1RM (Epley estimate — not an actual lift)",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = LiftLogSpacing.xs),
            )
            state.estimates.forEach { estimate ->
                Text(
                    text = "${estimate.bucket.label()} · ≈ ${formatWeight(estimate.estimateKg, state.weightUnit)}" +
                        " (from ${formatWeight(estimate.sourceWeightKg, state.weightUnit)} × ${estimate.sourceReps} reps)",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("estimate_1rm_${estimate.bucket.label()}"),
                )
            }
        }
        if (state.repRecords.isNotEmpty()) {
            Text(
                text = "Best weight per rep count",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = LiftLogSpacing.xs),
            )
            // Each record is a vertically centered Row (reps, arrow icon, weight) — a
            // "→" glyph inside a text string renders misaligned (low, like "_>") in the app
            // font, so the arrow is a real icon sized to the text instead.
            FlowRow(
                modifier = Modifier.testTag("record_per_reps"),
                horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
            ) {
                state.repRecords.forEach { record ->
                    val weight = formatWeight(record.weightKg, state.weightUnit)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
                        modifier = Modifier.semantics {
                            contentDescription = "${record.actualReps} reps: $weight"
                        },
                    ) {
                        Text(
                            text = "${record.actualReps}",
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = colors.textPrimary,
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(RepRecordArrowSize),
                        )
                        Text(
                            text = weight,
                            style = MaterialTheme.typography.bodyMedium.tabular(),
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }
        if (state.durationRecords.isNotEmpty()) {
            Text(
                text = "Longest duration",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = LiftLogSpacing.xs),
            )
            state.durationRecords.forEach { record ->
                Text(
                    text = "${record.bucket.label()} · ${record.durationSeconds} s" +
                        " · ${LiftLogChartDates.formatDayLabel(record.startedAt)}",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("duration_record_${record.bucket.label()}"),
                )
            }
        }
        if (state.durationSecondsRecords.isNotEmpty()) {
            Text(
                text = "Longest hold per duration",
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                modifier = Modifier.padding(top = LiftLogSpacing.xs),
            )
            Text(
                text = state.durationSecondsRecords.joinToString(" · ") { record ->
                    "${record.durationSeconds} s"
                },
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = colors.textPrimary,
                modifier = Modifier.testTag("duration_record_per_seconds"),
            )
        }
        HorizontalDivider(color = colors.divider)
        Text(
            text = "Estimates use 1RM ≈ weight × (1 + reps ÷ 30) on the best eligible set " +
                "per rep range; warm-up and incomplete sets never count. Duration records are " +
                "computed only from duration-channel sets — duration and repetition records " +
                "are never mixed, and no 1RM estimate is derived from durations.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary,
        )
    }
}

/**
 * Maps the aggregated chart model onto drawable series: stable bucket order → palette index
 * (deterministic across restarts for the same bucket set), Unspecified → neutral gray, and
 * y-values converted to the display unit at draw time (aggregation and record comparisons
 * stay in canonical kilograms — the unit never changes which set wins). Hidden series are
 * NOT filtered here — the caller filters what is drawn and the legend keeps every chip.
 */
@Composable
private fun chartLinesFor(
    state: ExerciseProgressUiState,
    colors: LiftLogColors,
): List<LiftLogChartSeries> = state.chart.series
    .mapIndexed { index, series ->
        val color = if (series.bucket.isUnspecified) {
            colors.textSecondary // neutral gray for Unspecified (plan §8.1)
        } else {
            colors.seriesPalette[index % colors.seriesPalette.size]
        }
        LiftLogChartSeries(
            key = series.bucket,
            label = series.bucket.label(),
            color = color,
            points = series.points.map { point ->
                LiftLogChartPoint(
                    x = point.dayStartMillis.toDouble(),
                    y = displayWeightValue(point.weightKg, state.weightUnit),
                )
            },
        )
    }

/**
 * Tooltip text for one plotted point (plan §8.1: date, weight + current unit, target range or
 * Unspecified, actual reps of the representative set, and the tied-set count when ties exist).
 * Pure so it is JVM-unit-testable; the canvas marker and the text card share it verbatim.
 */
internal fun tooltipForPoint(
    chart: ExerciseChart,
    bucket: RepRangeBucket,
    dayStartMillis: Long,
    unit: WeightUnit,
): String? {
    val series = chart.series.firstOrNull { it.bucket == bucket } ?: return null
    val point: ChartPoint = series.points.firstOrNull { it.dayStartMillis == dayStartMillis }
        ?: return null
    return buildString {
        append(LiftLogChartDates.formatDayLabel(point.dayStartMillis))
        append(" · ")
        append(formatWeight(point.weightKg, unit))
        append(" · ")
        append(bucket.label())
        append(" · ")
        append(point.actualReps?.let { "$it reps" } ?: "– reps")
        if (point.tiedSetCount > 1) {
            append(" · (+${point.tiedSetCount - 1} tied sets)")
        }
    }
}

/**
 * Maps the aggregated duration chart model onto drawable series (Task 7) — the same palette
 * rules as the weight chart: stable bucket order → palette index, Unspecified → neutral gray,
 * y = duration in seconds (seconds are canonical; no unit conversion exists for durations).
 */
@Composable
private fun durationChartLinesFor(
    state: ExerciseProgressUiState,
    colors: LiftLogColors,
): List<LiftLogChartSeries> = state.durationChart.series
    .mapIndexed { index, series ->
        val color = if (series.bucket.isUnspecified) {
            colors.textSecondary // neutral gray for Unspecified (§20.5)
        } else {
            colors.seriesPalette[index % colors.seriesPalette.size]
        }
        LiftLogChartSeries(
            key = series.bucket,
            label = series.bucket.label(),
            color = color,
            points = series.points.map { point ->
                LiftLogChartPoint(
                    x = point.dayStartMillis.toDouble(),
                    y = point.durationSeconds.toDouble(),
                )
            },
        )
    }

/**
 * Duration chart card (Task 7, ARCHITECTURE.md §20.5): mirrors the weight chart's rules per
 * channel — always-visible legend with visibility toggles surviving the all-hidden state, an
 * empty-range state, and the tap/selection text mirror (canvas markers have no semantics).
 */
@Composable
private fun DurationChartCard(
    state: ExerciseProgressUiState,
    onSelection: (String) -> Unit,
    onToggleDurationSeries: (DurationBucket) -> Unit,
) {
    val colors = LocalLiftLogColors.current
    SectionCard(title = "Duration progression (seconds)") {
        val allLines = durationChartLinesFor(state, colors)
        val drawn = allLines.filter { it.key !in state.hiddenDurationSeries }
        when {
            !state.hasAnyDurationData -> Text(
                text = "No duration data yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("duration_chart_no_data"),
            )

            allLines.isEmpty() -> Text(
                text = "No data in the selected period.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.testTag("duration_chart_empty_range"),
            )

            else -> {
                if (drawn.isNotEmpty()) {
                    LiftLogLineChart(
                        series = drawn,
                        dateRange = state.dateRange,
                        xAxisLabel = { LiftLogChartDates.formatAxisLabel(it.toLong()) },
                        yAxisLabel = { value -> "${trimOneDecimal(value)} s" },
                        tooltipFor = { key, x, _ ->
                            durationTooltipForPoint(
                                state.durationChart,
                                key as DurationBucket,
                                x.toLong(),
                            )
                        },
                        onSelection = onSelection,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("duration_chart"),
                    )
                } else {
                    Text(
                        text = "All series are hidden — tap a legend chip to show one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        modifier = Modifier
                            .testTag("duration_chart_empty_range")
                            .padding(vertical = LiftLogSpacing.md),
                    )
                }
                LiftLogChartLegend(
                    series = allLines,
                    hiddenKeys = state.hiddenDurationSeries,
                    onToggle = { key -> onToggleDurationSeries(key as DurationBucket) },
                    modifier = Modifier.padding(top = LiftLogSpacing.xs),
                )
            }
        }
    }
}

/**
 * Tooltip text for one plotted DURATION point (ARCHITECTURE.md §20.5 tooltip mirror): date,
 * duration, target bucket or Unspecified, and the tied-set count. Pure so it is
 * JVM-unit-testable, like [tooltipForPoint].
 */
internal fun durationTooltipForPoint(
    chart: DurationChart,
    bucket: DurationBucket,
    dayStartMillis: Long,
): String? {
    val series = chart.series.firstOrNull { it.bucket == bucket } ?: return null
    val point: DurationChartPoint =
        series.points.firstOrNull { it.dayStartMillis == dayStartMillis } ?: return null
    return buildString {
        append(LiftLogChartDates.formatDayLabel(point.dayStartMillis))
        append(" · ")
        append("${point.durationSeconds} s")
        append(" · ")
        append(bucket.label())
        if (point.tiedSetCount > 1) {
            append(" · (+${point.tiedSetCount - 1} tied sets)")
        }
    }
}

/**
 * Honest note on what the plotted value means for the exercise's load handling/convention
 * (§8.1). Task 7: keyed on the AUTHORITATIVE `loadMode`, never on the deprecated legacy
 * `exerciseType` classification.
 */
internal fun plottedValueNote(exercise: Exercise): String = when {
    exercise.loadMode == LoadMode.BODYWEIGHT_PLUS_LOAD ->
        "Plotted value = the ADDED external load you logged (bodyweight is not added)."
    exercise.weightConvention == WeightConvention.PER_ITEM ->
        "Plotted value = weight per item (one dumbbell), as logged."
    exercise.weightConvention == WeightConvention.COMBINED_TOTAL ->
        "Plotted value = total load (combined), as logged."
    else -> "Plotted value = recorded weight, as logged."
}

/** Date labels for chart axes and record lines (device locale, minSdk-24-safe APIs).
 *  Formatters are created per call — a statically cached SimpleDateFormat would capture the
 *  device locale at class-load time (lint ConstantLocale) and go stale after a locale change. */
internal object LiftLogChartDates {

    fun formatAxisLabel(epochMillis: Long): String {
        val calendar = java.util.Calendar.getInstance()
        calendar.timeInMillis = epochMillis
        val currentYear = calendar.get(java.util.Calendar.YEAR)
        return if (calendar.get(java.util.Calendar.YEAR) == currentYear) {
            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(epochMillis))
        } else {
            // "Mar 25" without the year is ambiguous across years — keep the year then.
            SimpleDateFormat("MMM d, yy", Locale.getDefault()).format(Date(epochMillis))
        }
    }

    fun formatDayLabel(epochMillis: Long): String =
        SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMillis))
}

/** One-decimal trim for axis values: "85" not "85.0". */
private fun trimOneDecimal(value: Double): String {
    val rounded = Math.round(value * 10) / 10.0
    return if (rounded % 1.0 == 0.0) rounded.toLong().toString() else rounded.toString()
}
