package com.liftlog.app.ui.progress

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.analytics.BodyweightAnalytics
import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.domain.analytics.DateRangeFilter
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.WeightUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.TimeZone

/**
 * Progress screen state (Task 6): the bodyweight section is real persisted data — the
 * measurement list, the latest/previous summary, and the chart's filtered window with its
 * period change. Exercise progression lives on its own destination
 * ([ExerciseProgressViewModel]); this state only carries the picker's candidate list
 * (exercises with completed-session history) and the last viewed exercise for re-opening.
 */
data class ProgressUiState(
    val isLoading: Boolean = true,
    /** Newest first by measured_at (deterministic tie-break), as stored. */
    val measurements: List<BodyweightMeasurement> = emptyList(),
    /** Null while there are no measurements at all (empty state). */
    val latestAndPrevious: Pair<BodyweightMeasurement, BodyweightMeasurement?>? = null,
    /** latest − previous; null with fewer than two measurements (never a fake zero). */
    val differenceKg: Double? = null,
    val errorMessage: String? = null,
    /** One-shot snackbar text; consumed via [consumeMessage]. */
    val message: String? = null,
    val isSaving: Boolean = false,
    /** kg/lb display preference (Task 6, KI-8): display/input conversion only. */
    val weightUnit: WeightUnit = WeightUnit.KG,
    /** Exercises with at least one completed session (incl. archived/custom), for the picker. */
    val trainedExercises: List<Exercise> = emptyList(),
    /** Last exercise opened in the progression screen (re-open affordance). */
    val lastViewedExerciseId: String? = null,
    val lastViewedExerciseName: String? = null,
    /** Bodyweight chart time filter (independent of any exercise chart's filter). */
    val bodyweightRange: ChartDateRange = ChartDateRange.ALL,
    /** Measurements within [bodyweightRange] — the period-change window (the chart itself
     *  windows its points around the newest data). */
    val filteredMeasurements: List<BodyweightMeasurement> = emptyList(),
    /** last − first within the filtered window; null below two points (honest empty state). */
    val periodChangeKg: Double? = null,
)

/**
 * Progress screen ViewModel. The bodyweight list and the latest/previous summary are collected
 * from reactive repository queries, so adding, editing, or deleting — including the newest
 * record — recalculates latest/previous/difference from persisted data automatically.
 *
 * Task 6 additions: the kg/lb display preference (conversion happens at the UI boundary only —
 * stored values stay canonical kilograms), the exercise picker's candidate list, and the
 * bodyweight chart's time-filtered window with its period change. The latest/previous summary
 * stays based on the FULL chronological dataset — the chart filter never alters it.
 */
class ProgressViewModel(application: Application) : AndroidViewModel(application) {

    private val bodyweightRepository = (application as LiftLogApp).container.bodyweightRepository
    private val analyticsRepository = (application as LiftLogApp).container.analyticsRepository
    private val settingsRepository = (application as LiftLogApp).container.settingsRepository

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    private var collectionJobs: List<Job> = emptyList()

    /**
     * Single reference instant for the bodyweight chart window, captured per filter change /
     * recalculation so boundaries never drift mid-aggregation.
     */
    private var bodyweightReference = System.currentTimeMillis()

    init {
        observe()
        viewModelScope.launch {
            settingsRepository.weightUnit.collect { unit ->
                _state.update { it.copy(weightUnit = unit) }
            }
        }
        refreshTrainedExercises()
    }

    /** Reloads the exercise-progression picker's candidates (exercises with completed history). */
    fun refreshTrainedExercises() {
        viewModelScope.launch {
            try {
                val trained = analyticsRepository.getTrainedExercises()
                _state.update { it.copy(trainedExercises = trained) }
            } catch (_: Exception) {
                // The picker shows its own empty state; a failed refresh is not fatal here.
            }
        }
    }

    /** Remembers the exercise whose progression screen was opened (re-open affordance). */
    fun markExerciseViewed(exerciseId: String, exerciseName: String) {
        _state.update {
            it.copy(lastViewedExerciseId = exerciseId, lastViewedExerciseName = exerciseName)
        }
    }

    /** Switches the bodyweight chart's time filter (capturing a fresh reference instant). */
    fun setBodyweightRange(range: ChartDateRange) {
        if (_state.value.bodyweightRange == range) return
        bodyweightReference = System.currentTimeMillis()
        _state.update { it.copy(bodyweightRange = range) }
        recomputeFilteredWindow()
    }

    /**
     * Writes the app-wide kg/lb weight-unit preference — the SAME setting Settings uses (no
     * per-entry unit exists). Every weight field in the app re-renders from canonical kilograms.
     */
    fun setWeightUnit(value: WeightUnit) {
        viewModelScope.launch { settingsRepository.setWeightUnit(value) }
    }

    /** Restarts the reactive queries after a load failure (recoverable error state). */
    fun retry() {
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        observe()
    }

    private fun observe() {
        collectionJobs.forEach { it.cancel() }
        collectionJobs = listOf(
            viewModelScope.launch {
                try {
                    bodyweightRepository.observeMeasurements().collect { measurements ->
                        _state.update {
                            it.copy(isLoading = false, measurements = measurements, errorMessage = null)
                        }
                        recomputeFilteredWindow()
                    }
                } catch (error: Exception) {
                    loadFailed(error)
                }
            },
            viewModelScope.launch {
                try {
                    bodyweightRepository.observeLatestAndPrevious().collect { latestAndPrevious ->
                        _state.update {
                            it.copy(
                                isLoading = false,
                                latestAndPrevious = latestAndPrevious,
                                differenceKg = latestAndPrevious?.let { (latest, previous) ->
                                    BodyweightAnalytics.differenceKg(latest, previous)
                                },
                                errorMessage = null,
                            )
                        }
                    }
                } catch (error: Exception) {
                    loadFailed(error)
                }
            },
        )
    }

    private fun loadFailed(error: Exception) {
        _state.update {
            it.copy(
                isLoading = false,
                errorMessage = error.message ?: "Could not load bodyweight data",
            )
        }
    }

    /**
     * Recomputes the period-change window from the FULL measurement list (the bodyweight
     * table is small and manually entered — the pure calendar-boundary filter runs client side;
     * the potentially large set history is filtered in SQL instead). The chart plots ALL
     * measurements and windows them itself; this filtered window only drives the period change.
     * The latest/previous summary is derived from the full list independently of this window.
     */
    private fun recomputeFilteredWindow() {
        val snapshot = _state.value
        val filtered = DateRangeFilter.filter(
            snapshot.measurements,
            snapshot.bodyweightRange,
            bodyweightReference,
            TimeZone.getDefault(),
        ) { it.measuredAt }
        _state.update {
            it.copy(
                filteredMeasurements = filtered,
                periodChangeKg = BodyweightAnalytics.periodChangeKg(filtered),
            )
        }
    }

    /** Adds or updates a measurement (blank id = add); the reactive queries refresh the UI. */
    fun saveMeasurement(measurement: BodyweightMeasurement) {
        if (_state.value.isSaving) return
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, message = null) }
            try {
                bodyweightRepository.saveMeasurement(measurement)
                _state.update { it.copy(isSaving = false, message = "Measurement saved") }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isSaving = false,
                        message = error.message ?: "Could not save the measurement",
                    )
                }
            }
        }
    }

    /** Deletes one measurement; the summary recalculates from what remains. */
    fun deleteMeasurement(measurementId: String) {
        viewModelScope.launch {
            try {
                bodyweightRepository.deleteMeasurement(measurementId)
                _state.update { it.copy(message = "Measurement deleted") }
            } catch (error: Exception) {
                _state.update {
                    it.copy(message = error.message ?: "Could not delete the measurement")
                }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}