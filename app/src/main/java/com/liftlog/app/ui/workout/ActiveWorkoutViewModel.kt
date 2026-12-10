package com.liftlog.app.ui.workout

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.data.repo.SessionRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.PreviousPerformance
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.WorkoutSummary
import com.liftlog.app.domain.model.allowsExternalWeight
import com.liftlog.app.domain.model.canonicalWeightValue
import com.liftlog.app.domain.model.showsDuration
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
    val weightText: String,
    val repsText: String,
    /** Duration entry buffer — plain integer seconds (Task 7; canonical value, never m:ss). */
    val durationText: String,
    val targetMinText: String,
    val targetMaxText: String,
    /** Target DURATION range buffers (seconds; all-or-nothing, Task 7). */
    val targetDurationMinText: String,
    val targetDurationMaxText: String,
    val rirText: String,
    /** Committed values — what the database currently holds. */
    val weightKg: Double?,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val actualDurationSeconds: Int?,
    val targetDurationMinSeconds: Int?,
    val targetDurationMaxSeconds: Int?,
    val rir: Int?,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val allowsWeight: Boolean,
    val showsReps: Boolean,
    /** Task 7: whether this set records a duration channel (measurement snapshot). */
    val showsDuration: Boolean,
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
    /**
     * The governing configuration of this block comes from the session exercise's IMMUTABLE
     * SNAPSHOTS (Task 7, plan §24A.5) — never from the current library exercise, so a later
     * exercise-library edit can never change what this session records or how its weights are
     * labelled and interpreted.
     */
    val measurementMode: MeasurementMode,
    val loadMode: LoadMode,
    val weightConvention: WeightConvention,
    val allowsWeight: Boolean,
    val showsReps: Boolean,
    val showsDuration: Boolean,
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
     * An exit is flushing pending edits before the screen pops (Task 5 corrective pass).
     * While true the editor is **read-only** (Task 5 corrective follow-up): the screen disables
     * every input/mutation control and every input/mutation callback is rejected here, so an
     * edit typed during the flush can never schedule a NEW debounce job after the cancellation
     * below — such a job could be cleared by the navigation before it fired, silently losing
     * the edit. A failed flush restores editability with every buffer intact (correct/retry).
     */
    val isExiting: Boolean = false,
    /** Load failure (including the RecoveryRequired database state, ARCHITECTURE.md §9.2). */
    val errorMessage: String? = null,
    /**
     * The user's kg/lb display preference (Task 6, KI-8). Weight TEXT buffers hold values in
     * this unit; storage stays canonical kilograms — conversion happens only here at the UI
     * boundary through the shared [com.liftlog.app.domain.model] implementations.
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
 * would drop (Task 5 corrective follow-up).
 *
 * Completion is always explicit: entering a load or reps never marks a set complete, and
 * toggling completion updates only that set.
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
     * Buffered one-shot snackbar events (KI-11 fix, Task 5 final polish; made lifecycle-correct
     * in the Task 5 final corrective pass). The previous design kept the text in state
     * (`message`/`saveErrorMessage`) and the screen consumed it inside a `LaunchedEffect` keyed
     * on it — the consume re-keyed the effect and CANCELLED the suspended `showSnackbar`
     * (material3 removes the snackbar when its caller is cancelled), so save errors, the
     * blocked-exit message, and confirmations were effectively invisible.
     *
     * The event stream is a `SharedFlow` with `replay = 0` — NOT the unlimited `Channel` the
     * first KI-11 fix used. The channel outlived the screen: switching tabs keeps this
     * ViewModel on the nav back stack while its composable is gone, so messages emitted in that
     * window stayed buffered and could resurface when the user returned. With `replay = 0` an
     * emission with no active subscriber is simply not retained — exactly the desired staleness
     * boundary — while the finite [SNACKBAR_BUFFER_CAPACITY] plus [BufferOverflow.SUSPEND] still
     * queues ordinary bursts in order when the screen's collector is temporarily busy with a
     * suspended `showSnackbar` (never silently dropping an event the way a full `tryEmit` would).
     */
    private val snackbarEvents = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = SNACKBAR_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.SUSPEND,
    )

    /** Screen-side view of [snackbarEvents]: one event per snackbar, in emission order. */
    val snackbarMessages: Flow<String> = snackbarEvents.asSharedFlow()

    private val commitJobs = mutableMapOf<String, Job>()

    /**
     * Canonical kilogram value of each VALID, still-uncommitted weight buffer, keyed by setId
     * (Task 6 corrective pass; lifecycle completed by the Task 6 final corrective pass).
     *
     * An entry represents a GENUINELY UNCOMMITTED edit and nothing else. [onWeightTextChange]
     * is the only writer of new entries (updated on every valid edit, removed on empty/invalid
     * text); [load] prunes entries for sets that no longer exist. Every reader — the debounced
     * commit, the finish/exit flush, and the kg/lb transition ([applyWeightUnit]) — prefers this
     * exact value over re-parsing the display-rounded buffer text, so a unit transition never
     * bakes display rounding into a persisted value and a debounce job firing after the
     * transition persists the kilograms typed in the OLD unit.
     *
     * Lifecycle close (Task 6 final corrective pass): an entry is RETIRED as soon as its edit is
     * no longer pending — a successful text commit removes the entry it committed (only when it
     * is still that same edit — see [PendingWeightEdit.version]), the weight stepper removes it
     * when its write succeeds AND no NEWER edit arrived while the stepper write was suspended
     * (a newer entry owns a higher identity and survives — see [adjustWeight]), and a successful
     * finish/exit flush clears everything (every buffer has been written through). A FAILED commit or flush keeps the entries: the user's edit is
     * never silently discarded.
     */
    private val pendingWeightKg = mutableMapOf<String, PendingWeightEdit>()

    /**
     * Monotonic edit-identity counter for [pendingWeightKg] (Task 6 final corrective pass).
     * Only touched from the main dispatcher — [onWeightTextChange] runs on the caller (main)
     * thread and every coroutine here lives in [viewModelScope] — so no extra synchronization
     * is needed beyond [writeMutex].
     */
    private var pendingWeightVersion = 0L

    /**
     * Seconds value of each VALID, still-uncommitted duration buffer, keyed by setId (Task 7
     * corrective pass — the duration-channel analogue of [pendingWeightKg]). [onDurationTextChange]
     * writes an entry on every valid edit (removed on empty/invalid text), a successful debounced
     * commit retires the entry it committed (only while it is still that same edit), a successful
     * finish/exit flush clears everything, and a failed write keeps the entry — the user's edit
     * is never silently discarded.
     *
     * This map is ONLY about persistable values. It is NOT the stepper's race-detection signal:
     * the entry's ABSENCE proves nothing about whether a newer text edit arrived (an empty or
     * invalid edit removes it), so the duration stepper compares per-set text-edit identities
     * from [durationEditTextVersions] instead (Task 7 follow-up corrective pass).
     */
    private val pendingDurationSeconds = mutableMapOf<String, PendingDurationEdit>()

    /**
     * Monotonic edit-identity counter for duration text edits (same main-thread-only contract
     * as [pendingWeightVersion]).
     */
    private var pendingDurationVersion = 0L

    /**
     * Per-set TEXT-edit identity (Task 7 follow-up corrective pass): the last value of
     * [pendingDurationVersion] this set's duration buffer received — advanced on EVERY user
     * duration text change, valid, invalid, or empty alike. This is the identity the duration
     * stepper captures at operation start and re-checks after its write: only an UNCHANGED
     * identity (no text edit happened while the write was suspended) lets the callback
     * re-render the buffer. Deliberately separate from [pendingDurationSeconds] — a valid
     * entry's removal (empty/invalid text, a successful commit, or a retired stepper edit) is
     * never interpreted as "no newer edit arrived". Entries are pruned only when a set is
     * structurally removed or the owning ViewModel/session is discarded — never when the buffer
     * becomes empty or invalid, never on a successful commit, and never when a debounce job
     * completes.
     */
    private val durationEditTextVersions = mutableMapOf<String, Long>()

    /**
     * Serializes every database write. Each field edit is a read-modify-write of one set row, so
     * two commits landing at once (for example target range + RIR from the details sheet) would
     * otherwise let the later write resurrect the earlier row's values — a lost update.
     */
    private val writeMutex = Mutex()

    /**
     * The editor is read-only while the exit flush is in flight (Task 5 corrective follow-up).
     * [requestExit] cancels the pending debounce jobs, so an edit accepted during the flush
     * would schedule a NEW job that navigation could clear before it fires — silently losing
     * the edit. Every input/mutation callback checks this first: the disabled UI controls
     * ([ActiveWorkoutUiState.isExiting]) are the first line of defense, this guard covers
     * callbacks already queued or invoked from somewhere else.
     */
    private val isEditorLocked: Boolean get() = _state.value.isExiting

    init {
        // Task 6 (KI-8): follow the kg/lb preference. Switching units never rewrites a stored
        // value — it only re-renders the weight buffers and labels in the new display unit. The
        // collector is sequential and [applyWeightUnit] suspends, so rapid consecutive preference
        // changes are processed one transition at a time, each converging on the latest value.
        viewModelScope.launch {
            settingsRepository.weightUnit.collect { applyWeightUnit(it) }
        }
    }

    /**
     * Re-renders every weight buffer and weight label in the newly selected unit — race-safely
     * (Task 6 corrective pass). The transition is ONE atomic state merge under [writeMutex], the
     * same mutex that serializes every debounced/IME weight commit, so no commit callback can ever
     * observe old-unit text paired with the new unit (or vice versa): a job already running
     * completes with a consistent old (text, unit) pair, and a job queued behind the transition
     * sees the converted text with the new unit. [load]'s state merge holds the same mutex, so a
     * unit change can never interleave with a reload mid-build and leave old-unit buffers under a
     * new-unit label.
     *
     * Per-set buffer conversion (a display-only transition — stored rows, set identity,
     * repetitions, targets, RIR, flags, and timestamps are never touched):
     * - A valid pending edit ([pendingWeightKg]) is re-rendered from its EXACT canonical kilogram
     *   value, never from display-rounded text and never replaced by the last stored value.
     * - An untouched buffer (text still equals the stored representation in the old unit) is
     *   re-rendered directly from the stored value — no round-trip through display precision.
     * - Empty or invalid/incomplete buffers keep their text AND their inline validation state
     *   ([WorkoutSetUi.inputError]) untouched — a unit change never silently discards them and
     *   never replaces them with the stored value.
     *
     * Committed values are always already persisted and are never altered: storage stays canonical,
     * unrounded kilograms in every unit.
     */
    private suspend fun applyWeightUnit(unit: WeightUnit) {
        if (_state.value.weightUnit == unit) return
        writeMutex.withLock {
            _state.update { current ->
                // Re-checked inside the mutex: the transition is a pure state merge, so rapid
                // consecutive changes (KG→LB→KG) apply deterministically, one at a time, each
                // starting from the state the previous one produced.
                if (current.weightUnit == unit) return@update current
                val oldUnit = current.weightUnit
                current.copy(
                    weightUnit = unit,
                    exercises = current.exercises.map { exercise ->
                        // Label from the session snapshots (Task 7) — never the library row.
                        val exerciseLabel = weightInputLabelFor(
                            exercise.loadMode,
                            exercise.weightConvention,
                            unit,
                        )
                        exercise.copy(
                            weightLabel = exerciseLabel,
                            sets = exercise.sets.map { set ->
                                if (!set.allowsWeight) set
                                else set.copy(weightText = convertWeightText(set, oldUnit, unit))
                            },
                        )
                    },
                )
            }
        }
    }

    /**
     * Converts one weight buffer's text from [from] to [to] without ever losing information:
     * the exact pending canonical value wins, then the stored value (untouched buffer), and
     * otherwise the text is returned verbatim (empty or invalid buffers survive the transition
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
            // loading state: autosave and every mutation end with a reload, and blanking the
            // whole workout there flashed the screen and reset the list's scroll position after
            // each debounced commit (found while re-verifying the Task 4 corrective fixes — it
            // also made UI tests race a node-less window after every structural change). Only
            // the first load of a session shows the loading state.
            val isRefresh = _state.value.sessionId == sessionId && !_state.value.isLoading
            if (!isRefresh) {
                _state.update { it.copy(isLoading = true, errorMessage = null) }
            }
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
                // All remaining database reads are hoisted ABOVE the state merge: MutableStateFlow
                // .update is a CAS-retry loop over a non-suspend lambda, so suspend repository
                // calls inside it could re-run the queries on contention (redundant work, and
                // on cancellation a query completing after the coroutine is gone surfaces as an
                // uncaught executor error). What remains below is a pure state merge.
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
                // The merge runs under [writeMutex] — the same mutex the kg/lb transition holds
                // (Task 6 corrective pass): a unit change can never interleave between these
                // reads and the merge, so buffers can never be formatted in the old unit while
                // the state already carries the new one (the transition would then find nothing
                // left to convert and old-unit text would sit under a new-unit label).
                writeMutex.withLock {
                    // The preservation snapshot is captured HERE — inside the mutex, immediately
                    // before the merge — not up with the reads above (Task 6 final corrective
                    // pass): a snapshot taken before suspending reads is STALE by construction —
                    // a reload still in flight when the weight stepper writes its persisted value
                    // would capture the pre-stepper buffer text, then merge it over the stepper's
                    // refreshed text AFTER the mutex handoff, silently reverting the field to the
                    // older value (which the finish/exit flush would then persist). Capturing the
                    // snapshot under the same mutex that serializes every writer linearizes
                    // preservation with the merge: a reload can only ever preserve buffers that
                    // are current AT MERGE TIME. The captures are pure state reads (no suspend),
                    // so the merge below stays CAS-safe.
                    val preservedText = _state.value.exercises
                        .flatMap { exercise -> exercise.sets }
                        .associateBy { it.setId }
                    // In-flight note buffers survive a reload exactly like the set-field buffers
                    // above: every persisted set field triggers a reload, and without this the
                    // reload would reset an unsaved exercise/session note to the stored value and
                    // the note's own debounced commit would then persist the reset (found by the
                    // Task 4 corrective UI test on API 31 — a latent buffer-loss defect since the
                    // buffer preservation originally covered set fields only).
                    val preservedExerciseNotes = _state.value.exercises
                        .associate { it.sessionExerciseId to it.notesText }
                    val previousSessionId = _state.value.sessionId
                    val preservedSessionNotes = _state.value.sessionNotesText
                    val weightUnit = _state.value.weightUnit
                    // Task 7 (plan §24A.5): the per-block input/label configuration comes from
                    // the session exercise's IMMUTABLE SNAPSHOTS — never from the current library
                    // exercise row, so a library edit can never change what this session records.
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
                        WorkoutExerciseUi(
                            sessionExerciseId = sessionExercise.sessionExerciseId,
                            exerciseId = sessionExercise.exerciseId,
                            name = exercise?.name ?: "Unknown exercise",
                            isArchived = exercise?.isArchived == true,
                            notesText = preservedExerciseNotes[sessionExercise.sessionExerciseId]
                                ?: sessionExercise.notes.orEmpty(),
                            sets = storedSets[sessionExercise.sessionExerciseId].orEmpty()
                                .map { row ->
                                    row.toSetUi(
                                        allowsWeight = allowsWeight,
                                        showsReps = showsReps,
                                        showsDuration = showsDuration,
                                        weightLabel = weightLabel,
                                        weightUnit = weightUnit,
                                        preserved = preservedText[row.setId],
                                    )
                                },
                            previous = previousPerformances[sessionExercise.sessionExerciseId],
                            measurementMode = sessionExercise.measurementMode,
                            loadMode = sessionExercise.loadMode,
                            weightConvention = sessionExercise.weightConvention,
                            allowsWeight = allowsWeight,
                            showsReps = showsReps,
                            showsDuration = showsDuration,
                            weightLabel = weightLabel,
                        )
                    }
                    // Prune pending canonical weights, pending duration edits, AND per-set
                    // duration text-edit identities for sets that no longer exist (removed
                    // structurally since the last load); every loaded set keeps its entries.
                    val liveSetIds = blocks
                        .flatMap { exercise -> exercise.sets }
                        .map { it.setId }
                        .toSet()
                    pendingWeightKg.keys.retainAll(liveSetIds)
                    pendingDurationSeconds.keys.retainAll(liveSetIds)
                    durationEditTextVersions.keys.retainAll(liveSetIds)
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

    /** Removes the exercise row from the session; the library exercise itself is untouched. */
    fun removeExercise(index: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(index) ?: return
        runMutation("Could not remove the exercise") {
            sessionRepository.deleteExercise(exercise.sessionExerciseId)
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

    fun removeSet(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val exercise = _state.value.exercises.getOrNull(exerciseIndex) ?: return
        val set = exercise.sets.getOrNull(setIndex) ?: return
        runMutation("Could not remove the set") {
            sessionRepository.removeSet(exercise.sessionExerciseId, set.setId)
        }
    }

    fun moveSet(exerciseIndex: Int, setIndex: Int, delta: Int) {
        if (isEditorLocked) return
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
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) { it.copy(weightText = value, inputError = null) }
        val set = setAt(exerciseIndex, setIndex) ?: return
        // Track the EXACT canonical kilogram value of a valid pending edit (Task 6 corrective
        // pass): the kg/lb transition re-renders the buffer from this value, and both the
        // debounced commit and the finish/exit flush prefer it over re-parsing the
        // display-rounded text. Empty/invalid text removes the entry — such buffers are never
        // converted or persisted by a unit change.
        val unit = _state.value.weightUnit
        when (val parsed = parseWeightText(value, unit)) {
            // Each valid edit gets a FRESH identity (Task 6 final corrective pass): a commit
            // that finishes afterwards may only retire its OWN entry, never a newer edit's.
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

    fun onRepsTextChange(exerciseIndex: Int, setIndex: Int, value: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) { it.copy(repsText = value, inputError = null) }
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
        val set = setAt(exerciseIndex, setIndex) ?: return
        // EVERY duration text edit gets a FRESH text-edit identity — valid, invalid, or empty
        // alike (Task 7 follow-up corrective pass): this identity is the duration stepper's
        // race-detection signal, and a newer INVALID or EMPTY edit must own it exactly like a
        // newer valid one. The valid-value map below is separate and holds only persistable
        // edits: its removal on empty/invalid text (or a successful commit) is never read as
        // proof that no newer edit arrived.
        val editVersion = ++pendingDurationVersion
        durationEditTextVersions[set.setId] = editVersion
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

    /**
     * Duration stepper (±[DURATION_STEP] seconds) — the duration-channel analogue of
     * [adjustWeight] (Task 7 corrective pass).
     *
     * Base selection (defect 1): the stepper's base is the user's VALID TYPED duration buffer
     * when one exists — a pending typed edit is never ignored in favor of the persisted value —
     * then the stored value, then the same safe zero fallback, with the existing 1..86 400 s
     * bounds applied to the stepped result. An empty or invalid buffer is NEVER silently
     * accepted as a valid duration: it falls through to the stored value (the buffer stays on
     * screen untouched and keeps blocking finish/exit through the existing validation gate).
     *
     * Stepper-vs-newer-edit race (defect 2, extended by the Task 7 follow-up corrective pass):
     * the per-set TEXT-EDIT identity AND the typed base are captured synchronously BEFORE any
     * suspension, so ANY newer duration text edit entered while the write is suspended — valid,
     * invalid, or empty alike ([durationEditTextVersions] only ever increases) — survives: its
     * buffer is preserved exactly as entered, its pending commit (if any) is not cancelled or
     * retired, and its own debounce job (or the finish/exit flush) commits its value. Checking
     * the VALID-entry map instead was insufficient: an empty/invalid newer edit REMOVES the
     * entry, which the original comparison read as "no newer edit arrived" and overwrote.
     * [onWritten] re-renders the buffer from the persisted value ONLY when the text-edit
     * identity is still EXACTLY the captured one (text equality is never the check); a FAILED
     * write never reaches [onWritten], so neither text nor pending state is touched by a
     * failure.
     */
    fun adjustDuration(exerciseIndex: Int, setIndex: Int, delta: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitJobs.remove(durationKey(set.setId))?.cancel()
        // Text-edit identity and typed base captured BEFORE the suspending repository work
        // (synchronous, main thread). The identity comes from [durationEditTextVersions] —
        // advanced on EVERY text edit, invalid or empty included — never from the valid-entry
        // map, whose absence says nothing about newer edits (Task 7 follow-up corrective
        // pass). Versions only increase, so "unchanged" at [onWritten] time is exactly "no
        // text edit arrived while the write was suspended".
        val consumedEditVersion = durationEditTextVersions[set.setId] ?: 0L
        val typedBase = parseDurationText(set.durationText)
        mutateSet(
            set.setId,
            "duration",
            onWritten = { saved ->
                // The stepper may only re-render its buffer if NO text edit arrived while the
                // write was suspended: the per-set text-edit identity is EXACTLY the one
                // captured at operation start. A newer edit — valid, invalid, or empty — keeps
                // its buffer verbatim and its pending commit untouched; it commits its own
                // value through its debounce job or the finish/exit flush. Otherwise retire
                // the consumed valid entry and re-render the buffer from the persisted value
                // (an entry retired mid-flight by its own already-succeeding commit still
                // supersedes: the identity is unchanged, so there is nothing newer to protect).
                if ((durationEditTextVersions[set.setId] ?: 0L) == consumedEditVersion) {
                    pendingDurationSeconds.remove(set.setId)
                    updateSetText(exerciseIndex, setIndex) {
                        it.copy(
                            durationText = saved.actualDurationSeconds?.toString().orEmpty(),
                            inputError = null,
                        )
                    }
                }
            },
        ) { row ->
            // The typed base was captured at operation start (never re-read here — a newer edit
            // entered mid-flight must not be double-counted by a stepper that did not consume
            // it); the stored row is still re-read under [writeMutex] so a stale in-memory copy
            // never wins.
            val base = when {
                typedBase is DurationParse.Valid -> typedBase.value
                row.actualDurationSeconds != null -> row.actualDurationSeconds
                else -> 0
            }
            row.copy(
                actualDurationSeconds =
                    (base + delta).coerceIn(MIN_DURATION_SECONDS, MAX_DURATION_SECONDS),
            )
        }
    }

    /** Target DURATION range buffers (seconds) — the details sheet's channel, Task 7. */
    fun onTargetDurationTextChange(exerciseIndex: Int, setIndex: Int, min: String, max: String) {
        if (isEditorLocked) return
        updateSetText(exerciseIndex, setIndex) {
            it.copy(targetDurationMinText = min, targetDurationMaxText = max, inputError = null)
        }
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
        val set = setAt(exerciseIndex, setIndex) ?: return
        scheduleCommit(rirKey(set.setId)) { persistRir(exerciseIndex, setIndex) }
    }

    fun commitRir(exerciseIndex: Int, setIndex: Int) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitNow(rirKey(set.setId)) { persistRir(exerciseIndex, setIndex) }
    }

    /**
     * Weight stepper: steps the stored value (converted to the display unit), or the entered
     * display-unit value when it parses. [delta] is in the SELECTED DISPLAY UNIT — the screen
     * passes ±[weightStep] (2.5 kg / 5 lb); storage receives the canonical-kilogram result.
     *
     * The stepper CONSUMES the set's weight buffer (Task 6 final corrective pass): the entered
     * text — when it parses — is the stepper's base and the stepped value is persisted at once,
     * so any debounced text job for this set is cancelled here and the pending canonical entry
     * is retired when the write succeeds. On success the text buffer is also re-rendered from
     * the value just persisted, so the field never shows a stale representation of the set's
     * weight: a later commit, unit transition, or finish/exit flush re-derives from the stored
     * value instead of resurrecting the absorbed text edit.
     *
     * Stepper-vs-newer-edit race (Task 6 final corrective pass, defect 2): [mutateSet] performs
     * suspending repository work BEFORE [mutateSet]'s `onWritten` runs, and the editor stays
     * interactive the whole time — a NEW valid text edit can be entered while the stepper write
     * is suspended. The stepper may therefore consume only the pending identity that existed
     * when the operation BEGAN: that identity is captured synchronously here, before any
     * suspension, and [onWritten] retires the entry and re-renders the buffer UNLESS a NEWER
     * identity is present — versions only increase, so "current > captured" is exactly "a newer
     * edit arrived mid-flight". A newer edit entered mid-flight owns a newer identity (or a
     * brand-new entry where there was none at operation start) and survives untouched — its own
     * debounce job (or the finish/exit flush) then writes the newer value. An entry retired
     * mid-flight by its own succeeding commit is NOT a newer edit — the stepper's write
     * supersedes it and the buffer is re-rendered as usual. A failed write never reaches
     * `onWritten`, so a pending edit is never discarded by a failure either.
     */
    fun adjustWeight(exerciseIndex: Int, setIndex: Int, delta: Double) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        commitJobs.remove(weightKey(set.setId))?.cancel()
        // Identity captured BEFORE the suspending repository work (synchronous, main thread).
        // [NO_PENDING_WEIGHT_EDIT] stands for "no pending edit when this stepper operation
        // began" — deliberately distinguishable from an entry created WHILE the operation is
        // suspended, so the comparison in `onWritten` can tell "nothing newer arrived" from
        // "a newer edit did arrive". Versions only ever increase, so "current > captured"
        // is EXACTLY the signature of a newer edit entered after the capture.
        val consumedVersion = pendingWeightKg[set.setId]?.version ?: NO_PENDING_WEIGHT_EDIT
        mutateSet(
            set.setId,
            "weight",
            onWritten = { saved ->
                // The stepper may only consume the edit it started with: if a NEWER text edit
                // arrived while this write was suspended (a newer identity — or a fresh entry
                // where the capture saw none), neither the pending entry nor the text buffer
                // is touched here — the newer edit commits its own canonical value through its
                // debounce job or the finish/exit flush. Otherwise the ordinary behavior is
                // unchanged: retire the consumed entry and re-render the buffer from the
                // persisted value. "Otherwise" includes an entry that was RETIRED MID-FLIGHT
                // by its own (already-succeeding) text commit — the stepper's write supersedes
                // it, so the buffer must still be re-rendered from the stepper's persisted
                // value (equality would wrongly treat that retired entry as "untouched" and
                // let the stale text survive into the finish/exit flush).
                val currentVersion = pendingWeightKg[set.setId]?.version ?: NO_PENDING_WEIGHT_EDIT
                if (currentVersion <= consumedVersion) {
                    pendingWeightKg.remove(set.setId)
                    updateSetText(exerciseIndex, setIndex) {
                        it.copy(
                            // Formatted in the unit current under the write mutex — the same
                            // unit the transform above just used.
                            weightText = formatWeightForInput(
                                saved.weightKg, _state.value.weightUnit,
                            ),
                            inputError = null,
                        )
                    }
                }
            },
        ) { row ->
            // Unit AND buffer text are read here — under [writeMutex], together with the row
            // read-modify-write — so a kg/lb transition queued behind this write can never pair
            // old-unit buffer text with the new unit (Task 6 corrective pass invariant).
            val unit = _state.value.weightUnit
            val currentText = _state.value.exercises
                .getOrNull(exerciseIndex)?.sets?.getOrNull(setIndex)?.weightText
                ?: set.weightText
            val base = stepperBase(row.weightKg, currentText, unit) ?: 0.0
            row.copy(weightKg = canonicalWeightValue((base + delta).coerceAtLeast(0.0), unit))
        }
    }

    fun adjustReps(exerciseIndex: Int, setIndex: Int, delta: Int) {
        if (isEditorLocked) return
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
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        mutateSet(set.setId, "warm-up flag") { row -> row.copy(isWarmup = value) }
    }

    /**
     * Explicit completion toggle — the only way a set becomes complete (plan §7.2/§7.3). It
     * updates that one set and nothing else.
     */
    fun toggleComplete(exerciseIndex: Int, setIndex: Int, value: Boolean) {
        if (isEditorLocked) return
        val set = setAt(exerciseIndex, setIndex) ?: return
        mutateSet(set.setId, "completion") { row -> row.copy(isCompleted = value) }
    }

    // ---- finishing ----

    /**
     * Finishes the workout deliberately: stores `completed_at` in UTC milliseconds, keeps every
     * set exactly as logged (incomplete sets stay incomplete), and shows the summary (plan §7.4).
     * Editing afterwards is available through [resumeEditing], which never reopens the session or
     * rewrites its completion timestamp.
     *
     * Corrective review Finding B: completion is only allowed once **every** current text buffer
     * has been written through. A buffer holding text that cannot be parsed blocks completion
     * with an actionable message and stays on screen — it is never silently discarded at finish
     * time (clearing the field is the explicit discard: an empty buffer commits null). Pending
     * debounced jobs are cancelled and every buffer is committed synchronously under the write
     * mutex before `completed_at` is set, so leaving the screen or clearing this ViewModel can
     * never drop a last edit, and the mutex is never held while waiting on a job that needs it.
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
     * Safe-exit path for the editor (Task 5 corrective pass). Every way of leaving this screen —
     * the completed-session Done button, the top-bar back, the summary's Done, and the
     * system/gesture back — routes through here, so exiting can never discard typed input:
     * pending debounced jobs are cancelled, every current text buffer (session notes, exercise
     * notes, weight, reps, target range, RIR) is flushed through the SAME [flushAllBuffers] the
     * finish flow uses — writes serialize under [writeMutex], and a completed session's fields
     * go through the historical-edit boundary, so identity, `started_at`, `completed_at`,
     * provenance, and creation timestamps stay frozen — and [onExited] (the actual navigation)
     * runs only after every write succeeds.
     *
     * Uncommittable text blocks the exit exactly like [finish] does: the offending fields are
     * marked inline, an actionable message is shown, and the buffers stay on screen until
     * corrected or cleared. A flush failure likewise keeps the user in the editor with the
     * entered text intact and the error surfaced — and restores editability, so the user can
     * correct or retry. Before the first load completes (or after a load failure) there is
     * nothing to flush, so the exit proceeds immediately — the user is never trapped on a
     * broken screen.
     *
     * While the flush runs the editor is **read-only** (Task 5 corrective follow-up): the job
     * cancellation above only stops edits that were already scheduled — an edit accepted during
     * the flush would schedule a NEW debounce job that navigation could clear before it fired,
     * silently losing the edit. So [ActiveWorkoutUiState.isExiting] locks the editor: the
     * screen disables every input/mutation control, and every input/mutation callback (plus
     * [finish]) is rejected here as the second line of defense for callbacks already queued or
     * invoked elsewhere. Exit routes (Done/Back) deliberately stay active — they re-enter this
     * guarded method, which is idempotent while `isExiting` is true.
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
     * Test-only seam (instrumentation; never called by production code — the same role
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
     * values, so a test can assert the pending-edit lifecycle directly (retired by a successful
     * commit or stepper write, kept while an edit is genuinely uncommitted) instead of inferring
     * it from converged database values.
     */
    internal fun pendingWeightKgForTesting(): Map<String, Double> =
        pendingWeightKg.mapValues { it.value.canonicalKg }

    /**
     * Test-only seam (instrumentation): a snapshot of the currently pending duration edits, so a
     * test can assert the pending-duration lifecycle directly (retired by a successful commit or
     * stepper write, kept while an edit is genuinely uncommitted) — the duration analogue of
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
     * [BufferOverflow.SUSPEND] policy backs the producer up when the active collector's buffer
     * is full instead of silently dropping the event (the `tryEmit` approach this replaced).
     * With no active subscriber the emission is not retained, so nothing resurfaces after the
     * screen has been left (Task 5 final corrective pass).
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
                    emitSnackbarEvent(error.message ?: failureMessage)
                }
            }
        }
    }

    /**
     * Read-modify-write of one set row: the stored row wins over any stale in-memory copy.
     * [onWritten] runs after a SUCCESSFUL save and before the reload (Task 6 final corrective
     * pass; extended to the duration stepper by the Task 7 corrective pass, then to
     * text-edit-identity comparison by the Task 7 follow-up corrective pass) — the weight and
     * duration steppers use it to retire the consumed pending text edit and re-render the
     * buffer from the value just persisted, but ONLY when no NEWER edit arrived while the
     * operation was suspended: the weight stepper compares pending-entry versions (an entry
     * retired mid-flight by its own succeeding commit still supersedes — see [adjustWeight]),
     * the duration stepper compares the per-set text-edit identity, which also catches newer
     * INVALID or EMPTY edits (see [adjustDuration]).
     * Non-weight mutations (warm-up,
     * completion) pass nothing: a pending weight edit is still a genuinely uncommitted buffer
     * and must survive them.
     */
    private fun mutateSet(
        setId: String,
        label: String,
        onWritten: ((SetEntry) -> Unit)? = null,
        transform: (SetEntry) -> SetEntry,
    ) {
        viewModelScope.launch {
            writeMutex.withLock {
                try {
                    val row = sessionRepository.getSet(setId)
                        ?: throw IllegalArgumentException("Set no longer exists")
                    val saved = sessionRepository.saveSet(transform(row))
                    onWritten?.invoke(saved)
                    reload()
                } catch (error: Exception) {
                    emitSnackbarEvent("Could not save $label: ${error.message ?: "unknown error"}")
                }
            }
        }
    }

    // ---- finish/exit-time flush (corrective review Finding B; Task 5 corrective pass) ----

    /**
     * Marks the offending set fields inline ([WorkoutSetUi.inputError] — persistent UI state,
     * never snackbar-only) and queues one actionable snackbar event, shared by [finish] and
     * [requestExit] so both gates behave identically. The buffers themselves are never modified
     * — correcting or clearing a field is the only way past the gate.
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
     * commit path, but with failures propagating so [finish] can never complete a session with
     * unflushed edits and [requestExit] can never navigate away with unflushed edits. Only rows
     * whose value actually changes are written, so untouched sets keep their timestamps. Must be
     * called while holding [writeMutex]; stored rows are re-read so a stale in-memory copy never
     * wins.
     *
     * Pending-weight lifecycle (Task 6 final corrective pass): the flush commits every buffer,
     * so once ALL writes have succeeded the pending canonical map is cleared — no edit survives
     * as "pending". A flush that throws mid-way leaves the entries in place: the user stays in
     * the editor with the buffers intact and a retry re-flushes the exact canonical values.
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
                val updated = row.withBuffersApplied(set, state.weightUnit)
                if (updated != row) {
                    sessionRepository.saveSet(updated)
                }
            }
        }
        // Every buffer has now been written through successfully: nothing is pending anymore.
        // The per-set duration TEXT-edit identities are deliberately NOT cleared here — a late
        // stepper callback still needs them to detect a newer edit after the flush — they are
        // pruned only when a set is structurally removed or the ViewModel is discarded.
        pendingWeightKg.clear()
        pendingDurationSeconds.clear()
    }

    /**
     * Applies one set's current text buffers onto its stored row. Throws on unparsable text —
     * [finish] pre-validates every buffer, so this only fires if a buffer changed mid-flight,
     * and a failed flush must never be papered over.
     */
    private fun SetEntry.withBuffersApplied(set: WorkoutSetUi, unit: WeightUnit): SetEntry {
        var row = this
        when (val parsed = parseWeightText(set.weightText, unit)) {
            // A valid buffer written through a kg/lb transition commits the EXACT canonical value
            // captured at entry time (Task 6 corrective pass), never a re-parse of the converted
            // display-rounded text.
            is WeightParse.Valid -> row = row.copy(
                weightKg = pendingWeightKg[set.setId]?.canonicalKg
                    ?: canonicalWeightValue(parsed.value, unit),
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
        val unit = _state.value.weightUnit
        when (val parsed = parseWeightText(set.weightText, unit)) {
            is WeightParse.Invalid -> {
                pendingWeightKg.remove(set.setId)
                markInputError(exerciseIndex, setIndex, parsed.message)
            }
            WeightParse.Empty -> {
                pendingWeightKg.remove(set.setId)
                persistRow(row.copy(weightKg = null), "weight")
            }
            // Display-unit entry is converted to canonical kilograms BEFORE persistence (§5.1);
            // the stored value keeps full precision — nothing is rounded into the database. When
            // the buffer carries an exact canonical value captured at entry time (Task 6
            // corrective pass — the buffer may have been re-rendered through a kg/lb transition),
            // that value wins over re-parsing the display-rounded text, so a debounce job firing
            // AFTER a unit change persists the exact kilograms the user typed in the old unit.
            is WeightParse.Valid -> {
                val pending = pendingWeightKg[set.setId]
                val saved = persistRow(
                    row.copy(
                        weightKg = pending?.canonicalKg
                            ?: canonicalWeightValue(parsed.value, unit),
                    ),
                    "weight",
                )
                // Lifecycle close (Task 6 final corrective pass): a SUCCESSFUL commit retires
                // its pending entry, so a later stepper write or flush can never be overridden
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

    /** Duration commit (Task 7): plain seconds within the 1..86 400 s band or cleared to null. */
    /**
     * Duration commit (Task 7): plain seconds within the 1..86 400 s band or cleared to null.
     *
     * Pending-edit lifecycle (Task 7 corrective pass — the duration analogue of
     * [persistWeight]): a SUCCESSFUL commit retires its pending entry, and only when it is
     * still the one this commit consumed — a newer edit entered while this job was running owns
     * a newer identity, and its value must survive. A FAILED commit keeps the entry — the user's
     * edit is never silently lost. Clearing the buffer removes the entry (the explicit discard).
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
     * Target DURATION range commit (Task 7): all-or-nothing like the rep range — both bounds
     * or neither, whole seconds within the same band, min ≤ max (§24A.5).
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

        /** Sentinel identity for "no pending weight edit" in the stepper's version comparison. */
        const val NO_PENDING_WEIGHT_EDIT = -1L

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
            val label = "${exercise.name} · Set ${set.setNumber}"
            when (val weightProblem = parseWeightText(set.weightText, state.weightUnit)) {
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
 * One VALID, still-uncommitted weight text edit (Task 6 final corrective pass).
 *
 * [canonicalKg] is the exact kilogram value the user typed, captured at entry time. [version]
 * is the per-ViewModel monotonic edit identity assigned when the edit was entered: a commit or
 * flush may only retire the entry whose version matches the edit it actually committed, so an
 * older commit finishing after a newer edit can never clear the newer edit's canonical value.
 */
private class PendingWeightEdit(val version: Long, val canonicalKg: Double)

/**
 * One VALID, still-uncommitted duration text edit (Task 7 corrective pass — the duration
 * analogue of [PendingWeightEdit]). [seconds] is the exact value the user typed (plain integer
 * seconds are canonical — no display rounding exists for this channel). [version] is the
 * per-ViewModel monotonic edit identity (shared counter with the per-set text-edit identities
 * in `durationEditTextVersions`): a commit or flush may only retire the entry whose version
 * matches the edit it actually consumed, so an older commit finishing after a newer edit can
 * never clear the newer edit. The duration STEPPER instead compares the text-edit identities
 * directly (Task 7 follow-up corrective pass) — the valid-entry map alone cannot detect a
 * newer invalid/empty edit, because such an edit REMOVES the entry.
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
 * Maps a stored set row onto its view model, seeding the text buffers from the stored values.
 * [preserved] keeps buffers the user is still typing in so a structural reload cannot swallow
 * uncommitted input.
 */
private fun SetEntry.toSetUi(
    allowsWeight: Boolean,
    showsReps: Boolean,
    showsDuration: Boolean,
    weightLabel: String,
    weightUnit: WeightUnit,
    preserved: WorkoutSetUi?,
): WorkoutSetUi = WorkoutSetUi(
    setId = setId,
    setNumber = setNumber,
    weightText = preserved?.weightText ?: formatWeightForInput(weightKg, weightUnit),
    repsText = preserved?.repsText ?: actualReps?.toString().orEmpty(),
    durationText = preserved?.durationText ?: actualDurationSeconds?.toString().orEmpty(),
    targetMinText = preserved?.targetMinText ?: targetRepMin?.toString().orEmpty(),
    targetMaxText = preserved?.targetMaxText ?: targetRepMax?.toString().orEmpty(),
    targetDurationMinText =
        preserved?.targetDurationMinText ?: targetDurationMinSeconds?.toString().orEmpty(),
    targetDurationMaxText =
        preserved?.targetDurationMaxText ?: targetDurationMaxSeconds?.toString().orEmpty(),
    rirText = preserved?.rirText ?: rir?.toString().orEmpty(),
    weightKg = weightKg,
    actualReps = actualReps,
    targetRepMin = targetRepMin,
    targetRepMax = targetRepMax,
    actualDurationSeconds = actualDurationSeconds,
    targetDurationMinSeconds = targetDurationMinSeconds,
    targetDurationMaxSeconds = targetDurationMaxSeconds,
    rir = rir,
    isWarmup = isWarmup,
    isCompleted = isCompleted,
    allowsWeight = allowsWeight,
    showsReps = showsReps,
    showsDuration = showsDuration,
    weightLabel = weightLabel,
    inputError = null,
)