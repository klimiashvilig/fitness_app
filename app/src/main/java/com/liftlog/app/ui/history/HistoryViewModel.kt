package com.liftlog.app.ui.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.CompletedSessionSummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * History list state (Task 5, plan §5.4/§9.1): completed sessions only, newest completion
 * first, as lightweight summary rows — the full set tree is loaded only by the detail screen.
 */
data class HistoryUiState(
    val isLoading: Boolean = true,
    val sessions: List<CompletedSessionSummary> = emptyList(),
    /** Load failure (including the RecoveryRequired database state, ARCHITECTURE.md §9.2). */
    val errorMessage: String? = null,
)

/**
 * History ViewModel: collects the reactive completed-session summary query, so the list
 * updates itself after finishing, editing, or deleting a workout — no manual refresh needed
 * when returning from the detail screen.
 */
class HistoryViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionRepository = (application as LiftLogApp).container.sessionRepository

    private val _state = MutableStateFlow(HistoryUiState())
    val state: StateFlow<HistoryUiState> = _state.asStateFlow()

    private var collectionJob: Job? = null

    init {
        observe()
    }

    /** Restarts the reactive query after a load failure (recoverable error state). */
    fun retry() {
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        observe()
    }

    private fun observe() {
        collectionJob?.cancel()
        collectionJob = viewModelScope.launch {
            try {
                sessionRepository.observeCompletedHistory().collect { sessions ->
                    _state.update {
                        it.copy(isLoading = false, sessions = sessions, errorMessage = null)
                    }
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Could not load history")
                }
            }
        }
    }
}