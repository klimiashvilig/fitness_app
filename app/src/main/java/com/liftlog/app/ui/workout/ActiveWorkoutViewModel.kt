package com.liftlog.app.ui.workout

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.data.repo.SessionRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.PreviousPerformance
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WorkoutSummary
import com.liftlog.app.ui.components.allowsWeightInput
import com.liftlog.app.ui.components.isTimedExercise
import com.liftlog.app.ui.components.showsRepsInput
import com.liftlog.app.ui.components.weightInputLabel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One set row as edited on screen (plan §7.2: every set is an independent record).
 *
 * The **database row is the source of truth** (ARCHITECTURE.md §7.3): the `*Text` fields are
 * transient view buffers for fast numeric entry. A buffer is written through only when it parses
 * to a valid value or is deliberately empty, so a partially typed or malformed value never
 * replaces the last valid stored value (Task 4 §5.6).
 */
data class WorkoutSetUi(
    val setId: String,
    val setNumber: Int,
    val weightText: String,
    val repsText: String,
    val targetMinText: String,
    val targetMaxText: String,
    val rirText: String,
    /** Committed values — what the database currently holds. */
    val weightKg: Double?,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val rir: Int?,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val allowsWeight: Boolean,
    val showsReps: Boolean,
    /** Explicit load label so the dumbbell convention is never ambiguous (plan §6.2). */
    val weightLabel: String,
    /** Non-null while a text buffer holds a value that cannot be persisted. */
    val inputError: String?,
)

/** One exercise block inside the active workout. */
data class WorkoutExerciseUi(
    val sessionExerciseId: String,
    val exerciseId: String,
    val name: String,
    val isArchived: Boolean,
    val notesText: String,
    val sets: List<WorkoutSetUi>,
    /** Most recent completed performance of this exercise, excluding this session (plan §7.3). */
    val previous: PreviousPerformance?,
    val allowsWeight: Boolean,
    val showsReps: Boolean,
    val isTimed: Boolean,
    val weightLabel: String,
)

data class ActiveWorkoutUiState(
    val isLoading: Boolean = true,
    val sessionId: String? = null,
    val sessionName: String = "",
    val sessionNotesText: String = "",
    val routineNameSnapshot: String? = null,
    val startedAt: Long = 0L,
    val completedAt: Long? = null,
    val exercises: List<WorkoutExerciseUi> = emptyList(),
    /** Non-archived exercises offered by the add-exercise picker. */
    val availableExercises: List<Exercise> = emptyList(),
    val summary: WorkoutSummary? = null,
    /** True once the workout is finished and the summary is shown (plan §7.4). */
    val showSummary: Boolean = false,
    val isFinishing: Boolean = false,
    /** A write failed: the message is actionable and the entered text stays on screen. */
    val saveErrorMessage: String? = null,
    /** One-shot snackbar text; consumed by the screen via [consumeMessage]. */
    val message: String? = null,
    /** Load failure (including the RecoveryRequired database state, ARCHITECTURE.md §9.2). */
    val errorMessage: String? = null,
)

/**
 * Active-workout ViewModel (plan §7, ARCHITECTURE.md §7).
 *
 * Recovery model: the encrypted database is the only source of truth, so rotation, navigation,
 * force-stop, and process death lose nothing — re-entry is a plain database read (§7.3). No
 * workout state is kept in SavedStateHandle, and no background service or worker is involved.
 *
 * Write model: every meaningful mutation is persisted immediately through [SessionRepository]
 * (there is no per-set Save button). Typed numeric/text entry is debounced by
 * [TEXT_COMMIT_DEBOUNCE_MS] and also committed on IME action; mutations are user-action driven,
 * so recomposition or configuration change can never duplicate a row.
 *
 * Completion is always explicit: entering a load or reps never marks a set complete, and
 * toggling completion updates only that set.
 */
class ActiveWorkoutViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionRepository: SessionRepository =
        (application as LiftLogApp).container.sessionRepository
    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository

    private val _state = MutableStateFlow(ActiveWorkoutUiState())
    val state: StateFlow<ActiveWorkoutUiState> = _state.asStateFlow()

    private val commitJobs = mutableMapOf<String, Job>()

    /**
     * Serializes every database write. Each field edit is a read-modify-write of one set row, so
     * two commits landing at once (for example target range + RIR from the details sheet) would
     * otherwise let the later write resurrect the earlier row's values — a lost update.
     */
    private val writeMutex = Mutex()

    /** Loads (or reloads) the session from the database, preserving in-flight text buffers. */
    fun load(sessionId: String) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                // The workout's add-exercise picker needs the catalog, so seeding runs here too
                // (idempotent INSERT OR IGNORE, no schema change — ARCHITECTURE.md §5.4). Without
                // it a fresh install that never opened the exercise library would offer an empty
                // picker mid-workout.
                exerciseRepository.ensureCatalogSeeded()
                val exercisesById = exerciseRepository
                    .getExercises(includeArchived = true)
                    .associateBy { it.exerciseId }
                val session = sessionRepository.getSession(sessionId)
                    ?: throw IllegalArgumentException("Workout not found")
                val sessionExercises = sessionRepository.getSessionExercises(sessionId)
                    .sortedBy { it.exerciseOrder }
                val preservedText = _state.value.exercises
                    .flatMap { exercise -> exercise.sets }
                    .associateBy { it.setId }
                val blocks = sessionExercises.map { sessionExercise ->
                    val exercise = exercisesById[sessionExercise.exerciseId]
                    val allowsWeight = exercise?.exerciseType?.allowsWeightInput() == true
                    val showsReps = exercise?.exerciseType?.showsRepsInput() == true
                    val weightLabel = exercise?.weightInputLabel().orEmpty()
                    WorkoutExerciseUi(
                        sessionExerciseId = sessionExercise.sessionExerciseId,
                        exerciseId = sessionExercise.exerciseId,
                        name = exercise?.name ?: "Unknown exercise",
                        isArchived = exercise?.isArchived == true,
                        notesText = sessionExercise.notes.orEmpty(),
                        sets = sessionRepository.getSets(sessionExercise.sessionExerciseId)
                            .sortedBy { it.setNumber }
                            .map { row ->
                                row.toSetUi(
                                    allowsWeight = allowsWeight,
                                    showsReps = showsReps,
                                    weightLabel = weightLabel,
                                    preserved = preservedText[row.setId],
                                )
                            },
                        previous = sessionRepository.getPreviousPerformance(
                            exerciseId = sessionExercise.exerciseId,
                            excludeSessionId = session.sessionId,
                        ),
                        allowsWeight = allowsWeight,
                        showsReps = showsReps,
                        isTimed = exercise?.isTimedExercise() == true,
                        weightLabel = weightLabel,
                    )
                }
                _state.update { current ->
                    current.copy(
                        isLoading = false,
                        sessionId = session.sessionId,
                        sessionName = session.sessionName,
                        sessionNotesText = session.notes.orEmpty(),
                        routineNameSnapshot = session.routineNameSnapshot,
                        startedAt = session.startedAt,
                        completedAt = session.completedAt,
                        exercises = blocks,
                        availableExercises = exerciseRepository.getExercises()
                            .sortedBy { it.name.lowercase() },
                        summary = if (session.completedAt != null) {
                            WorkoutSummary.of(
                                session = session,
                                exercises = sessionExercises,
                                sets = sessionRepository.getSetsForSession(sessionId),
                            )
                        } else {
                            null
                        },
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }

    /** Reloads the current session after a structural change, keeping typed text where possible. */
    fun reload() {
        val sessionId = _state.value.sessionId ?: return
        load(sessionId)
    }

    // ---- session-level ----

    fun onSessionNotesChange(value: String) {
        _state.update { it.copy(sessionNotesText = value) }
        scheduleCommit(KEY_SESSION_NOTES) { persistSessionNotes() }
    }

    fun commitSessionNotes() = commitNow(KEY_SESSION_NOTES) { persistSessionNotes() }

    // ---- exercises ----

    fun addExercise(exercise: Exercise) {
        val sessionId = _state.value.sessionId ?: return
        runMutation("Could not add the exercise") {
            sessionRepository.addExercise(sessionId, exercise.exerciseId)
        }
    }

    /** Removes the exercise row from the session; the library exercise itself is untouched. */
    fun removeExercise(index: Int) {
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not remove the exercise") {
            sessionRepository.deleteExercise(exercise.sessionExerciseId)
        }
    }

    /** Moves an exercise up/down and persists the new order (1..n) transactionally. */
    fun moveExercise(index: Int, delta: Int) {
        val snapshot = _state.value
        val sessionId = snapshot.sessionId ?: return
        val target = index + delta
        if (index !in snapshot.exercises.indices || target !in snapshot.exercises.indices) return
        val reordered = snapshot.exercises.toMutableList()
        reordered.add(target, reordered.removeAt(index))
        runMutation("Could not reorder exercises") {
            sessionRepository.replaceSessionExercises(
                sessionId = sessionId,
                exercises = reordered.mapIndexed { position, exercise ->
                    SessionExercise(
                        sessionExerciseId = exercise.sessionExerciseId,
                        sessionId = sessionId,
                        exerciseId = exercise.exerciseId,
                        exerciseOrder = position + 1,
                        notes = exercise.notesText.trim().ifBlank { null },
                    )
                },
            )
        }
    }

    fun onExerciseNotesChange(index: Int, value: String) {
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        _state.update { current ->
            current.copy(
                exercises = current.exercises.mapIndexed { position, item ->
                    if (position == index) item.copy(notesText = value) else item
                },
            )
        }
        scheduleCommit(exerciseNotesKey(exercise.sessionExerciseId)) {
            persistExerciseNotes(exercise.sessionExerciseId, value)
        }
    }

    fun commitExerciseNotes(index: Int) {
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        val value = exercise.notesText
        commitNow(exerciseNotesKey(exercise.sessionExerciseId)) {
            persistExerciseNotes(exercise.sessionExerciseId, value)
        }
    }

    /** Opt-in prefill of one exercise from its most recent completed performance (plan §7.3). */
    fun prefillFromPrevious(index: Int) {
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        val previous = exercise.previous ?: return
        runMutation("Could not prefill from the previous session") {
            sessionRepository.prefillFromPrevious(exercise.sessionExerciseId, previous.sets)
            _state.update { it.copy(message = "Prefilled from ${previous.sessionName}") }
        }
    }

    // ---- sets ----

    fun addSet(index: Int) {
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not add the set") {
            sessionRepository.appendSet(exercise.sessionExerciseId)
        }
    }

    fun removeSet(exerciseIndex: Int, setIndex: Int) {
        val exercise = _state.value.exercises.getOrNull(exerciseIndex) ?: return
        val set = exercise.sets.getOrNull(setIndex) ?: return
        runMutation("Could not remove the set") {
            sessionRepository.removeSet(exercise.sessionExerciseId, set.setId)
        }
    }

    fun moveSet(exerciseIndex: Int, setIndex: Int, delta: Int) {
        val exercise = _state.value.exercises.getOrNull(exerciseIndex) ?: return
        val target = setIndex + delta
        if (setIndex !in exercise.sets.indices || target !in exercise.sets.indices) return
        val reordered = exercise.sets.toMutableList()
        reordered.add(target, reordered.removeAt(setIndex))
        runMutation("Could not reorder sets") {
            val rows = reordered.mapNotNull { sessionRepository.getSet(it.setId) }
            sessionRepository.replaceSets(
                sessionExerciseId = exercise.sessionExerciseId,
                sets = rows.mapIndexed { position, row -> row.copy(setNumber = position + 1) },
            )
        }
    }

    fun onWeightTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        updateSetText(exerciseIndex, setIndex) { it.copy(weightText = value, inputError = null) }
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(weightKey(set.setId)) { persistWeight(exerciseIndex, setIndex) }
    }

    fun commitWeight(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(weightKey(set.setId)) { persistWeight(exerciseIndex, setIndex) }
    }

    fun onRepsTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        updateSetText(exerciseIndex, setIndex) { it.copy(repsText = value, inputError = null) }
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(repsKey(set.setId)) { persistReps(exerciseIndex, setIndex) }
    }

    fun commitReps(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(repsKey(set.setId)) { persistReps(exerciseIndex, setIndex) }
    }

    fun onTargetTextChange(exerciseIndex: Int, setIndex: Int, min: String, max: String) {
        updateSetText(exerciseIndex, setIndex) {
            it.copy(targetMinText = min, targetMaxText = max, inputError = null)
        }
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(targetKey(set.setId)) { persistTarget(exerciseIndex, setIndex) }
    }

    fun commitTarget(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(targetKey(set.setId)) { persistTarget(exerciseIndex, setIndex) }
    }

    fun onRirTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        updateSetText(exerciseIndex, setIndex) { it.copy(rirText = value, inputError = null) }
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(rirKey(set.setId)) { persistRir(exerciseIndex, setIndex) }
    }

    fun commitRir(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(rirKey(set.setId)) { persistRir(exerciseIndex, setIndex) }
    }

    /** Weight stepper: steps the stored value, or the entered one when it parses. */
    fun adjustWeight(exerciseIndex: Int, setIndex: Int, deltaKg: Double) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        mutateSet(set.setId, "weight") { row ->
            val base = stepperBase(row.weightKg, set.weightText) ?: 0.0
            row.copy(weightKg = (base + deltaKg).coerceAtLeast(0.0))
        }
    }

    fun adjustReps(exerciseIndex: Int, setIndex: Int, delta: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        mutateSet(set.setId, "reps") { row ->
            val stored = row.actualReps
            val typed = parseIntText(set.repsText, "Reps")
            val base = when {
                stored != null -> stored.toDouble()
                typed is IntParse.Valid -> typed.value.toDouble()
                else -> 0.0
            }
            row.copy(actualReps = (base + delta).coerceAtLeast(0.0).toInt())
        }
    }

    /** Warm-up flag is a per-set structure decision (plan §7.2). */
    fun toggleWarmup(exerciseIndex: Int, setIndex: Int, value: Boolean) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        mutateSet(set.setId, "warm-up flag") { row -> row.copy(isWarmup = value) }
    }

    /**
     * Explicit completion toggle — the only way a set becomes complete (plan §7.2/§7.3). It
     * updates that one set and nothing else.
     */
    fun toggleComplete(exerciseIndex: Int, setIndex: Int, value: Boolean) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        mutateSet(set.setId, "completion") { row -> row.copy(isCompleted = value) }
    }

    // ---- finishing ----

    /**
     * Finishes the workout deliberately: stores `completed_at` in UTC milliseconds, keeps every
     * set exactly as logged (incomplete sets stay incomplete), and shows the summary (plan §7.4).
     * Editing afterwards is available through [resumeEditing], which never reopens the session or
     * rewrites its completion timestamp.
     */
    fun finish() {
        val snapshot = _state.value
        val sessionId = snapshot.sessionId ?: return
        if (snapshot.isFinishing || snapshot.completedAt != null) return
        viewModelScope.launch {
            writeMutex.withLock {
                _state.update { it.copy(isFinishing = true, saveErrorMessage = null) }
                try {
                    sessionRepository.completeSession(sessionId, System.currentTimeMillis())
                    _state.update {
                        it.copy(isFinishing = false, showSummary = true, message = "Workout finished")
                    }
                    reload()
                } catch (error: Exception) {
                    _state.update {
                        it.copy(
                            isFinishing = false,
                            saveErrorMessage = error.message ?: "Could not finish the workout",
                        )
                    }
                }
            }
        }
    }

    /** Returns from the summary to the (still completed) session for post-completion edits. */
    fun resumeEditing() {
        _state.update { it.copy(showSummary = false) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun consumeSaveError() {
        _state.update { it.copy(saveErrorMessage = null) }
    }

    // ---- persistence ----

    /** Runs a repository mutation, reloads from the database, and never claims a false save. */
    private fun runMutation(failureMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            writeMutex.withLock {
                _state.update { it.copy(saveErrorMessage = null) }
                try {
                    block()
                    reload()
                } catch (error: Exception) {
                    _state.update { it.copy(saveErrorMessage = error.message ?: failureMessage) }
                }
            }
        }
    }

    /** Read-modify-write of one set row: the stored row wins over any stale in-memory copy. */
    private fun mutateSet(setId: String, label: String, transform: (SetEntry) -> SetEntry) {
        viewModelScope.launch {
            writeMutex.withLock {
                _state.update { it.copy(saveErrorMessage = null) }
                try {
                    val row = sessionRepository.getSet(setId)
                        ?: throw IllegalArgumentException("Set no longer exists")
                    sessionRepository.saveSet(transform(row))
                    reload()
                } catch (error: Exception) {
                    _state.update {
                        it.copy(saveErrorMessage = "Could not save $label: ${error.message ?: "unknown error"}")
                    }
                }
            }
        }
    }

    private suspend fun persistSessionNotes() {
        val sessionId = _state.value.sessionId ?: return
        val session = sessionRepository.getSession(sessionId) ?: return
        try {
            sessionRepository.saveSession(
                session.copy(notes = _state.value.sessionNotesText.trim().ifBlank { null })
            )
            _state.update { it.copy(saveErrorMessage = null) }
        } catch (error: Exception) {
            _state.update {
                it.copy(saveErrorMessage = "Could not save notes: ${error.message ?: "unknown error"}")
            }
        }
    }

    private suspend fun persistExerciseNotes(sessionExerciseId: String, value: String) {
        val sessionId = _state.value.sessionId ?: return
        val stored = sessionRepository.getSessionExercises(sessionId)
            .firstOrNull { it.sessionExerciseId == sessionExerciseId }
            ?: return
        try {
            sessionRepository.saveSessionExercise(
                stored.copy(notes = value.trim().ifBlank { null })
            )
            _state.update { it.copy(saveErrorMessage = null) }
        } catch (error: Exception) {
            _state.update {
                it.copy(saveErrorMessage = "Could not save exercise notes: ${error.message ?: "unknown error"}")
            }
        }
    }

    private suspend fun persistWeight(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        when (val parsed = parseWeightText(set.weightText)) {
            is WeightParse.Invalid -> markInputError(exerciseIndex, setIndex, parsed.message)
            WeightParse.Empty -> persistRow(row.copy(weightKg = null), "weight")
            is WeightParse.Valid -> persistRow(row.copy(weightKg = parsed.value), "weight")
        }
    }

    private suspend fun persistReps(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        when (val parsed = parseIntText(set.repsText, "Reps")) {
            is IntParse.Invalid -> markInputError(exerciseIndex, setIndex, parsed.message)
            IntParse.Empty -> persistRow(row.copy(actualReps = null), "reps")
            is IntParse.Valid -> persistRow(row.copy(actualReps = parsed.value), "reps")
        }
    }

    /** The target range is all-or-nothing: both bounds or neither (§5.3 validation boundary). */
    private suspend fun persistTarget(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        val minText = set.targetMinText.trim()
        val maxText = set.targetMaxText.trim()
        if (minText.isEmpty() && maxText.isEmpty()) {
            persistRow(row.copy(targetRepMin = null, targetRepMax = null), "target rep range")
            return
        }
        val min = minText.toIntOrNull()
        val max = maxText.toIntOrNull()
        if (min == null || max == null) {
            markInputError(exerciseIndex, setIndex, "Target reps need a whole number in both boxes")
            return
        }
        if (min < 0 || max < 0) {
            markInputError(exerciseIndex, setIndex, "Target reps must be 0 or more")
            return
        }
        if (min > max) {
            markInputError(exerciseIndex, setIndex, "Target minimum must not exceed maximum")
            return
        }
        persistRow(row.copy(targetRepMin = min, targetRepMax = max), "target rep range")
    }

    private suspend fun persistRir(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        val trimmed = set.rirText.trim()
        if (trimmed.isEmpty()) {
            persistRow(row.copy(rir = null), "RIR")
            return
        }
        val value = trimmed.toIntOrNull()
        if (value == null || value !in 0..MAX_RIR) {
            markInputError(exerciseIndex, setIndex, "RIR must be a whole number from 0 to $MAX_RIR")
            return
        }
        persistRow(row.copy(rir = value), "RIR")
    }

    /** The stored row for a set — read-modify-write so a stale in-memory copy never wins. */
    private suspend fun rowFor(setId: String): SetEntry? = sessionRepository.getSet(setId)

    private suspend fun persistRow(row: SetEntry, label: String) {
        try {
            sessionRepository.saveSet(row)
            reload()
        } catch (error: Exception) {
            _state.update {
                it.copy(saveErrorMessage = "Could not save $label: ${error.message ?: "unknown error"}")
            }
        }
    }

    private fun markInputError(exerciseIndex: Int, setIndex: Int, message: String) {
        updateSetText(exerciseIndex, setIndex) { it.copy(inputError = message) }
        _state.update { it.copy(saveErrorMessage = message) }
    }

    // ---- text-buffer plumbing ----

    private fun setAt(exerciseIndex: Int, setIndex: Int): WorkoutSetUi? =
        _state.value.exercises.getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)

    private fun updateSetText(
        exerciseIndex: Int,
        setIndex: Int,
        transform: (WorkoutSetUi) -> WorkoutSetUi,
    ) {
        _state.update { current ->
            current.copy(
                exercises = current.exercises.mapIndexed { eIndex, exercise ->
                    if (eIndex != exerciseIndex) return@mapIndexed exercise
                    exercise.copy(
                        sets = exercise.sets.mapIndexed { sIndex, set ->
                            if (sIndex != setIndex) return@mapIndexed set else transform(set)
                        },
                    )
                },
            )
        }
    }

    /** Debounces typed entry so a half-typed number is never written mid-keystroke. */
    private fun scheduleCommit(key: String, block: suspend () -> Unit) {
        commitJobs[key]?.cancel()
        commitJobs[key] = viewModelScope.launch {
            delay(TEXT_COMMIT_DEBOUNCE_MS)
            commitJobs.remove(key)
            runSerialized(block)
        }
    }

    /** Commits immediately (IME action / focus loss), cancelling any pending debounce. */
    private fun commitNow(key: String, block: suspend () -> Unit) {
        commitJobs.remove(key)?.cancel()
        viewModelScope.launch { runSerialized(block) }
    }

    /** Runs one write under [writeMutex] so concurrent commits cannot lose an update. */
    private suspend fun runSerialized(block: suspend () -> Unit) {
        writeMutex.withLock { block() }
    }

    private fun exerciseNotesKey(sessionExerciseId: String) = "exercise-notes-$sessionExerciseId"

    private fun weightKey(setId: String) = "weight-$setId"

    private fun repsKey(setId: String) = "reps-$setId"

    private fun targetKey(setId: String) = "target-$setId"

    private fun rirKey(setId: String) = "rir-$setId"

    private companion object {
        /** Debounce for typed numeric/text entry before it is written through (§7.3). */
        const val TEXT_COMMIT_DEBOUNCE_MS = 450L
        const val MAX_RIR = 10
        const val KEY_SESSION_NOTES = "session-notes"
    }
}

/**
 * Maps a stored set row onto its view model, seeding the text buffers from the stored values.
 * [preserved] keeps buffers the user is still typing in so a structural reload cannot swallow
 * uncommitted input.
 */
private fun SetEntry.toSetUi(
    allowsWeight: Boolean,
    showsReps: Boolean,
    weightLabel: String,
    preserved: WorkoutSetUi?,
): WorkoutSetUi = WorkoutSetUi(
    setId = setId,
    setNumber = setNumber,
    weightText = preserved?.weightText ?: formatWeightForInput(weightKg),
    repsText = preserved?.repsText ?: actualReps?.toString().orEmpty(),
    targetMinText = preserved?.targetMinText ?: targetRepMin?.toString().orEmpty(),
    targetMaxText = preserved?.targetMaxText ?: targetRepMax?.toString().orEmpty(),
    rirText = preserved?.rirText ?: rir?.toString().orEmpty(),
    weightKg = weightKg,
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    rir = rir,
    isWarmup = isWarmup,
    isCompleted = isCompleted,
    allowsWeight = allowsWeight,
    showsReps = showsReps,
    weightLabel = weightLabel,
    inputError = null,
)