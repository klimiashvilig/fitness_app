package com.liftlog.app.ui.train

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.data.repo.ActiveSessionConflictException
import com.liftlog.app.data.repo.SessionRepository
import com.liftlog.app.domain.model.WorkoutSession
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

/** An unfinished session offered for resume (plan §5.2/§7.1, ARCHITECTURE.md §7.2). */
data class UnfinishedSessionSummary(
    val sessionId: String,
    val name: String,
    val startedAt: Long,
)

/** A completed session usable as the source of a "start based on a previous session" workout. */
data class PreviousSessionSummary(
    val sessionId: String,
    val name: String,
    val completedAt: Long,
    val exerciseCount: Int,
)

data class TrainUiState(
    val isLoading: Boolean = true,
    val routines: List<RoutineSummary> = emptyList(),
    val errorMessage: String? = null,
    /** null when no workout is in progress — the Train tab shows no resume action then. */
    val unfinished: UnfinishedSessionSummary? = null,
    val previousSessions: List<PreviousSessionSummary> = emptyList(),
    /** One-shot snackbar text; consumed by the screen via [consumeMessage]. */
    val message: String? = null,
    /** One-shot: open the active workout for this session. */
    val openWorkoutId: String? = null,
    /** Non-null when a start was refused because a workout is already in progress (dialog). */
    val blockedStart: UnfinishedSessionSummary? = null,
    /**
     * True while a start request is in flight: the start actions are disabled so a double tap
     * cannot fire two requests (the repository transaction is the real enforcement — this is
     * only the accidental-double-tap guard, corrective review Finding C).
     */
    val isStarting: Boolean = false,
)

/** How many completed sessions the previous-session picker offers. */
private const val PREVIOUS_SESSION_LIMIT = 10

/**
 * Train-screen ViewModel (MVVM, ARCHITECTURE.md §4.1): the saved-routine list plus the four
 * workout entry paths of plan §5.2/§7.1 — from a routine, empty, from a previous session, and
 * resume of an unfinished session.
 *
 * Active-session policy: LiftLog keeps **one** in-progress session. Starting anything while one
 * exists is refused with an explicit resume/finish prompt — it never silently creates a second
 * active session and never deletes or abandons the existing one (Task 4 decision). The policy is
 * enforced transactionally by the repository (every start path checks-and-inserts in one
 * serialized transaction); the UI's pre-check and [TrainUiState.isStarting] guard are
 * convenience only, so a lost start race still lands on the same prompt.
 */
class TrainViewModel(application: Application) : AndroidViewModel(application) {

    private val routineRepository = (application as LiftLogApp).container.routineRepository
    private val sessionRepository: SessionRepository =
        (application as LiftLogApp).container.sessionRepository

    private val _state = MutableStateFlow(TrainUiState())
    val state: StateFlow<TrainUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /** Reloads the routine list, the unfinished session, and recent completed sessions. */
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
                val unfinished = sessionRepository.getInProgressSession()
                val previous = sessionRepository.getRecentCompletedSessions(PREVIOUS_SESSION_LIMIT)
                    .map { session ->
                        PreviousSessionSummary(
                            sessionId = session.sessionId,
                            name = session.sessionName,
                            completedAt = requireNotNull(session.completedAt),
                            exerciseCount = sessionRepository
                                .getSessionExercises(session.sessionId).size,
                        )
                    }
                _state.update {
                    it.copy(
                        isLoading = false,
                        routines = summaries,
                        unfinished = unfinished?.let { session ->
                            UnfinishedSessionSummary(
                                sessionId = session.sessionId,
                                name = session.sessionName,
                                startedAt = session.startedAt,
                            )
                        },
                        previousSessions = previous,
                    )
                }
            } catch (error: Exception) {
                // Includes DatabaseUnusableException (RecoveryRequired) — surfaced, never
                // crashed on; full recovery UI is Task 7 (ARCHITECTURE.md §9.2).
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }

    /** Starts an empty workout under [sessionName]; a blank name falls back to the default. */
    fun startEmptyWorkout(sessionName: String) = startNewSession { sessionId ->
        sessionRepository.startEmptyWorkout(sessionName.trim().ifBlank { EMPTY_WORKOUT_NAME }, sessionId)
    }

    /** Starts a workout from a saved routine; the routine is only read (plan §7.1). */
    fun startFromRoutine(routineId: String) = startNewSession { sessionId ->
        sessionRepository.startWorkoutFromRoutine(routineId, sessionId)
    }

    /**
     * Starts an independent workout based on a previous session: the source's exercise order and
     * set structure carry over as editable suggestions, never its completion state, and the
     * source session is left untouched (ARCHITECTURE.md §7.2).
     */
    fun startFromPreviousSession(sourceSessionId: String) = startNewSession { sessionId ->
        sessionRepository.startWorkoutFromPreviousSession(sourceSessionId, sessionId)
    }

    /** Opens the unfinished session (resume — no new session is created). */
    fun resumeUnfinished() {
        val unfinished = _state.value.unfinished ?: return
        _state.update { it.copy(openWorkoutId = unfinished.sessionId, blockedStart = null) }
    }

    /**
     * Discards the unfinished workout from the resume card: the session is deleted (its
     * exercises and sets CASCADE) and the card disappears on the following refresh — that is
     * the confirmation. Failures surface through the same one-shot message channel errors
     * use elsewhere on this screen.
     */
    fun discardUnfinished() {
        val unfinished = _state.value.unfinished ?: return
        viewModelScope.launch {
            try {
                sessionRepository.deleteSession(unfinished.sessionId)
                refresh()
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "Could not discard the workout") }
            }
        }
    }

    fun dismissBlockedStart() {
        _state.update { it.copy(blockedStart = null) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun consumeNavigation() {
        _state.update { it.copy(openWorkoutId = null) }
    }

    private fun startNewSession(block: suspend (startedAt: Long) -> WorkoutSession) {
        // Synchronous in-flight guard: a second tap before this request finishes is ignored, so
        // a double tap cannot queue two starts. The repository's transactional
        // unfinished-session check is the real enforcement (corrective review Finding C).
        if (_state.value.isStarting) return
        _state.update { it.copy(isStarting = true) }
        viewModelScope.launch {
            try {
                val unfinished = sessionRepository.getInProgressSession()
                if (unfinished != null) {
                    // Least destructive behavior: point at the existing workout instead of creating
                    // a second active session or discarding the first one's data.
                    _state.update {
                        it.copy(
                            blockedStart = UnfinishedSessionSummary(
                                sessionId = unfinished.sessionId,
                                name = unfinished.sessionName,
                                startedAt = unfinished.startedAt,
                            ),
                        )
                    }
                    return@launch
                }
                _state.update { it.copy(message = null) }
                val session = block(System.currentTimeMillis())
                _state.update { it.copy(openWorkoutId = session.sessionId) }
            } catch (conflict: ActiveSessionConflictException) {
                // Lost a start race — another path won the transaction and created (or already
                // had) the active session. Surface the same resume/finish prompt for the winning
                // session; never create a second active workout.
                val winner = conflict.unfinishedSession
                _state.update {
                    it.copy(
                        blockedStart = UnfinishedSessionSummary(
                            sessionId = winner.sessionId,
                            name = winner.sessionName,
                            startedAt = winner.startedAt,
                        ),
                    )
                }
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "Could not start the workout") }
            } finally {
                _state.update { it.copy(isStarting = false) }
            }
        }
    }

    private companion object {
        const val EMPTY_WORKOUT_NAME = "Empty workout"
    }
}