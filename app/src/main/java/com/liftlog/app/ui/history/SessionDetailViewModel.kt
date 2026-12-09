package com.liftlog.app.ui.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One exercise block of the historical detail: the session row, its library exercise, its sets. */
data class SessionExerciseDetail(
    val sessionExercise: SessionExercise,
    /** Null only if the library row vanished (the RESTRICT FK makes this unreachable in practice). */
    val exercise: Exercise?,
    val sets: List<SetEntry>,
)

/** Read-only historical detail state (Task 5, plan §9.1: every persisted value, nothing invented). */
data class SessionDetailUiState(
    val isLoading: Boolean = true,
    val session: WorkoutSession? = null,
    val exercises: List<SessionExerciseDetail> = emptyList(),
    /** The session no longer exists (deleted elsewhere) — shown instead of crashing. */
    val isMissing: Boolean = false,
    val errorMessage: String? = null,
    val isDeleting: Boolean = false,
    /** Set once the deletion succeeded; the screen pops back to History on it. */
    val deleted: Boolean = false,
    /** kg/lb display preference (Task 6, KI-8): converts set weights for display only. */
    val weightUnit: WeightUnit = WeightUnit.KG,
)

/**
 * Historical detail ViewModel (Task 5): loads one completed session with its exercises and
 * sets straight from the encrypted database — a plain read, so the screen survives process
 * death and always shows persisted truth (ARCHITECTURE.md §7.3).
 *
 * Deletion goes through the established FK/cascade contract: deleting the session removes
 * only its owned session-exercise rows and their sets; the source routine, other sessions,
 * and the exercise library are untouched. Deleting an already-missing session is a safe
 * no-op at the repository boundary.
 */
class SessionDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionRepository = (application as LiftLogApp).container.sessionRepository
    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository
    private val settingsRepository = (application as LiftLogApp).container.settingsRepository

    private val _state = MutableStateFlow(SessionDetailUiState())
    val state: StateFlow<SessionDetailUiState> = _state.asStateFlow()

    init {
        // Task 6 (KI-8): display-only unit preference — stored kilograms are never rewritten.
        viewModelScope.launch {
            settingsRepository.weightUnit.collect { unit ->
                _state.update { it.copy(weightUnit = unit) }
            }
        }
    }

    fun load(sessionId: String) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val session = sessionRepository.getSession(sessionId)
                if (session == null) {
                    _state.update { it.copy(isLoading = false, isMissing = true, session = null) }
                    return@launch
                }
                val exercisesById = exerciseRepository
                    .getExercises(includeArchived = true)
                    .associateBy { it.exerciseId }
                val blocks = sessionRepository.getSessionExercises(sessionId)
                    .sortedBy { it.exerciseOrder }
                    .map { sessionExercise ->
                        SessionExerciseDetail(
                            sessionExercise = sessionExercise,
                            exercise = exercisesById[sessionExercise.exerciseId],
                            sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
                                .sortedBy { it.setNumber },
                        )
                    }
                _state.update {
                    it.copy(
                        isLoading = false,
                        isMissing = false,
                        session = session,
                        exercises = blocks,
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Could not load the workout")
                }
            }
        }
    }

    /** Deletes the session and its owned descendants; the screen pops back on success. */
    fun delete(sessionId: String) {
        val snapshot = _state.value
        if (snapshot.isDeleting) return
        viewModelScope.launch {
            _state.update { it.copy(isDeleting = true) }
            try {
                sessionRepository.deleteSession(sessionId)
                _state.update { it.copy(isDeleting = false, deleted = true) }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isDeleting = false,
                        errorMessage = error.message ?: "Could not delete the workout",
                    )
                }
            }
        }
    }
}