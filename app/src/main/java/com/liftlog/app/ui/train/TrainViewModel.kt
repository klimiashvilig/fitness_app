package com.liftlog.app.ui.train

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One row of the routine list: identity + display summary (plan §5.2/§6.3). */
data class RoutineSummary(
    val routineId: String,
    val name: String,
    val exerciseCount: Int,
    val updatedAt: Long,
)

data class TrainUiState(
    val isLoading: Boolean = true,
    val routines: List<RoutineSummary> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Train-screen ViewModel (MVVM, ARCHITECTURE.md §4.1): the saved-routine list backed by
 * [com.liftlog.app.data.repo.RoutineRepository]. Starting workouts from a routine is
 * Task 4; this list only manages/opens routines (plan §5.2).
 */
class TrainViewModel(application: Application) : AndroidViewModel(application) {

    private val routineRepository = (application as LiftLogApp).container.routineRepository

    private val _state = MutableStateFlow(TrainUiState())
    val state: StateFlow<TrainUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /** Reloads the routine list (called on init and every time the screen is entered). */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val routines = routineRepository.getRoutines()
                val summaries = routines.map { routine ->
                    RoutineSummary(
                        routineId = routine.routineId,
                        name = routine.name,
                        exerciseCount = routineRepository.getRoutineExercises(routine.routineId).size,
                        updatedAt = routine.updatedAt,
                    )
                }
                _state.update { it.copy(isLoading = false, routines = summaries) }
            } catch (error: Exception) {
                // Includes DatabaseUnusableException (RecoveryRequired) — surfaced, never
                // crashed on; full recovery UI is Task 7 (ARCHITECTURE.md §9.2).
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }
}