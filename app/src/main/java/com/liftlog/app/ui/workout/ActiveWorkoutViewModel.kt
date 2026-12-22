package com.liftlog.app.ui.workout

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.data.repo.SessionRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseAdjustPlan
import com.liftlog.app.domain.model.ExerciseSetupPlan
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.PreviousPerformance
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.WorkoutSummary
import com.liftlog.app.domain.model.copyPreviousWeightKg
import com.liftlog.app.domain.model.previousSameKindSet
import com.liftlog.app.domain.model.allowsExternalWeight
import com.liftlog.app.domain.model.canonicalWeightValue
import com.liftlog.app.domain.model.displayUnitFor
import com.liftlog.app.domain.model.formatEntryWeightForInput
import com.liftlog.app.domain.model.setOutcome
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.typedWeightToCanonicalKg
import com.liftlog.app.domain.model.showsReps
import com.liftlog.app.ui.components.weightInputLabelFor
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    /** "Warm-up 1…n" for the leading warm-up block, "Set 1…m" for working sets. */
    val label: String,
    val weightText: String,
    val repsText: String,
    /** Duration entry buffer — plain integer seconds (canonical value, never m:ss). */
    val durationText: String,
    val targetMinText: String,
    val targetMaxText: String,
    /** Target DURATION range buffers (seconds; all-or-nothing). */
    val targetDurationMinText: String,
    val targetDurationMaxText: String,
    val rirText: String,
    /** Committed values — what the database currently holds. */
    val weightKg: Double?,
    /** The unit this row's weight was entered in; null on legacy rows. */
    val weightUnit: WeightUnit?,
    /** The unit this row's weight field displays/accepts: its own, else the global preference. */
    val displayUnit: WeightUnit,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val actualDurationSeconds: Int?,
    val targetDurationMinSeconds: Int?,
    val targetDurationMaxSeconds: Int?,
    val rir: Int?,
    val isWarmup: Boolean,
    /** Derived from the committed values under the session snapshot — never a parallel flag. */
    val outcome: SetOutcome,
    val allowsWeight: Boolean,
    val showsReps: Boolean,
    /** Whether this set records a duration channel (measurement snapshot). */
    val showsDuration: Boolean,
    /** Explicit load label so the dumbbell convention is never ambiguous. */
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
    /**
     * The governing configuration of this block comes from the session exercise's IMMUTABLE
     * SNAPSHOTS (Task 7, plan §24A.5) — never from the current library exercise, so a later
     * exercise-library edit can never change what this session records or how its weights are
     * labelled and interpreted.
     */
    val measurementMode: MeasurementMode,
    val loadMode: LoadMode,
    val weightConvention: WeightConvention,
    /** Whether the LIBRARY exercise's base load mode allows external weight (the "No
     * weights" switch is offered only for such exercises). */
    val baseAllowsWeight: Boolean,
    /** Whether this session exercise currently records no external weight. */
    val noWeightsOn: Boolean,
    val allowsWeight: Boolean,
    val showsReps: Boolean,
    val showsDuration: Boolean,
    /** Rest between sets (seconds) stored on this session exercise — stored only, no timer. */
    val restSeconds: Int?,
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
    /**
     * An exit is flushing pending edits before the screen pops. While true the editor is
     * **read-only**: the screen disables every input/mutation control and every callback is
     * rejected here, so no edit can schedule a debounce job the navigation would drop. A
     * failed flush restores editability with every buffer intact (correct/retry).
     */
    val isExiting: Boolean = false,
    /** Load failure (including the RecoveryRequired database state, ARCHITECTURE.md §9.2). */
    val errorMessage: String? = null,
    /**
     * The user's kg/lb preference (Settings). It is the DEFAULT unit for new entries and the
     * display unit for charts/aggregates — and the only unit legacy rows (entered unit NULL)
     * display in. Each set row carries its own entered unit; switching this preference never
     * rewrites a stored value.
     */
    val weightUnit: WeightUnit = WeightUnit.KG,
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
 * so recomposition or configuration change can never duplicate a row. While an exit flush is in
 * flight ([ActiveWorkoutUiState.isExiting]) the editor is locked read-only — every input and
 * mutation callback is rejected — so no edit can schedule a new debounce job that navigation
 * would drop.
 *
 * Completion is DERIVED: the repository computes `is_completed` from the logged channels on
 * every write, and each row's status indicator re-derives from the database — the ViewModel
 * keeps no parallel completion flag.
 *
 * One-shot messages (save errors, the blocked-exit message, confirmations) are NOT state: they
 * travel through [snackbarMessages], a lifecycle-aware event stream the screen collects while it
 * is at least STARTED, so no state re-key can cancel a snackbar mid-presentation (KI-11 fix) and
 * nothing emitted while the screen is inactive survives to a later visit (Task 5 final
 * corrective pass). Persistent inline validation stays in UI state ([WorkoutSetUi.inputError]).
 */
class ActiveWorkoutViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionRepository: SessionRepository =
        (application as LiftLogApp).container.sessionRepository
    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository
    private val settingsRepository = (application as LiftLogApp).container.settingsRepository

    private val _state = MutableStateFlow(ActiveWorkoutUiState())
    val state: StateFlow<ActiveWorkoutUiState> = _state.asStateFlow()

    /**
     * Buffered one-shot snackbar events. A `SharedFlow` with `replay = 0`: an emission with no
     * active subscriber is not retained (switching tabs keeps the ViewModel alive with its
     * composable gone, and nothing may resurface on return), while the finite
     * [SNACKBAR_BUFFER_CAPACITY] plus [BufferOverflow.SUSPEND] queues ordinary bursts in order
     * when the collector is temporarily busy with a suspended `showSnackbar`.
     */
    private val snackbarEvents = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = SNACKBAR_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )

    /** Screen-side view of [snackbarEvents]: one event per snackbar, in emission order. */
    val snackbarMessages: Flow<String> = snackbarEvents.asSharedFlow()

    /** One-shot: the screen scrolls to a just-added card and focuses its first input. */
    private val exerciseAddedEvents = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val exerciseAdded: Flow<String> = exerciseAddedEvents.asSharedFlow()

    private val commitJobs = mutableMapOf<String, Job>()

    /**
     * Canonical kilogram value of each VALID, still-uncommitted weight buffer, keyed by setId.
     *
     * An entry represents a GENUINELY UNCOMMITTED edit and nothing else: [onWeightTextChange]
     * writes a fresh entry on every valid edit (removed on empty/invalid text), [load] prunes
     * entries for sets that no longer exist, and every reader — the debounced commit and the
     * finish/exit flush — prefers this exact value over re-parsing display-rounded text. An
     * entry is retired as soon as its edit is committed (only by the commit that consumed it —
     * see [PendingWeightEdit.version]); a FAILED commit or flush keeps it, so the user's edit
     * is never silently discarded.
     */
    private val pendingWeightKg = mutableMapOf<String, PendingWeightEdit>()

    /** Monotonic edit-identity counter for [pendingWeightKg] (main-thread-only access). */
    private var pendingWeightVersion = 0L

    /**
     * Seconds value of each VALID, still-uncommitted duration buffer, keyed by setId — the
     * duration analogue of [pendingWeightKg] with the same lifecycle: written on every valid
     * edit, retired by the commit that consumed it, kept on failure.
     */
    private val pendingDurationSeconds = mutableMapOf<String, PendingDurationEdit>()

    /** Monotonic edit-identity counter for duration text edits (same contract as above). */
    private var pendingDurationVersion = 0L

    /**
     * (setId, field) pairs of set-field text buffers holding an edit storage has not adopted
     * yet. A buffer survives a reload ONLY while its pair is present; the merge removes the
     * pair once the buffer equals the stored rendering, and [load] prunes pairs of removed
     * sets. See [resolveSetFieldText].
     */
    private val uncommittedSetFields = mutableSetOf<Pair<String, SetTextField>>()

    /**
     * Serializes every database write: each field edit is a read-modify-write of one set row,
     * so two commits landing at once would otherwise let the later write resurrect the earlier
     * row's values — a lost update.
     */
    private val writeMutex = Mutex()

    /**
     * The editor is read-only while the exit flush is in flight: [requestExit] cancels the
     * pending debounce jobs, so an edit accepted during the flush would schedule a NEW job that
     * navigation could clear before it fires — silently losing the edit. Every input/mutation
     * callback checks this first; the disabled UI controls are the first line of defense.
     */
    private val isEditorLocked: Boolean get() = _state.value.isExiting

    init {
        // Follow the kg/lb preference: only LEGACY rows (no entered unit) re-render when it
        // changes — rows that carry their own unit keep their digits, exactly as typed.
        viewModelScope.launch {
            settingsRepository.weightUnit.collect { applyWeightUnit(it) }
        }
    }

    /**
     * Re-renders the weight buffers and labels of LEGACY rows (entered unit NULL) in the newly
     * selected global unit — race-safely, as ONE atomic state merge under [writeMutex], the
     * same mutex that serializes every debounced/IME weight commit. Rows that carry their own
     * entered unit are untouched: their digits and unit are exactly what the user typed.
     * Legacy conversion prefers the exact pending canonical kilogram value over display-rounded
     * text; empty or invalid buffers keep their text and validation state.
     */
    private suspend fun applyWeightUnit(unit: WeightUnit) {
        if (_state.value.weightUnit == unit) return
        writeMutex.withLock {
            _state.update { current ->
                if (current.weightUnit == unit) return@update current
                val oldUnit = current.weightUnit
                current.copy(
                    weightUnit = unit,
                    exercises = current.exercises.map { exercise ->
                        val exerciseLabel = weightInputLabelFor(
                            exercise.loadMode,
                            exercise.weightConvention,
                            unit,
                        )
                        exercise.copy(
                            weightLabel = exerciseLabel,
                            sets = exercise.sets.map { set ->
                                if (!set.allowsWeight || set.weightUnit != null) set
                                else set.copy(
                                    displayUnit = unit,
                                    weightText = convertWeightText(set, oldUnit, unit),
                                )
                            },
                        )
                    },
                )
            }
        }
    }

    /**
     * Converts one LEGACY row's weight buffer text from [from] to [to] without ever losing
     * information: the exact pending canonical value wins, then the stored value (untouched
     * buffer), otherwise the text is returned verbatim (empty or invalid buffers survive
     * exactly as the user left them, with their validation state intact).
     */
    private fun convertWeightText(set: WorkoutSetUi, from: WeightUnit, to: WeightUnit): String {
        pendingWeightKg[set.setId]?.let { pending ->
            return formatWeightForInput(pending.canonicalKg, to)
        }
        val stored = set.weightKg
        if (stored != null && set.weightText == formatWeightForInput(stored, from)) {
            return formatWeightForInput(stored, to)
        }
        return set.weightText
    }

    /** Loads (or reloads) the session from the database, preserving in-flight text buffers. */
    fun load(sessionId: String) {
        viewModelScope.launch {
            // An in-place refresh (this session is already on screen) must not swap in the
            // loading state — that flashed the screen and reset scroll position after every
            // debounced commit. Only the first load of a session shows the loading state.
            val isRefresh = _state.value.sessionId == sessionId && !_state.value.isLoading
            if (!isRefresh) {
                _state.update { it.copy(isLoading = true, errorMessage = null) }
            }
            try {
                // The workout's add-exercise picker needs the catalog, so seeding runs here too
                // (idempotent INSERT OR IGNORE); without it a fresh install would offer an empty
                // picker mid-workout.
                exerciseRepository.ensureCatalogSeeded()
                val exercisesById = exerciseRepository
                    .getExercises(includeArchived = true)
                    .associateBy { it.exerciseId }
                val session = sessionRepository.getSession(sessionId)
                    ?: throw IllegalArgumentException("Workout not found")
                val sessionExercises = sessionRepository.getSessionExercises(sessionId)
                    .sortedBy { it.exerciseOrder }
                // All remaining database reads are hoisted ABOVE the state merge: MutableStateFlow
                // .update is a CAS-retry loop over a non-suspend lambda, so suspend repository
                // calls inside it could re-run the queries on contention. What remains below is a
                // pure state merge.
                val storedSets = sessionExercises.associate { sessionExercise ->
                    sessionExercise.sessionExerciseId to
                        sessionRepository.getSets(sessionExercise.sessionExerciseId)
                            .sortedBy { it.setNumber }
                }
                val previousPerformances = sessionExercises.associate { sessionExercise ->
                    sessionExercise.sessionExerciseId to sessionRepository.getPreviousPerformance(
                        exerciseId = sessionExercise.exerciseId,
                        excludeSessionId = session.sessionId,
                    )
                }
                val availableExercises = exerciseRepository.getExercises()
                    .sortedBy { it.name.lowercase() }
                val summary = if (session.completedAt != null) {
                    WorkoutSummary.of(
                        session = session,
                        exercises = sessionExercises,
                        sets = sessionRepository.getSetsForSession(sessionId),
                    )
                } else {
                    null
                }
                // The merge runs under [writeMutex] — the same mutex the global-unit transition
                // holds — so a preference change can never interleave between these reads and
                // the merge.
                writeMutex.withLock {
                    // The preservation snapshot is captured HERE — inside the mutex, immediately
                    // before the merge: a snapshot taken before suspending reads would be stale
                    // and could revert fields to older values. The captures are pure state reads
                    // (no suspend), so the merge below stays CAS-safe.
                    val preservedText = _state.value.exercises
                        .flatMap { exercise -> exercise.sets }
                        .associateBy { it.setId }
                    // In-flight note buffers survive a reload exactly like the set-field buffers
                    // above — otherwise a reload would reset an unsaved note and its own
                    // debounced commit would then persist the reset.
                    val preservedExerciseNotes = _state.value.exercises
                        .associate { it.sessionExerciseId to it.notesText }
                    val previousSessionId = _state.value.sessionId
                    val preservedSessionNotes = _state.value.sessionNotesText
                    val weightUnit = _state.value.weightUnit
                    // The per-block input/label configuration comes from the session exercise's
                    // IMMUTABLE SNAPSHOTS — never from the current library exercise row, so a
                    // library edit can never change what this session records. The base load
                    // mode (from the library) only decides whether the "No weights" switch is
                    // offered; the snapshot decides what the block records right now.
                    val blocks = sessionExercises.map { sessionExercise ->
                        val exercise = exercisesById[sessionExercise.exerciseId]
                        val allowsWeight = sessionExercise.loadMode.allowsExternalWeight
                        val showsReps = sessionExercise.measurementMode.showsReps
                        val showsDuration = sessionExercise.measurementMode.showsDuration
                        val weightLabel = weightInputLabelFor(
                            sessionExercise.loadMode,
                            sessionExercise.weightConvention,
                            weightUnit,
                        )
                        val baseAllowsWeight = exercise?.loadMode?.allowsExternalWeight == true
                        var warmups = 0
                        var working = 0
                        WorkoutExerciseUi(
                            sessionExerciseId = sessionExercise.sessionExerciseId,
                            exerciseId = sessionExercise.exerciseId,
                            name = exercise?.name ?: "Unknown exercise",
                            isArchived = exercise?.isArchived == true,
                            notesText = preservedExerciseNotes[sessionExercise.sessionExerciseId]
                                ?: sessionExercise.notes.orEmpty(),
                            sets = storedSets[sessionExercise.sessionExerciseId].orEmpty()
                                .map { row ->
                                    if (row.isWarmup) warmups++ else working++
                                    row.toSetUi(
                                        label = if (row.isWarmup) {
                                            "Warm-up $warmups"
                                        } else {
                                            "Set $working"
                                        },
                                        snapshot = sessionExercise,
                                        allowsWeight = allowsWeight,
                                        showsReps = showsReps,
                                        showsDuration = showsDuration,
                                        weightLabel = weightLabel,
                                        weightUnit = weightUnit,
                                        preserved = preservedText[row.setId],
                                        editedFields = editedFieldsFor(row.setId),
                                        onReconciled = {
                                            field -> uncommittedSetFields -= row.setId to field
                                        },
                                    )
                                },
                            previous = previousPerformances[sessionExercise.sessionExerciseId],
                            measurementMode = sessionExercise.measurementMode,
                            loadMode = sessionExercise.loadMode,
                            weightConvention = sessionExercise.weightConvention,
                            baseAllowsWeight = baseAllowsWeight,
                            noWeightsOn = baseAllowsWeight && !allowsWeight,
                            allowsWeight = allowsWeight,
                            showsReps = showsReps,
                            showsDuration = showsDuration,
                            restSeconds = sessionExercise.restSeconds,
                            weightLabel = weightLabel,
                        )
                    }
                    // Prune pending canonical weights and pending duration edits for sets that
                    // no longer exist (removed structurally since the last load); every loaded
                    // set keeps its entries.
                    val liveSetIds = blocks
                        .flatMap { exercise -> exercise.sets }
                        .map { it.setId }
                        .toSet()
                    pendingWeightKg.keys.retainAll(liveSetIds)
                    pendingDurationSeconds.keys.retainAll(liveSetIds)
                    uncommittedSetFields.removeAll { it.first !in liveSetIds }
                    _state.update { current ->
                        current.copy(
                            isLoading = false,
                            sessionId = session.sessionId,
                            sessionName = session.sessionName,
                            sessionNotesText = if (previousSessionId == session.sessionId) {
                                preservedSessionNotes
                            } else {
                                session.notes.orEmpty()
                            },
                            routineNameSnapshot = session.routineNameSnapshot,
                            startedAt = session.startedAt,
                            completedAt = session.completedAt,
                            exercises = blocks,
                            availableExercises = availableExercises,
                            summary = summary,
                        )
                    }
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
        if (isEditorLocked) return
        _state.update { it.copy(sessionNotesText = value) }
        scheduleCommit(KEY_SESSION_NOTES) { persistSessionNotes() }
    }

    fun commitSessionNotes() {
        if (isEditorLocked) return
        commitNow(KEY_SESSION_NOTES) { persistSessionNotes() }
    }

    // ---- exercises ----

    fun addExercise(exercise: Exercise) {
        if (isEditorLocked) return
        val sessionId = _state.value.sessionId ?: return
        runMutation("Could not add the exercise") {
            sessionRepository.addExercise(sessionId, exercise.exerciseId)
        }
    }

    /**
     * Adds the exercise WITH its confirmed setup plan: the N working sets and their targets
     * are created in one repository transaction (the picker's "Set up exercise" step).
     */
    fun addExerciseWithSetup(exercise: Exercise, plan: ExerciseSetupPlan) {
        if (isEditorLocked) return
        val sessionId = _state.value.sessionId ?: return
        runMutation("Could not add the exercise") {
            val added = sessionRepository.addExerciseWithSets(sessionId, exercise.exerciseId, plan)
            exerciseAddedEvents.tryEmit(added.sessionExerciseId)
        }
    }

    /** Removes the exercise row from the session; the library exercise itself is untouched. */
    fun removeExercise(index: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not remove the exercise") {
            sessionRepository.deleteExercise(exercise.sessionExerciseId)
        }
    }

    /**
     * Copies the PREVIOUS same-kind set's weight and entered unit into this set through the
     * normal set-save path (the repository recomputes derived completion, so a reps-filled set
     * becomes logged). The rule lives in the pure domain layer; the UI only offers the action
     * when [copyPreviousWeightKg] says so.
     */
    fun copyPreviousWeight(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val sets = _state.value.exercises.getOrNull(exerciseIndex)?.sets ?: return
        val source = previousSameKindSet(sets, setIndex) { it.isWarmup } ?: return
        val target = sets.getOrNull(setIndex) ?: return
        // The SAME pure rule the UI uses to decide whether the action appears — the ViewModel
        // enforces it too, so a stale row can never write an unexpected value.
        val weightKg = copyPreviousWeightKg(
            allowsWeight = target.allowsWeight,
            setWeightEmpty = target.weightKg == null && target.weightText.isBlank(),
            previousWeightKg = source.weightKg,
            editorEditable = !isEditorLocked,
        ) ?: return
        val setId = target.setId
        runMutation("Could not copy the weight") {
            val stored = sessionRepository.getSet(setId) ?: return@runMutation
            val unit = source.weightUnit
            sessionRepository.saveSet(stored.copy(weightKg = weightKg, weightUnit = unit))
            // The reload after this write re-renders the field from storage: the copy action
            // requires an empty weight buffer, so no uncommitted edit can shadow the new value.
        }
    }

    /** Moves an exercise up/down and persists the new order (1..n) transactionally. */
    fun moveExercise(index: Int, delta: Int) {
        if (isEditorLocked) return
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
                        // Task 7: the snapshots travel with the row for reordering; the
                        // repository's snapshot boundary keeps the STORED values authoritative
                        // for retained rows, so a reorder can never re-snapshot.
                        measurementMode = exercise.measurementMode,
                        loadMode = exercise.loadMode,
                        weightConvention = exercise.weightConvention,
                    )
                },
            )
        }
    }

    fun onExerciseNotesChange(index: Int, value: String) {
        if (isEditorLocked) return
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
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        val value = exercise.notesText
        commitNow(exerciseNotesKey(exercise.sessionExerciseId)) {
            persistExerciseNotes(exercise.sessionExerciseId, value)
        }
    }

    /** Opt-in prefill of one exercise from its most recent completed performance (plan §7.3). */
    fun prefillFromPrevious(index: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        val previous = exercise.previous ?: return
        runMutation("Could not prefill from the previous session") {
            sessionRepository.prefillFromPrevious(exercise.sessionExerciseId, previous.sets)
            emitSnackbarEvent("Prefilled from ${previous.sessionName}")
        }
    }

    // ---- sets ----

    fun addSet(index: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not add the set") {
            sessionRepository.appendSet(exercise.sessionExerciseId)
        }
    }

    /**
     * Appends a working set from the exercise-level summary row and applies the summary's
     * uniform values (weight + declared unit, reps, duration) in one save, so the new set is
     * logged like the others. Null arguments fall back to the append defaults (weight
     * prefilled from the previous working set), which keeps the set unlogged — the plain
     * "Add set" behavior. Warm-ups are never affected.
     */
    fun addSetFromSummary(
        index: Int,
        weightText: String?,
        weightUnit: WeightUnit?,
        reps: Int?,
        durationSeconds: Int?,
    ) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not add the set") {
            val appended = sessionRepository.appendSet(exercise.sessionExerciseId)
            val unit = if (weightText != null) weightUnit ?: appended.weightUnit else null
            val weightKg = if (weightText != null && unit != null) {
                typedWeightToCanonicalKg(weightText, unit) ?: appended.weightKg
            } else {
                appended.weightKg
            }
            sessionRepository.saveSet(
                appended.copy(
                    weightKg = weightKg,
                    weightUnit = if (weightText != null && unit != null) unit else appended.weightUnit,
                    actualReps = reps ?: appended.actualReps,
                    actualDurationSeconds = durationSeconds ?: appended.actualDurationSeconds,
                ),
            )
        }
    }

    /** Adds a warm-up set at the end of the exercise's leading warm-up block (renumbering). */
    fun addWarmUpSet(index: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not add the warm-up set") {
            sessionRepository.appendWarmUpSet(exercise.sessionExerciseId)
        }
    }

    fun removeSet(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(exerciseIndex) ?: return
        val set = exercise.sets.getOrNull(setIndex) ?: return
        runMutation("Could not remove the set") {
            sessionRepository.removeSet(exercise.sessionExerciseId, set.setId)
        }
    }

    /**
     * Toggles the exercise's "No weights" setting: the repository re-snapshots the session
     * exercise's load mode and (switching ON) clears the stored weights of its sets. The UI
     * asks for confirmation before calling this when any set currently has a weight.
     */
    fun setNoWeights(index: Int, noWeights: Boolean) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not update the weights setting") {
            sessionRepository.setExerciseNoWeights(exercise.sessionExerciseId, noWeights)
        }
    }

    /**
     * Applies the adjust sheet's plan for one exercise: every uncommitted text buffer is
     * flushed first (the same finish/exit flush, under the write mutex), then the repository
     * applies set-count, target and no-weights changes in ONE transaction; the reload after
     * the mutation re-renders every field from stored values.
     */
    fun applyExerciseAdjustments(index: Int, plan: ExerciseAdjustPlan) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not apply the adjustments") {
            flushAllBuffers()
            sessionRepository.applyExerciseAdjustments(exercise.sessionExerciseId, plan)
        }
    }

    fun onWeightTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) { it.copy(weightText = value, inputError = null) }
        markFieldEdited(setAt(exerciseIndex, setIndex)?.setId ?: return, SetTextField.WEIGHT)
        val set = setAt(exerciseIndex, setIndex) ?: return
        // Track the EXACT canonical kilogram value of a valid pending edit: the commit and the
        // finish/exit flush prefer it over re-parsing the display-rounded text. The number is
        // read in the row's OWN unit (its entered unit, else the global preference). Empty or
        // invalid text removes the entry.
        val unit = set.displayUnit
        when (val parsed = parseWeightText(value, unit)) {
            // Each valid edit gets a FRESH identity: a commit that finishes afterwards may
            // only retire its OWN entry, never a newer edit's.
            is WeightParse.Valid -> pendingWeightKg[set.setId] = PendingWeightEdit(
                version = ++pendingWeightVersion,
                canonicalKg = canonicalWeightValue(parsed.value, unit),
            )
            else -> pendingWeightKg.remove(set.setId)
        }
        scheduleCommit(weightKey(set.setId)) { persistWeight(exerciseIndex, setIndex) }
    }

    fun commitWeight(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(weightKey(set.setId)) { persistWeight(exerciseIndex, setIndex) }
    }

    /**
     * The in-field kg/lb selector declares the unit of the TYPED NUMBER — it never converts
     * the digits and never touches the global preference. Switching persists immediately:
     * a valid buffer is stored under the new unit (the same digits, re-canonicalized), an
     * empty buffer clears the weight, and an invalid buffer keeps its text and inline error
     * while the declared unit still updates.
     */
    fun onSetWeightUnitSelected(exerciseIndex: Int, setIndex: Int, unit: WeightUnit) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        if (set.displayUnit == unit) return
        runMutation("Could not save the unit") {
            val row = sessionRepository.getSet(set.setId)
                ?: throw IllegalArgumentException("Set no longer exists")
            val updated = when (val parsed = parseWeightText(set.weightText, unit)) {
                is WeightParse.Valid -> row.copy(
                    weightKg = canonicalWeightValue(parsed.value, unit),
                    weightUnit = unit,
                )
                WeightParse.Empty -> row.copy(weightKg = null, weightUnit = unit)
                is WeightParse.Invalid -> row.copy(weightUnit = unit)
            }
            // The typed edit under the OLD unit is superseded: the buffer is re-read in the
            // new unit right here, so no stale pending value survives the switch.
            pendingWeightKg.remove(set.setId)
            sessionRepository.saveSet(updated)
        }
    }

    fun onRepsTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) { it.copy(repsText = value, inputError = null) }
        markFieldEdited(setAt(exerciseIndex, setIndex)?.setId ?: return, SetTextField.REPS)
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(repsKey(set.setId)) { persistReps(exerciseIndex, setIndex) }
    }

    fun commitReps(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(repsKey(set.setId)) { persistReps(exerciseIndex, setIndex) }
    }

    /**
     * Duration (seconds) entry (Task 7, plan §24A.6): plain integer seconds through the same
     * debounced/serialized autosave machinery as the other numeric fields — no stopwatch,
     * no unit conversion (seconds are canonical; `m:ss` is display formatting only).
     */
    fun onDurationTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) { it.copy(durationText = value, inputError = null) }
        markFieldEdited(setAt(exerciseIndex, setIndex)?.setId ?: return, SetTextField.DURATION)
        val set = setAt(exerciseIndex, setIndex) ?: return
        // Every valid edit gets a FRESH edit identity: a commit that finishes afterwards may
        // only retire its OWN entry, never a newer edit's. The valid-value map holds only
        // persistable edits — empty/invalid text removes the entry.
        val editVersion = ++pendingDurationVersion
        when (val parsed = parseDurationText(value)) {
            is DurationParse.Valid -> pendingDurationSeconds[set.setId] = PendingDurationEdit(
                version = editVersion,
                seconds = parsed.value,
            )
            else -> pendingDurationSeconds.remove(set.setId)
        }
        scheduleCommit(durationKey(set.setId)) { persistDuration(exerciseIndex, setIndex) }
    }

    fun commitDuration(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(durationKey(set.setId)) { persistDuration(exerciseIndex, setIndex) }
    }


    /** Target DURATION range buffers (seconds) — the details sheet's channel. */
    fun onTargetDurationTextChange(exerciseIndex: Int, setIndex: Int, min: String, max: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) {
            it.copy(targetDurationMinText = min, targetDurationMaxText = max, inputError = null)
        }
        markFieldEdited(setAt(exerciseIndex, setIndex)?.setId ?: return, SetTextField.TARGET_DURATION_MIN, SetTextField.TARGET_DURATION_MAX)
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(targetDurationKey(set.setId)) {
            persistTargetDuration(exerciseIndex, setIndex)
        }
    }

    fun commitTargetDuration(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(targetDurationKey(set.setId)) {
            persistTargetDuration(exerciseIndex, setIndex)
        }
    }

    fun onTargetTextChange(exerciseIndex: Int, setIndex: Int, min: String, max: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) {
            it.copy(targetMinText = min, targetMaxText = max, inputError = null)
        }
        markFieldEdited(setAt(exerciseIndex, setIndex)?.setId ?: return, SetTextField.TARGET_MIN, SetTextField.TARGET_MAX)
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(targetKey(set.setId)) { persistTarget(exerciseIndex, setIndex) }
    }

    fun commitTarget(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(targetKey(set.setId)) { persistTarget(exerciseIndex, setIndex) }
    }

    fun onRirTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) { it.copy(rirText = value, inputError = null) }
        markFieldEdited(setAt(exerciseIndex, setIndex)?.setId ?: return, SetTextField.RIR)
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(rirKey(set.setId)) { persistRir(exerciseIndex, setIndex) }
    }

    fun commitRir(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(rirKey(set.setId)) { persistRir(exerciseIndex, setIndex) }
    }

    // ---- finishing ----

    /**
     * Finishes the workout deliberately: stores `completed_at` in UTC milliseconds and shows
     * the summary. Editing afterwards is available through [resumeEditing], which never reopens
     * the session or rewrites its completion timestamp.
     *
     * Completion is only allowed once **every** current text buffer has been written through:
     * a buffer holding unparseable text blocks completion with an actionable message and stays
     * on screen (clearing the field is the explicit discard). Pending debounced jobs are
     * cancelled and every buffer is committed synchronously under the write mutex before
     * `completed_at` is set, so no last edit can ever be dropped.
     */
    fun finish() {
        val snapshot = _state.value
        val sessionId = snapshot.sessionId ?: return
        // The exit-flush lock covers finish too: completing mid-flush would write after the
        // navigation the exit is already performing (Task 5 corrective follow-up).
        if (snapshot.isExiting || snapshot.isFinishing || snapshot.completedAt != null) return
        // Refuse completion while any buffer holds uncommittable text: mark the offending fields
        // inline and keep the session open until the user corrects or clears them.
        val invalid = collectInvalidBuffers(snapshot)
        if (invalid.isNotEmpty()) {
            markInvalidBuffers(invalid, "Fix or clear the highlighted input before finishing")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isFinishing = true) }
            try {
                // Deterministic flush: cancel the debounced jobs — every buffer is committed
                // synchronously below — so no job can fire after completion. The write mutex is
                // acquired only here, never while waiting on a job that itself needs it.
                commitJobs.values.forEach { it.cancel() }
                commitJobs.clear()
                writeMutex.withLock {
                    flushAllBuffers()
                    sessionRepository.completeSession(sessionId, System.currentTimeMillis())
                }
                _state.update { it.copy(isFinishing = false, showSummary = true) }
                emitSnackbarEvent("Workout finished")
                reload()
            } catch (error: Exception) {
                _state.update { it.copy(isFinishing = false) }
                emitSnackbarEvent(error.message ?: "Could not finish the workout")
            }
        }
    }

    /**
     * Safe-exit path for the editor. Every way of leaving this screen — the completed-session
     * Done button, the top-bar back, the summary's Done, and the system/gesture back — routes
     * through here, so exiting can never discard typed input: pending debounced jobs are
     * cancelled, every current text buffer is flushed through the SAME [flushAllBuffers] the
     * finish flow uses, and [onExited] (the actual navigation) runs only after every write
     * succeeds.
     *
     * Uncommittable text blocks the exit exactly like [finish] does; a flush failure keeps the
     * user in the editor with the entered text intact and restores editability for a retry.
     * Before the first load completes there is nothing to flush, so the exit proceeds
     * immediately. While the flush runs the editor is **read-only** ([isExiting]): the screen
     * disables every input/mutation control and every callback is rejected here as the second
     * line of defense. Exit routes stay active — they re-enter this idempotent method.
     */
    fun requestExit(onExited: () -> Unit) {
        val snapshot = _state.value
        if (snapshot.isExiting) return
        if (snapshot.sessionId == null || snapshot.isLoading) {
            onExited()
            return
        }
        val invalid = collectInvalidBuffers(snapshot)
        if (invalid.isNotEmpty()) {
            markInvalidBuffers(invalid, "Fix or clear the highlighted input before leaving")
            return
        }
        // Set synchronously so a double-tapped Done cannot navigate twice.
        _state.update { it.copy(isExiting = true) }
        viewModelScope.launch {
            try {
                // Deterministic flush, the same pattern as [finish]: cancel the debounced jobs
                // first — a job waiting on the mutex is cancelled, never joined — then write
                // every buffer under the mutex so no commit can land after the screen pops.
                commitJobs.values.forEach { it.cancel() }
                commitJobs.clear()
                writeMutex.withLock { flushAllBuffers() }
                onExited()
            } catch (error: Exception) {
                // Persistence failed: keep the user in the editor, the entered text stays on
                // screen, and the message is actionable; the exit can be retried.
                _state.update { it.copy(isExiting = false) }
                emitSnackbarEvent(error.message ?: "Could not save the changes")
            }
        }
    }

    /**
     * Aborts the live workout. Every pending edit is DISCARDED — never flushed: the user
     * explicitly chose to throw the workout away, so the debounced jobs are cancelled and the
     * pending-edit maps cleared before the session is deleted (its exercises and sets CASCADE
     * via foreign keys). Invalid text does NOT block an abort (nothing is being saved). The
     * exit gate ([isExiting]) locks the editor while the delete runs; on success [onAborted]
     * navigates back (the screen delivers the "Workout aborted" confirmation through the
     * shell-level channel before popping). A completed session is never aborted here.
     */
    fun abortWorkout(onAborted: () -> Unit) {
        val snapshot = _state.value
        val sessionId = snapshot.sessionId ?: return
        if (snapshot.isExiting || snapshot.isFinishing || snapshot.completedAt != null) return
        _state.update { it.copy(isExiting = true) }
        viewModelScope.launch {
            try {
                commitJobs.values.forEach { it.cancel() }
                commitJobs.clear()
                writeMutex.withLock {
                    // Discard, don't flush: nothing pending may write to a session being
                    // deleted, and no job can fire after the delete either.
                    pendingWeightKg.clear()
                    pendingDurationSeconds.clear()
                    uncommittedSetFields.clear()
                    sessionRepository.deleteSession(sessionId)
                }
                onAborted()
            } catch (error: Exception) {
                _state.update { it.copy(isExiting = false) }
                emitSnackbarEvent(error.message ?: "Could not abort the workout")
            }
        }
    }

    /**
     * Renames the live workout: the trimmed name replaces the session name and the change
     * persists through the normal mutation path. An empty name is ignored — the session keeps
     * its current one — and so is a no-op rename. Only live sessions are renameable here;
     * the exit gate applies like every other mutation.
     */
    fun renameWorkout(newName: String) {
        if (isEditorLocked) return
        val sessionId = _state.value.sessionId ?: return
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == _state.value.sessionName) return
        runMutation("Could not rename the workout") {
            val session = sessionRepository.getSession(sessionId) ?: return@runMutation
            sessionRepository.saveSession(session.copy(sessionName = trimmed))
        }
    }

    /** Test-only seam (instrumentation; never called by production code — the same role
     * [LiftLogApp.replaceContainerForTesting] plays for the database): takes/releases
     * [writeMutex] so a test can hold the exit flush suspended mid-flight and observe the
     * locked editor deterministically instead of racing the real flush.
     */
    internal fun lockWriteMutexForTesting(): Boolean = writeMutex.tryLock()

    internal fun unlockWriteMutexForTesting() {
        writeMutex.unlock()
    }

    /**
     * Test-only seam (instrumentation): a snapshot of the currently pending canonical kilogram
     * values, so a test can assert the pending-edit lifecycle directly.
     */
    internal fun pendingWeightKgForTesting(): Map<String, Double> =
        pendingWeightKg.mapValues { it.value.canonicalKg }

    /**
     * Test-only seam (instrumentation): a snapshot of the currently pending duration edits, so a
     * test can assert the pending-duration lifecycle directly (retired by a successful commit,
     * kept while an edit is genuinely uncommitted) — the duration analogue of
     * [pendingWeightKgForTesting].
     */
    internal fun pendingDurationSecondsForTesting(): Map<String, Int> =
        pendingDurationSeconds.mapValues { it.value.seconds }

    /** Returns from the summary to the (still completed) session for post-completion edits. */
    fun resumeEditing() {
        _state.update { it.copy(showSummary = false) }
    }

    /**
     * Delivers one snackbar event with a suspending [MutableSharedFlow.emit] — the stream's
     * [BufferOverflow.SUSPEND] policy backs the producer up when the collector's buffer is
     * full; with no active subscriber the emission is not retained.
     */
    private suspend fun emitSnackbarEvent(message: String) {
        snackbarEvents.emit(message)
    }

    // ---- persistence ----

    /** Runs a repository mutation, reloads from the database, and never claims a false save. */
    private fun runMutation(failureMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            writeMutex.withLock {
                try {
                    block()
                    reload()
                } catch (error: Exception) {
                    // Name the failed action AND the reason: "Could not save the unit: …".
                    val detail = error.message
                    emitSnackbarEvent(if (detail != null) "$failureMessage: $detail" else failureMessage)
                }
            }
        }
    }

    // ---- finish/exit-time flush (corrective review Finding B; Task 5 corrective pass) ----

    /**
     * Marks the offending set fields inline ([WorkoutSetUi.inputError] — persistent UI state)
     * and queues one actionable snackbar event, shared by [finish] and [requestExit] so both
     * gates behave identically. The buffers themselves are never modified.
     */
    private fun markInvalidBuffers(invalid: List<InvalidBuffer>, message: String) {
        _state.update { state ->
            state.copy(
                exercises = state.exercises.mapIndexed { exerciseIndex, exercise ->
                    val problems = invalid.filter { it.exerciseIndex == exerciseIndex }
                    exercise.copy(
                        sets = exercise.sets.mapIndexed { setIndex, set ->
                            val problem = problems.firstOrNull { it.setIndex == setIndex }
                            if (problem == null) set else set.copy(inputError = problem.message)
                        },
                    )
                },
            )
        }
        // The callers ([finish]/[requestExit]) are plain UI callbacks and cannot suspend, so the
        // suspending delivery is launched in viewModelScope (the project's dispatcher convention).
        viewModelScope.launch { emitSnackbarEvent(message) }
    }

    /**
     * Writes through every current text buffer — session notes, each exercise's notes, and each
     * set's weight, reps, target range, and RIR — using the same parse rules as the debounced
     * commit path, but with failures propagating so [finish]/[requestExit] can never proceed
     * with unflushed edits. Only rows whose value actually changes are written. Must be called
     * while holding [writeMutex]; stored rows are re-read so a stale in-memory copy never wins.
     * Once ALL writes succeed the pending-edit maps are cleared; a flush that throws mid-way
     * leaves them in place for a retry.
     */
    private suspend fun flushAllBuffers() {
        val state = _state.value
        val sessionId = state.sessionId ?: throw IllegalArgumentException("No session to finish")
        val session = sessionRepository.getSession(sessionId)
            ?: throw IllegalArgumentException("Workout not found")
        val sessionNotes = state.sessionNotesText.trim().ifBlank { null }
        if (session.notes != sessionNotes) {
            // Completed sessions flush through the historical-edit boundary (Task 5): the
            // flush can never alter identity, timestamps, or provenance.
            saveSessionPersistingNotes(session, state.sessionNotesText)
        }
        val storedExercises = sessionRepository.getSessionExercises(sessionId)
        state.exercises.forEach { exercise ->
            val stored = storedExercises.firstOrNull {
                it.sessionExerciseId == exercise.sessionExerciseId
            } ?: throw IllegalArgumentException(
                "Exercise ${exercise.sessionExerciseId} no longer exists in this workout",
            )
            val notes = exercise.notesText.trim().ifBlank { null }
            if (stored.notes != notes) {
                sessionRepository.saveSessionExercise(stored.copy(notes = notes))
            }
            exercise.sets.forEach { set ->
                val row = sessionRepository.getSet(set.setId)
                    ?: throw IllegalArgumentException("Set ${set.setId} no longer exists in this workout")
                val updated = row.withBuffersApplied(set)
                if (updated != row) {
                    sessionRepository.saveSet(updated)
                }
            }
        }
        // Every buffer has now been written through successfully: nothing is pending anymore.
        pendingWeightKg.clear()
        pendingDurationSeconds.clear()
        uncommittedSetFields.clear()
    }

    /**
     * Applies one set's current text buffers onto its stored row. Throws on unparsable text —
     * [finish] pre-validates every buffer, so this only fires if a buffer changed mid-flight,
     * and a failed flush must never be papered over.
     */
    private fun SetEntry.withBuffersApplied(set: WorkoutSetUi): SetEntry {
        var row = this
        // The weight buffer is read in the row's OWN unit (entered unit, else the global
        // preference). A valid buffer written through a legacy-row unit transition commits the
        // EXACT canonical value captured at entry time, never a re-parse of converted text.
        when (val parsed = parseWeightText(set.weightText, set.displayUnit)) {
            is WeightParse.Valid -> row = row.copy(
                weightKg = pendingWeightKg[set.setId]?.canonicalKg
                    ?: canonicalWeightValue(parsed.value, set.displayUnit),
            )
            WeightParse.Empty -> row = row.copy(weightKg = null)
            is WeightParse.Invalid -> throw IllegalStateException(parsed.message)
        }
        when (val parsed = parseIntText(set.repsText, "Reps")) {
            is IntParse.Valid -> row = row.copy(actualReps = parsed.value)
            IntParse.Empty -> row = row.copy(actualReps = null)
            is IntParse.Invalid -> throw IllegalStateException(parsed.message)
        }
        when (val parsed = parseDurationText(set.durationText)) {
            is DurationParse.Valid -> row = row.copy(actualDurationSeconds = parsed.value)
            DurationParse.Empty -> row = row.copy(actualDurationSeconds = null)
            is DurationParse.Invalid -> throw IllegalStateException(parsed.message)
        }
        val minText = set.targetMinText.trim()
        val maxText = set.targetMaxText.trim()
        if (minText.isEmpty() && maxText.isEmpty()) {
            row = row.copy(targetRepMin = null, targetRepMax = null)
        } else {
            val min = minText.toIntOrNull()
                ?: throw IllegalStateException("Target reps need a whole number in both boxes")
            val max = maxText.toIntOrNull()
                ?: throw IllegalStateException("Target reps need a whole number in both boxes")
            if (min < 0 || max < 0) throw IllegalStateException("Target reps must be 0 or more")
            if (min > max) throw IllegalStateException("Target minimum must not exceed maximum")
            row = row.copy(targetRepMin = min, targetRepMax = max)
        }
        val durMinText = set.targetDurationMinText.trim()
        val durMaxText = set.targetDurationMaxText.trim()
        if (durMinText.isEmpty() && durMaxText.isEmpty()) {
            row = row.copy(targetDurationMinSeconds = null, targetDurationMaxSeconds = null)
        } else {
            val (min, max) = parseDurationTarget(durMinText, durMaxText)
            throwIfNullOrEmptyDurationTarget(min, max)
            row = row.copy(targetDurationMinSeconds = min, targetDurationMaxSeconds = max)
        }
        val rirText = set.rirText.trim()
        if (rirText.isEmpty()) {
            row = row.copy(rir = null)
        } else {
            val rir = rirText.toIntOrNull()
                ?: throw IllegalStateException("RIR must be a whole number from 0 to $MAX_RIR")
            if (rir !in 0..MAX_RIR) {
                throw IllegalStateException("RIR must be a whole number from 0 to $MAX_RIR")
            }
            row = row.copy(rir = rir)
        }
        return row
    }

    private suspend fun persistSessionNotes() {
        val sessionId = _state.value.sessionId ?: return
        val session = sessionRepository.getSession(sessionId) ?: return
        try {
            saveSessionPersistingNotes(session, _state.value.sessionNotesText)
        } catch (error: Exception) {
            emitSnackbarEvent("Could not save notes: ${error.message ?: "unknown error"}")
        }
    }

    /**
     * Session-note write dispatch (Task 5): a completed session is saved through the
     * historical-edit boundary ([SessionRepository.saveCompletedSession]) so identity,
     * timestamps, and provenance are frozen at the repository level; an unfinished session
     * uses the regular [SessionRepository.saveSession].
     */
    private suspend fun saveSessionPersistingNotes(
        session: WorkoutSession,
        notesText: String,
    ) {
        val updated = session.copy(notes = notesText.trim().ifBlank { null })
        if (session.completedAt != null) {
            sessionRepository.saveCompletedSession(updated)
        } else {
            sessionRepository.saveSession(updated)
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
        } catch (error: Exception) {
            emitSnackbarEvent("Could not save exercise notes: ${error.message ?: "unknown error"}")
        }
    }

    private suspend fun persistWeight(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        // The buffer is read in the row's OWN unit — the entered unit, else the global
        // preference for legacy rows. The stored value keeps full precision.
        val unit = set.displayUnit
        when (val parsed = parseWeightText(set.weightText, unit)) {
            is WeightParse.Invalid -> {
                pendingWeightKg.remove(set.setId)
                markInputError(exerciseIndex, setIndex, parsed.message)
            }
            WeightParse.Empty -> {
                pendingWeightKg.remove(set.setId)
                persistRow(row.copy(weightKg = null), "weight")
            }
            // Entry in the row's unit is converted to canonical kilograms BEFORE persistence;
            // the stored value keeps full precision — nothing is rounded into the database.
            // When the buffer carries an exact canonical value captured at entry time, that
            // value wins over re-parsing the display-rounded text.
            is WeightParse.Valid -> {
                val pending = pendingWeightKg[set.setId]
                val saved = persistRow(
                    row.copy(
                        weightKg = pending?.canonicalKg
                            ?: canonicalWeightValue(parsed.value, unit),
                    ),
                    "weight",
                )
                // Lifecycle close: a SUCCESSFUL commit retires
                // its pending entry, so a later write or flush can never be overridden
                // by the stale canonical value of an already-committed edit. The entry is only
                // removed when it is still the one this commit consumed: a newer edit entered
                // while this job was running owns a newer identity, and its value must survive.
                // A FAILED commit keeps the entry — the user's edit is never silently lost.
                if (saved && pending != null && pendingWeightKg[set.setId]?.version == pending.version) {
                    pendingWeightKg.remove(set.setId)
                }
            }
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

    /**
     * Duration commit: plain seconds within the 1..86 400 s band or cleared to null. The pending
     * entry is retired only by the commit that consumed it (a newer edit owns a newer identity);
     * a FAILED commit keeps it — the user's edit is never silently lost.
     */
    private suspend fun persistDuration(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        when (val parsed = parseDurationText(set.durationText)) {
            is DurationParse.Invalid -> markInputError(exerciseIndex, setIndex, parsed.message)
            DurationParse.Empty -> {
                pendingDurationSeconds.remove(set.setId)
                persistRow(row.copy(actualDurationSeconds = null), "duration")
            }
            is DurationParse.Valid -> {
                val pending = pendingDurationSeconds[set.setId]
                val saved = persistRow(row.copy(actualDurationSeconds = parsed.value), "duration")
                if (saved && pending != null &&
                    pendingDurationSeconds[set.setId]?.version == pending.version
                ) {
                    pendingDurationSeconds.remove(set.setId)
                }
            }
        }
    }

    /**
     * Target DURATION range commit: all-or-nothing like the rep range — both bounds or neither,
     * whole seconds within the same band, min ≤ max.
     */
    private suspend fun persistTargetDuration(exerciseIndex: Int, setIndex: Int) {
        val set = setAt(exerciseIndex, setIndex) ?: return
        val row = rowFor(set.setId) ?: return
        val minText = set.targetDurationMinText.trim()
        val maxText = set.targetDurationMaxText.trim()
        if (minText.isEmpty() && maxText.isEmpty()) {
            persistRow(
                row.copy(targetDurationMinSeconds = null, targetDurationMaxSeconds = null),
                "target duration range",
            )
            return
        }
        val (min, max) = parseDurationTarget(minText, maxText)
        if (min == null || max == null) {
            markInputError(
                exerciseIndex,
                setIndex,
                "Target duration needs a whole number of seconds in both boxes, " +
                    "within $MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS, minimum not above maximum",
            )
            return
        }
        persistRow(row.copy(targetDurationMinSeconds = min, targetDurationMaxSeconds = max), "target duration range")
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

    /**
     * Persists one set row and reloads. Returns whether the write SUCCEEDED (Task 6 final
     * corrective pass): the weight commit needs that signal to retire its pending canonical
     * entry only after a successful save — other callers ignore the result.
     */
    private suspend fun persistRow(row: SetEntry, label: String): Boolean {
        return try {
            sessionRepository.saveSet(row)
            reload()
            true
        } catch (error: Exception) {
            emitSnackbarEvent("Could not save $label: ${error.message ?: "unknown error"}")
            false
        }
    }

    private suspend fun markInputError(exerciseIndex: Int, setIndex: Int, message: String) {
        // The inline field error stays in UI state (persistent validation, never snackbar-only);
        // the same message is ALSO queued as a one-shot snackbar event, exactly as the removed
        // saveErrorMessage field did (KI-11 fix keeps both channels of the old behavior).
        updateSetText(exerciseIndex, setIndex) { it.copy(inputError = message) }
        emitSnackbarEvent(message)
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

    private fun markFieldEdited(setId: String, vararg fields: SetTextField) {
        fields.forEach { uncommittedSetFields += setId to it }
    }

    private fun editedFieldsFor(setId: String): Set<SetTextField> =
        uncommittedSetFields.filter { it.first == setId }.map { it.second }.toSet()

    private fun weightKey(setId: String) = "weight-$setId"

    private fun repsKey(setId: String) = "reps-$setId"

    private fun durationKey(setId: String) = "duration-$setId"

    private fun targetKey(setId: String) = "target-$setId"

    private fun targetDurationKey(setId: String) = "target-duration-$setId"

    private fun rirKey(setId: String) = "rir-$setId"

    private companion object {
        /** Debounce for typed numeric/text entry before it is written through (§7.3). */
        const val TEXT_COMMIT_DEBOUNCE_MS = 450L
        const val KEY_SESSION_NOTES = "session-notes"

        /**
         * Ordinary-burst headroom for the snackbar event stream: events queued while the screen's
         * collector is busy with a suspended `showSnackbar` wait here in order; a burst larger
         * than this backs the suspending producers up ([BufferOverflow.SUSPEND]) instead of
         * dropping anything. No workout flow emits anything close to this many messages in a
         * row — it exists so a normal double-tap burst never blocks, while the SUSPEND policy
         * (never a silent drop) covers everything beyond it.
         */
        const val SNACKBAR_BUFFER_CAPACITY = 8
    }
}

/**
 * One text buffer that cannot be committed, located by exercise/set index. Returned by
 * [collectInvalidBuffers], the shared validation gate of [ActiveWorkoutViewModel.finish] and
 * [ActiveWorkoutViewModel.requestExit].
 */
internal data class InvalidBuffer(
    val exerciseIndex: Int,
    val setIndex: Int,
    val message: String,
)

/**
 * Shared duration-target parse used by the commit path ([ActiveWorkoutViewModel]) and the
 * finish/exit validation gate ([collectInvalidBuffers]): null when the range is malformed
 * (mirrors the repository all-or-nothing rule — both bounds, whole seconds within the
 * 1..86 400 s band, min ≤ max). Pure function → JVM-unit-testable (Task 7).
 */
internal fun parseDurationTarget(minText: String, maxText: String): Pair<Int?, Int?> {
    val min = minText.toIntOrNull() ?: return null to null
    val max = maxText.toIntOrNull() ?: return null to null
    if (min !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) return null to null
    if (max !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) return null to null
    if (min > max) return null to null
    return min to max
}

/**
 * Validates every current text buffer with the same rules the debounced commit path uses, so
 * [ActiveWorkoutViewModel.finish] can refuse completion and [ActiveWorkoutViewModel.requestExit]
 * can refuse navigation while uncommittable text is on screen. Empty buffers are valid (they
 * commit null); only unparsable or out-of-range text blocks. Pure function over the UI state —
 * JVM-unit-testable (ARCHITECTURE.md §16.1).
 */
internal fun collectInvalidBuffers(state: ActiveWorkoutUiState): List<InvalidBuffer> {
    val invalid = mutableListOf<InvalidBuffer>()
    state.exercises.forEachIndexed { exerciseIndex, exercise ->
        exercise.sets.forEachIndexed { setIndex, set ->
            val label = "${exercise.name} · ${set.label}"
            when (val weightProblem = parseWeightText(set.weightText, set.displayUnit)) {
                is WeightParse.Invalid ->
                    invalid += InvalidBuffer(exerciseIndex, setIndex, "$label: ${weightProblem.message}")
                else -> Unit
            }
            when (val repsProblem = parseIntText(set.repsText, "Reps")) {
                is IntParse.Invalid ->
                    invalid += InvalidBuffer(exerciseIndex, setIndex, "$label: ${repsProblem.message}")
                else -> Unit
            }
            // Duration buffer (Task 7): whole seconds in the 1..86 400 s band (mirrors
            // persistDuration).
            when (val durationProblem = parseDurationText(set.durationText)) {
                is DurationParse.Invalid ->
                    invalid += InvalidBuffer(exerciseIndex, setIndex, "$label: ${durationProblem.message}")
                else -> Unit
            }
            // Target range: all-or-nothing, whole numbers ≥ 0, min ≤ max (mirrors persistTarget).
            val minText = set.targetMinText.trim()
            val maxText = set.targetMaxText.trim()
            if (minText.isNotEmpty() || maxText.isNotEmpty()) {
                val min = minText.toIntOrNull()
                val max = maxText.toIntOrNull()
                val targetProblem = when {
                    min == null || max == null -> "Target reps need a whole number in both boxes"
                    min < 0 || max < 0 -> "Target reps must be 0 or more"
                    min > max -> "Target minimum must not exceed maximum"
                    else -> null
                }
                if (targetProblem != null) {
                    invalid += InvalidBuffer(exerciseIndex, setIndex, "$label: $targetProblem")
                }
            }
            // Target DURATION range (Task 7): all-or-nothing, whole seconds within the band,
            // min ≤ max (mirrors persistTargetDuration).
            val durMinText = set.targetDurationMinText.trim()
            val durMaxText = set.targetDurationMaxText.trim()
            if (durMinText.isNotEmpty() || durMaxText.isNotEmpty()) {
                val (min, max) = parseDurationTarget(durMinText, durMaxText)
                if (min == null || max == null) {
                    invalid += InvalidBuffer(
                        exerciseIndex,
                        setIndex,
                        "$label: Target duration needs a whole number of seconds in both " +
                            "boxes, within $MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS, " +
                            "minimum not above maximum",
                    )
                }
            }
            // RIR: whole number 0..MAX_RIR (mirrors persistRir).
            val rirText = set.rirText.trim()
            if (rirText.isNotEmpty()) {
                val rir = rirText.toIntOrNull()
                if (rir == null || rir !in 0..MAX_RIR) {
                    invalid += InvalidBuffer(
                        exerciseIndex,
                        setIndex,
                        "$label: RIR must be a whole number from 0 to $MAX_RIR",
                    )
                }
            }
        }
    }
    return invalid
}

/**
 * One VALID, still-uncommitted weight text edit. [canonicalKg] is the exact kilogram value the
 * user typed, captured at entry time; [version] is the monotonic edit identity so a commit may
 * only retire the entry whose version matches the edit it actually committed.
 */
private class PendingWeightEdit(val version: Long, val canonicalKg: Double)

/**
 * One VALID, still-uncommitted duration text edit — the duration analogue of
 * [PendingWeightEdit], with the same edit-identity contract.
 */
private class PendingDurationEdit(val version: Long, val seconds: Int)

/** Shared throw for the flush path when a duration target buffer is malformed mid-flight. */
private fun throwIfNullOrEmptyDurationTarget(min: Int?, max: Int?) {
    if (min == null || max == null) {
        throw IllegalStateException(
            "Target duration needs a whole number of seconds in both boxes",
        )
    }
}

/**
 * Maps a stored set row onto its view model, seeding the text buffers from the stored values
 * in the row's OWN unit (legacy null-unit rows fall back to the global preference). The row's
 * status indicator state is DERIVED from the committed values under the session snapshot.
 * [preserved] supplies the buffers of the previous screen state; a buffer is kept ONLY while
 * [editedFields] says the field has an uncommitted edit, and [onReconciled] retires a marker
 * once the buffer equals the stored rendering.
 */
private fun SetEntry.toSetUi(
    label: String,
    snapshot: SessionExercise,
    allowsWeight: Boolean,
    showsReps: Boolean,
    showsDuration: Boolean,
    weightLabel: String,
    weightUnit: WeightUnit,
    preserved: WorkoutSetUi?,
    editedFields: Set<SetTextField>,
    onReconciled: (SetTextField) -> Unit,
): WorkoutSetUi {
    val p = preserved
    fun buf(field: SetTextField, preservedText: String?, storedText: String): String =
        resolveSetFieldText(preservedText, field in editedFields, storedText)
            .also { if (field in editedFields && !it.stillUncommitted) onReconciled(field) }
            .text
    return WorkoutSetUi(
        setId = setId,
        setNumber = setNumber,
        label = label,
        weightText = buf(SetTextField.WEIGHT, p?.weightText, formatEntryWeightForInput(weightKg, this.weightUnit, weightUnit).orEmpty()),
        repsText = buf(SetTextField.REPS, p?.repsText, actualReps?.toString().orEmpty()),
        durationText = buf(SetTextField.DURATION, p?.durationText, actualDurationSeconds?.toString().orEmpty()),
        targetMinText = buf(SetTextField.TARGET_MIN, p?.targetMinText, targetRepMin?.toString().orEmpty()),
        targetMaxText = buf(SetTextField.TARGET_MAX, p?.targetMaxText, targetRepMax?.toString().orEmpty()),
        targetDurationMinText = buf(SetTextField.TARGET_DURATION_MIN, p?.targetDurationMinText, targetDurationMinSeconds?.toString().orEmpty()),
        targetDurationMaxText = buf(SetTextField.TARGET_DURATION_MAX, p?.targetDurationMaxText, targetDurationMaxSeconds?.toString().orEmpty()),
        rirText = buf(SetTextField.RIR, p?.rirText, rir?.toString().orEmpty()),
    weightKg = weightKg,
    weightUnit = this.weightUnit,
    displayUnit = displayUnitFor(this.weightUnit, weightUnit),
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    actualDurationSeconds = actualDurationSeconds,
    targetDurationMinSeconds = targetDurationMinSeconds,
    targetDurationMaxSeconds = targetDurationMaxSeconds,
    rir = rir,
    isWarmup = isWarmup,
    outcome = setOutcome(this, snapshot),
    allowsWeight = allowsWeight,
    showsReps = showsReps,
    showsDuration = showsDuration,
    weightLabel = weightLabel,
    inputError = null,
)
}