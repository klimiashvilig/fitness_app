package com.liftlog.app.ui.routines

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.allowsExternalWeight
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.showsReps
import com.liftlog.app.ui.common.RoutineDraft
import com.liftlog.app.ui.common.routineDraftOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One routine-exercise slot as edited on screen (order is the list position; 1-based on save). */
data class RoutineSlotUi(
    /** "" while the slot is not persisted yet; otherwise its stable routine_exercise id. */
    val routineExerciseId: String,
    val exerciseId: String,
    val exerciseName: String,
    val isBuiltIn: Boolean,
    val isArchived: Boolean,
    /**
     * The exercise's CURRENT measurement mode (routine templates resolve the current exercise
     * configuration when a workout starts — Task 7, plan §24A.5). It decides which default
     * channels this slot's defaults sheet offers.
     */
    val measurementMode: MeasurementMode,
    val targetSets: Int,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    /** Routine-slot target duration defaults (seconds; Task 7, plan §24A.4). */
    val defaultDurationMin: Int?,
    val defaultDurationMax: Int?,
    val defaultRestSeconds: Int?,
    /** The slot's per-item "No weights" flag, snapshotted into sessions at workout start. */
    val noWeights: Boolean,
    /** Whether the exercise's BASE load mode allows external weight (the flag is only
     *  offered when it does — same rule as the in-workout toggle). */
    val baseAllowsWeight: Boolean,
)

data class RoutineEditorUiState(
    val isLoading: Boolean = true,
    /** null = create mode; otherwise the routine being edited. */
    val routineId: String? = null,
    val name: String = "",
    val description: String = "",
    val slots: List<RoutineSlotUi> = emptyList(),
    /** Non-archived exercises offered by the add-exercise picker. */
    val availableExercises: List<Exercise> = emptyList(),
    val isSaving: Boolean = false,
    val nameError: String? = null,
    val errorMessage: String? = null,
    /** One-shot snackbar text; the screen consumes it via [consumeMessage]. */
    val message: String? = null,
    /** One-shot: the save succeeded and the screen is popping — the confirmation the
     *  ORIGINATING screen shows (the shell delivers it after the editor leaves). */
    val savedConfirmation: String? = null,
    /** The draft snapshot taken when loading finished; the dirtiness baseline. */
    val initialDraft: RoutineDraft? = null,
    /** One-shot: open the editor for this routine ([replaceCurrent] pops the create entry). */
    val openRoutineId: String? = null,
    val replaceCurrent: Boolean = false,
    /** One-shot: leave the editor without further navigation — after a successful save or a
     *  delete; the screen pops back (and reports [savedConfirmation] on the save path). */
    val closed: Boolean = false,
)

/**
 * Routine editor ViewModel (plan §6.3): create/edit a routine, its exercise slots, ordering,
 * and per-slot defaults (target sets, rep range, rest seconds). All persistence goes through
 * [com.liftlog.app.data.repo.RoutineRepository]; multi-row operations are transactional there.
 * Routine edits can never touch completed sessions (provenance-only `routine_id`, no FK).
 */
class RoutineEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val routineRepository = (application as LiftLogApp).container.routineRepository
    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository

    private val _state = MutableStateFlow(RoutineEditorUiState())
    val state: StateFlow<RoutineEditorUiState> = _state.asStateFlow()

    fun load(routineId: String?) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                exerciseRepository.ensureCatalogSeeded()
                val exercisesById = exerciseRepository
                    .getExercises(includeArchived = true)
                    .associateBy { it.exerciseId }
                val available = exercisesById.values
                    .filter { !it.isArchived }
                    .sortedBy { it.name.lowercase() }
                if (routineId == null) {
                    val blank = _state.value.copy(
                        isLoading = false,
                        routineId = null,
                        name = "",
                        description = "",
                        slots = emptyList(),
                        availableExercises = available,
                    )
                    _state.update {
                        blank.copy(initialDraft = routineDraftOf(blank))
                    }
                } else {
                    val routine = routineRepository.getRoutine(routineId)
                        ?: throw IllegalArgumentException("Routine not found")
                    val slots = routineRepository.getRoutineExercises(routineId)
                        .sortedBy { it.exerciseOrder }
                        .map { slot ->
                            val exercise = exercisesById[slot.exerciseId]
                            RoutineSlotUi(
                                routineExerciseId = slot.routineExerciseId,
                                exerciseId = slot.exerciseId,
                                exerciseName = exercise?.name ?: "Unknown exercise",
                                isBuiltIn = exercise?.isCustom == false,
                                isArchived = exercise?.isArchived == true,
                                measurementMode = exercise?.measurementMode
                                    ?: MeasurementMode.REPS,
                                targetSets = slot.targetSets,
                                defaultRepMin = slot.defaultRepMin,
                                defaultRepMax = slot.defaultRepMax,
                                defaultDurationMin = slot.defaultDurationMinSeconds,
                                defaultDurationMax = slot.defaultDurationMaxSeconds,
                                defaultRestSeconds = slot.defaultRestSeconds,
                                noWeights = slot.noWeights,
                                baseAllowsWeight = exercise?.loadMode?.allowsExternalWeight
                                    ?: false,
                            )
                        }
                    val loaded = _state.value.copy(
                        isLoading = false,
                        routineId = routineId,
                        name = routine.name,
                        description = routine.description.orEmpty(),
                        slots = slots,
                        availableExercises = available,
                    )
                    _state.update {
                        loaded.copy(initialDraft = routineDraftOf(loaded))
                    }
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }

    fun onNameChange(value: String) {
        _state.update { it.copy(name = value, nameError = null) }
    }

    fun onDescriptionChange(value: String) {
        _state.update { it.copy(description = value) }
    }

    /** Appends a slot with sensible defaults: 3 sets, the exercise's target ranges if any. */
    fun addExercise(exercise: Exercise) {
        _state.update { state ->
            state.copy(
                slots = state.slots + RoutineSlotUi(
                    routineExerciseId = "",
                    exerciseId = exercise.exerciseId,
                    exerciseName = exercise.name,
                    isBuiltIn = !exercise.isCustom,
                    isArchived = exercise.isArchived,
                    measurementMode = exercise.measurementMode,
                    targetSets = DEFAULT_TARGET_SETS,
                    defaultRepMin = exercise.defaultRepMin,
                    defaultRepMax = exercise.defaultRepMax,
                    defaultDurationMin = exercise.defaultDurationMinSeconds,
                    defaultDurationMax = exercise.defaultDurationMaxSeconds,
                    defaultRestSeconds = null,
                    noWeights = false,
                    baseAllowsWeight = exercise.loadMode.allowsExternalWeight,
                ),
            )
        }
    }

    fun removeSlot(index: Int) {
        _state.update { state ->
            if (index !in state.slots.indices) return@update state
            state.copy(slots = state.slots.toMutableList().also { it.removeAt(index) })
        }
    }

    /** Moves a slot up/down by [delta]; order is renumbered 1..n on save. */
    fun moveSlot(index: Int, delta: Int) {
        _state.update { state ->
            val target = index + delta
            if (index !in state.slots.indices || target !in state.slots.indices) return@update state
            val slots = state.slots.toMutableList()
            slots.add(target, slots.removeAt(index))
            state.copy(slots = slots)
        }
    }

    /**
     * Applies validated slot defaults. [repMin]/[repMax] must be both null or both present
     * with min <= max; [durationMin]/[durationMax] follow the same all-or-nothing rule inside
     * the 1..86 400 s band (Task 7); [restSeconds] null or >= 0; [targetSets] >= 1 (UI
     * validates first, the repository validation boundary re-checks on save).
     */
    fun updateSlotDefaults(
        index: Int,
        targetSets: Int,
        repMin: Int?,
        repMax: Int?,
        durationMin: Int?,
        durationMax: Int?,
        restSeconds: Int?,
        noWeights: Boolean,
    ) {
        _state.update { state ->
            if (index !in state.slots.indices) return@update state
            val slots = state.slots.toMutableList()
            slots[index] = slots[index].copy(
                targetSets = targetSets,
                defaultRepMin = repMin,
                defaultRepMax = repMax,
                defaultDurationMin = durationMin,
                defaultDurationMax = durationMax,
                defaultRestSeconds = restSeconds,
                noWeights = noWeights,
            )
            state.copy(slots = slots)
        }
    }

    /** Persists the routine (create or update) together with its slots, transactionally. */
    fun save() {
        val snapshot = _state.value
        if (snapshot.name.isBlank()) {
            _state.update { it.copy(nameError = "Routine name must not be blank") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, nameError = null, errorMessage = null) }
            try {
                val routineId = snapshot.routineId
                if (routineId == null) {
                    val created = routineRepository.createRoutineWithExercises(
                        routine = WorkoutRoutine(
                            routineId = "",
                            name = snapshot.name.trim(),
                            description = snapshot.description.trim().ifBlank { null },
                            createdAt = 0L,
                            updatedAt = 0L,
                        ),
                        exercises = snapshot.slots.toDomainRows(""),
                    )
                    // Saved: the editor pops back to the screen that opened it and reports the
                    // confirmation once there; the draft baseline moves to the saved state so no
                    // discard prompt can appear on the way out.
                    _state.update { current ->
                        val saved = current.copy(
                            routineId = created.routineId,
                            isSaving = false,
                            savedConfirmation = "Routine created",
                            closed = true,
                        )
                        saved.copy(initialDraft = routineDraftOf(saved))
                    }
                } else {
                    routineRepository.saveRoutineWithExercises(
                        routine = WorkoutRoutine(
                            routineId = routineId,
                            name = snapshot.name.trim(),
                            description = snapshot.description.trim().ifBlank { null },
                            createdAt = 0L,
                            updatedAt = 0L,
                        ),
                        exercises = snapshot.slots.toDomainRows(routineId),
                    )
                    _state.update { current ->
                        val saved = current.copy(
                            isSaving = false,
                            savedConfirmation = "Routine saved",
                            closed = true,
                        )
                        saved.copy(initialDraft = routineDraftOf(saved))
                    }
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSaving = false, message = error.message ?: "Unexpected error")
                }
            }
        }
    }

    /** Duplicates the current routine as an independent copy (new identities everywhere). */
    fun duplicate() {
        val routineId = _state.value.routineId ?: return
        viewModelScope.launch {
            try {
                val copy = routineRepository.duplicateRoutine(routineId)
                _state.update {
                    it.copy(
                        message = "Duplicated as “${copy.name}”",
                        openRoutineId = copy.routineId,
                        replaceCurrent = false,
                    )
                }
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "Unexpected error") }
            }
        }
    }

    /** Deletes the routine (its slots CASCADE; historical sessions are never touched). */
    fun delete() {
        val routineId = _state.value.routineId ?: return
        viewModelScope.launch {
            try {
                routineRepository.deleteRoutine(routineId)
                _state.update { it.copy(closed = true) }
            } catch (error: Exception) {
                _state.update { it.copy(message = error.message ?: "Unexpected error") }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun consumeSavedConfirmation() {
        _state.update { it.copy(savedConfirmation = null) }
    }

    fun consumeNavigation() {
        _state.update { it.copy(openRoutineId = null, replaceCurrent = false) }
    }

    private fun List<RoutineSlotUi>.toDomainRows(routineId: String): List<RoutineExercise> =
        mapIndexed { index, slot ->
            RoutineExercise(
                routineExerciseId = slot.routineExerciseId,
                routineId = routineId,
                exerciseId = slot.exerciseId,
                exerciseOrder = index + 1,
                targetSets = slot.targetSets,
                defaultRepMin = slot.defaultRepMin,
                defaultRepMax = slot.defaultRepMax,
                defaultDurationMinSeconds = slot.defaultDurationMin,
                defaultDurationMaxSeconds = slot.defaultDurationMax,
                defaultRestSeconds = slot.defaultRestSeconds,
                noWeights = slot.noWeights,
            )
        }

    private companion object {
        const val DEFAULT_TARGET_SETS = 3
    }
}