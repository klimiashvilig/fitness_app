package com.liftlog.app.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.analytics.BodyweightAnalytics
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.CompletedSessionSummary
import com.liftlog.app.domain.model.WeightUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Home overview state (Task 5, plan §5.1 — limited to the two summaries): the most recent
 * completed workout and the latest bodyweight with its previous-measurement difference.
 * Weekly activity, personal records, and chart previews are later tasks and deliberately
 * not part of this state.
 */
data class HomeUiState(
    val isLoading: Boolean = true,
    /** Newest completed session summary; null when nothing is completed yet. */
    val latestSession: CompletedSessionSummary? = null,
    /** Null while there are no bodyweight measurements (empty state). */
    val latestAndPrevious: Pair<BodyweightMeasurement, BodyweightMeasurement?>? = null,
    val bodyweightDifferenceKg: Double? = null,
    val errorMessage: String? = null,
    /** kg/lb display preference (Task 6, KI-8): converts the bodyweight summary for display only. */
    val weightUnit: WeightUnit = WeightUnit.KG,
)

/**
 * Home ViewModel: two reactive database-backed queries (newest completed session; newest two
 * bodyweight measurements). Both update automatically when the underlying data changes, so
 * the summaries are never stale after a workout or measurement change elsewhere.
 */
class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionRepository = (application as LiftLogApp).container.sessionRepository
    private val bodyweightRepository = (application as LiftLogApp).container.bodyweightRepository
    private val settingsRepository = (application as LiftLogApp).container.settingsRepository

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private var collectionJobs: List<Job> = emptyList()

    init {
        observe()
        // Task 6 (KI-8): display-only unit preference — stored kilograms are never rewritten.
        viewModelScope.launch {
            settingsRepository.weightUnit.collect { unit ->
                _state.update { it.copy(weightUnit = unit) }
            }
        }
    }

    /** Restarts both queries after a load failure (recoverable error state). */
    fun retry() {
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        observe()
    }

    private fun observe() {
        collectionJobs.forEach { it.cancel() }
        collectionJobs = listOf(
            viewModelScope.launch {
                try {
                    sessionRepository.observeLatestCompletedHistory().collect { session ->
                        _state.update {
                            it.copy(isLoading = false, latestSession = session, errorMessage = null)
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
                                bodyweightDifferenceKg = latestAndPrevious?.let { (latest, previous) ->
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
                errorMessage = error.message ?: "Could not load the overview",
            )
        }
    }
}