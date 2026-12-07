package com.liftlog.app.ui.progress

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.analytics.BodyweightAnalytics
import com.liftlog.app.domain.model.BodyweightMeasurement
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Progress screen state (Task 5): the bodyweight section is real persisted data — the
 * measurement list plus the latest/previous summary. Exercise progression charts remain a
 * badged demo until Task 6 (plan §24) and are deliberately not part of this state.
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
)

/**
 * Bodyweight CRUD + summary ViewModel. The list and the summary are collected from reactive
 * repository queries, so adding, editing, or deleting — including the newest record —
 * recalculates latest/previous/difference from persisted data automatically.
 *
 * The app is kg-only in Task 5 (plan KI-8 deferred): values are stored and displayed in
 * canonical kilograms; no preference or conversion exists here.
 */
class ProgressViewModel(application: Application) : AndroidViewModel(application) {

    private val bodyweightRepository = (application as LiftLogApp).container.bodyweightRepository

    private val _state = MutableStateFlow(ProgressUiState())
    val state: StateFlow<ProgressUiState> = _state.asStateFlow()

    private var collectionJobs: List<Job> = emptyList()

    init {
        observe()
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