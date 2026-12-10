package com.liftlog.app.ui.progress

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.analytics.BucketRecord
import com.liftlog.app.domain.analytics.ChartAggregator
import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.domain.analytics.ChartSetRow
import com.liftlog.app.domain.analytics.DurationBucket
import com.liftlog.app.domain.analytics.DurationBucketRecord
import com.liftlog.app.domain.analytics.DurationChart
import com.liftlog.app.domain.analytics.DurationChartAggregator
import com.liftlog.app.domain.analytics.DurationRecordsAnalyzer
import com.liftlog.app.domain.analytics.DurationSecondsRecord
import com.liftlog.app.domain.analytics.DurationSetRow
import com.liftlog.app.domain.analytics.EstimatedOneRepMax
import com.liftlog.app.domain.analytics.ExerciseChart
import com.liftlog.app.domain.analytics.RecordsAnalyzer
import com.liftlog.app.domain.analytics.RepCountRecord
import com.liftlog.app.domain.analytics.RepRangeBucket
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.WeightUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.TimeZone

/**
 * Exercise-progression state (Task 6, plan §5.3/§8.1). One exercise, one date-range filter,
 * and the aggregated chart + on-demand records for it.
 *
 * [chart] is aggregated from eligible rows with a **single reference instant** per
 * recalculation ([referenceMillis]), so chart boundaries never drift mid-aggregation.
 * [records]/[repRecords]/[estimates] are recalculated on demand over ALL completed sessions —
 * a personal record is all-time truth, and source set rows remain authoritative
 * (ARCHITECTURE.md §8.2). [hiddenSeries] drives the legend's series-visibility toggles.
 */
data class ExerciseProgressUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    /** The selected exercise (archived exercises resolve too — history is never lost). */
    val exercise: Exercise? = null,
    val dateRange: ChartDateRange = ChartDateRange.ALL,
    /** The single reference instant for the current aggregation/filter recalculation. */
    val referenceMillis: Long = 0L,
    val chart: ExerciseChart = ExerciseChart(emptyList()),
    /** True when the exercise has ANY eligible historical row (before the time filter). */
    val hasAnyChartData: Boolean = false,
    /** All-time personal records (recalculated on demand; never persisted). */
    val records: List<BucketRecord> = emptyList(),
    val repRecords: List<RepCountRecord> = emptyList(),
    val estimates: List<EstimatedOneRepMax> = emptyList(),
    /** Series hidden via legend taps (keys are [RepRangeBucket]s). */
    val hiddenSeries: Set<RepRangeBucket> = emptySet(),
    // ---- Task 7 duration channel (plan §8.4/§9.2, ARCHITECTURE.md §20.5) ----
    // Duration analytics are a SEPARATE per-channel view routed by the stored channel; they
    // never mix with the weight chart, records, or 1RM estimates above.
    /** Duration chart for the current date filter; empty when the exercise has no duration rows. */
    val durationChart: DurationChart = DurationChart(emptyList()),
    /** True when the exercise has ANY eligible duration row (before the time filter). */
    val hasAnyDurationData: Boolean = false,
    /** All-time longest duration per duration bucket / per actual-duration variant. */
    val durationRecords: List<DurationBucketRecord> = emptyList(),
    val durationSecondsRecords: List<DurationSecondsRecord> = emptyList(),
    /** Duration series hidden via legend taps (keys are [DurationBucket]s). */
    val hiddenDurationSeries: Set<DurationBucket> = emptySet(),
    /** kg/lb display preference (Task 6, KI-8) — display conversion only. */
    val weightUnit: WeightUnit = WeightUnit.KG,
)

/**
 * Exercise-progression ViewModel (Task 6): loads the selected exercise's eligible rows through
 * the read-only analytics boundary, aggregates them with the pure [ChartAggregator], and
 * recalculates records/estimates with [RecordsAnalyzer] on demand. The database is never
 * written here — source set rows stay authoritative.
 */
class ExerciseProgressViewModel(application: Application) : AndroidViewModel(application) {

    private val analyticsRepository = (application as LiftLogApp).container.analyticsRepository
    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository
    private val settingsRepository = (application as LiftLogApp).container.settingsRepository

    private val _state = MutableStateFlow(ExerciseProgressUiState())
    val state: StateFlow<ExerciseProgressUiState> = _state.asStateFlow()

    /** Eligible rows across ALL time for the current exercise (records source + refetch base). */
    private var allRows: List<ChartSetRow> = emptyList()

    /** Eligible DURATION rows across ALL time (Task 7) — separate channel projection. */
    private var allDurationRows: List<DurationSetRow> = emptyList()
    private var exerciseId: String? = null

    private val timeZone: TimeZone get() = TimeZone.getDefault()

    init {
        viewModelScope.launch {
            settingsRepository.weightUnit.collect { unit ->
                _state.update { it.copy(weightUnit = unit) }
            }
        }
    }

    /** Loads (or reloads) one exercise's progression. Archived/custom exercises resolve too. */
    fun load(id: String) {
        exerciseId = id
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val exercise = exerciseRepository.getExercise(id)
                allRows = analyticsRepository.getChartRows(id, null)
                // Task 7: the DURATION channel is a separate query/route — never mixed with
                // the weight rows above (ARCHITECTURE.md §20.5).
                allDurationRows = analyticsRepository.getDurationChartRows(id, null)
                val records = RecordsAnalyzer.bestPerBucket(allRows)
                val repRecords = RecordsAnalyzer.bestPerRepCount(allRows)
                val estimates = RecordsAnalyzer.estimatedOneRepMaxPerBucket(allRows)
                // Duration records: longest per bucket / per actual-duration variant. NO Epley
                // estimate for duration rows — 1RM is repetition-based (§8.2/§20.5).
                val durationRecords = DurationRecordsAnalyzer.bestPerBucket(allDurationRows)
                val durationSecondsRecords =
                    DurationRecordsAnalyzer.bestPerDurationSeconds(allDurationRows)
                val reference = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        isLoading = false,
                        exercise = exercise,
                        hasAnyChartData = allRows.isNotEmpty(),
                        records = records,
                        repRecords = repRecords,
                        estimates = estimates,
                        hasAnyDurationData = allDurationRows.isNotEmpty(),
                        durationRecords = durationRecords,
                        durationSecondsRecords = durationSecondsRecords,
                        referenceMillis = reference,
                        hiddenSeries = emptySet(),
                        hiddenDurationSeries = emptySet(),
                    )
                }
                applyRange(_state.value.dateRange, reference)
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Could not load the progression")
                }
            }
        }
    }

    /**
     * Switches the time filter. The window boundary is computed from ONE captured reference
     * instant (calendar-based, never fixed-day approximations) and applied in SQL; the pure
     * aggregator then groups the returned rows. Records stay all-time.
     */
    fun setDateRange(range: ChartDateRange) {
        if (_state.value.dateRange == range) return
        val reference = System.currentTimeMillis()
        _state.update { it.copy(dateRange = range, referenceMillis = reference) }
        viewModelScope.launch { applyRange(range, reference) }
    }

    private suspend fun applyRange(range: ChartDateRange, reference: Long) {
        val id = exerciseId ?: return
        try {
            val from = com.liftlog.app.domain.analytics.DateRangeFilter
                .windowStartMillis(range, reference, timeZone)
            val rows = analyticsRepository.getChartRows(id, from)
            val chart = ChartAggregator.aggregate(rows, timeZone)
            // Task 7: the duration channel uses the SAME date filter and reference instant —
            // its own aggregation over its own rows, never mixed with the weight chart.
            val durationRows = analyticsRepository.getDurationChartRows(id, from)
            val durationChart = DurationChartAggregator.aggregate(durationRows, timeZone)
            _state.update { it.copy(chart = chart, durationChart = durationChart, errorMessage = null) }
        } catch (error: Exception) {
            _state.update {
                it.copy(errorMessage = error.message ?: "Could not load the chart data")
            }
        }
    }

    /** Legend tap: hides or shows one series (the screen filters the drawn series list). */
    fun toggleSeries(bucket: RepRangeBucket) {
        _state.update { current ->
            val hidden = current.hiddenSeries.toMutableSet()
            if (!hidden.remove(bucket)) hidden.add(bucket)
            current.copy(hiddenSeries = hidden)
        }
    }

    /** Legend tap for one duration series (Task 7) — independent of the weight legend state. */
    fun toggleDurationSeries(bucket: DurationBucket) {
        _state.update { current ->
            val hidden = current.hiddenDurationSeries.toMutableSet()
            if (!hidden.remove(bucket)) hidden.add(bucket)
            current.copy(hiddenDurationSeries = hidden)
        }
    }

    fun retry() {
        val id = exerciseId ?: return
        load(id)
    }
}
