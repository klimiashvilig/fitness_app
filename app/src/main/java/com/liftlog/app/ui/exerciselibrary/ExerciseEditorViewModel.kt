package com.liftlog.app.ui.exerciselibrary

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.differsFromBuiltInCatalog
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.domain.model.tracksWeightConvention
import com.liftlog.app.ui.common.ExerciseDraft
import com.liftlog.app.ui.common.exerciseDraftOf
import com.liftlog.app.ui.workout.MAX_DURATION_SECONDS
import com.liftlog.app.ui.workout.MIN_DURATION_SECONDS
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExerciseEditorUiState(
    val isLoading: Boolean = true,
    /** null = creating a new custom exercise. */
    val exerciseId: String? = null,
    /** True for built-in (catalog) exercises — they open in the same full form as custom ones. */
    val isBuiltIn: Boolean = false,
    /** The frozen catalog definition of a built-in exercise; null for custom/new exercises. */
    val builtInDefaults: Exercise? = null,
    /**
     * Whether "Restore original values" is offered: a built-in exercise whose catalog-owned
     * fields currently differ from its frozen catalog definition. Hidden when unmodified.
     */
    val canRestoreBuiltInDefaults: Boolean = false,
    val name: String = "",
    val category: ExerciseCategory = ExerciseCategory.OTHER,
    val equipment: String = "",
    /**
     * DEPRECATED legacy classification — shown read-only. For exercises saved through the new
     * model it is the deterministic frozen alias derived from [loadMode] (Task 7, plan §24A.3).
     */
    val exerciseType: ExerciseType = ExerciseType.WEIGHTED,
    /** Authoritative load handling (Task 7). */
    val loadMode: LoadMode = LoadMode.EXTERNAL_WEIGHT,
    /** What the exercise measures per set (Task 7). */
    val measurementMode: MeasurementMode = MeasurementMode.REPS,
    val weightConvention: WeightConvention = WeightConvention.COMBINED_TOTAL,
    val defaultRepMinText: String = "",
    val defaultRepMaxText: String = "",
    val defaultDurationMinText: String = "",
    val defaultDurationMaxText: String = "",
    val isArchived: Boolean = false,
    val nameError: String? = null,
    val repRangeError: String? = null,
    val durationRangeError: String? = null,
    val isSaving: Boolean = false,
    /** Persistent load failure (ErrorState + retry). */
    val errorMessage: String? = null,
    /** One-shot snackbar text. */
    val message: String? = null,
    /** One-shot: save succeeded; the screen pops back and reports this confirmation once
     *  on the screen it returns to. */
    val savedConfirmation: String? = null,
    /** The draft snapshot taken when loading finished; the dirtiness baseline. */
    val initialDraft: ExerciseDraft? = null,
    /** One-shot: save succeeded; the screen pops back. */
    val saved: Boolean = false,
)

/**
 * Exercise editor ViewModel: built-in AND custom exercises open in the SAME full editing form
 * (name, category, equipment, load handling, measurement mode, weight convention, default
 * targets, archive). Saving a built-in never changes its identity — [Exercise.isCustom] stays
 * false — so catalog seeding, the alias table keyed by seed UUIDs, and backups keep working.
 * Built-ins additionally offer "Restore original values" ([restoreBuiltInDefaults]): a reset
 * to the frozen catalog definition that leaves the archived state and history untouched.
 * Exercises are archive-only; there is no delete.
 *
 * The authoritative configuration is the three independent dimensions — [LoadMode],
 * [MeasurementMode], and [WeightConvention] — chosen independently (a weighted TIMED exercise
 * is therefore representable). `exerciseType` is the deprecated legacy classification: not
 * editable, and written as the deterministic frozen alias of the load mode so legacy readers
 * stay populated. Load-mode/convention consistency is validated here for the UI and re-checked
 * by the repository validation boundary on every save. Changing an exercise's measurement or
 * load mode never rewrites past workouts — session exercises keep their frozen snapshots.
 */
class ExerciseEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository

    private val _state = MutableStateFlow(ExerciseEditorUiState())
    val state: StateFlow<ExerciseEditorUiState> = _state.asStateFlow()

    fun load(exerciseId: String?) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                exerciseRepository.ensureCatalogSeeded()
                if (exerciseId == null) {
                    val blank = ExerciseEditorUiState(isLoading = false)
                    _state.update { blank.copy(initialDraft = exerciseDraftOf(blank)) }
                } else {
                    val exercise = exerciseRepository.getExercise(exerciseId)
                        ?: throw IllegalArgumentException("Exercise not found")
                    val isBuiltIn = !exercise.isCustom
                    val defaults = if (isBuiltIn) {
                        exerciseRepository.getBuiltInDefaults(exerciseId)
                    } else {
                        null
                    }
                    val loaded = _state.value.copy(
                        isLoading = false,
                        exerciseId = exercise.exerciseId,
                        isBuiltIn = isBuiltIn,
                        builtInDefaults = defaults,
                        canRestoreBuiltInDefaults =
                            defaults != null && exercise.differsFromBuiltInCatalog(defaults),
                        name = exercise.name,
                        category = exercise.category,
                        equipment = exercise.equipment.orEmpty(),
                        exerciseType = exercise.exerciseType,
                        loadMode = exercise.loadMode,
                        measurementMode = exercise.measurementMode,
                        weightConvention = exercise.weightConvention,
                        defaultRepMinText = exercise.defaultRepMin?.toString().orEmpty(),
                        defaultRepMaxText = exercise.defaultRepMax?.toString().orEmpty(),
                        defaultDurationMinText =
                            exercise.defaultDurationMinSeconds?.toString().orEmpty(),
                        defaultDurationMaxText =
                            exercise.defaultDurationMaxSeconds?.toString().orEmpty(),
                        isArchived = exercise.isArchived,
                    )
                    _state.update { loaded.copy(initialDraft = exerciseDraftOf(loaded)) }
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

    fun onCategoryChange(value: ExerciseCategory) {
        _state.update { it.copy(category = value) }
    }

    fun onEquipmentChange(value: String) {
        _state.update { it.copy(equipment = value) }
    }

    /**
     * Task 7: switching the LOAD mode keeps the convention consistent: loaded modes default to
     * COMBINED_TOTAL when the previous convention was NONE; BODYWEIGHT_ONLY/NO_EXTERNAL_LOAD
     * force NONE (validation rule, plan §24A.3). The measurement mode is an INDEPENDENT choice
     * — changing load never changes it and vice versa (a weighted timed exercise is
     * representable).
     */
    fun onLoadModeChange(value: LoadMode) {
        _state.update { state ->
            val convention = if (value.tracksWeightConvention) {
                if (state.weightConvention == WeightConvention.NONE) {
                    WeightConvention.COMBINED_TOTAL
                } else {
                    state.weightConvention
                }
            } else {
                WeightConvention.NONE
            }
            state.copy(loadMode = value, weightConvention = convention)
        }
    }

    fun onMeasurementModeChange(value: MeasurementMode) {
        _state.update { it.copy(measurementMode = value) }
    }

    fun onWeightConventionChange(value: WeightConvention) {
        _state.update { it.copy(weightConvention = value) }
    }

    fun onRepMinChange(value: String) {
        _state.update { it.copy(defaultRepMinText = value, repRangeError = null) }
    }

    fun onRepMaxChange(value: String) {
        _state.update { it.copy(defaultRepMaxText = value, repRangeError = null) }
    }

    fun onDurationMinChange(value: String) {
        _state.update { it.copy(defaultDurationMinText = value, durationRangeError = null) }
    }

    fun onDurationMaxChange(value: String) {
        _state.update { it.copy(defaultDurationMaxText = value, durationRangeError = null) }
    }

    fun onArchivedChange(value: Boolean) {
        _state.update { it.copy(isArchived = value) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun consumeSavedConfirmation() {
        _state.update { it.copy(savedConfirmation = null) }
    }

    fun save() {
        val snapshot = _state.value
        if (snapshot.name.isBlank()) {
            _state.update { it.copy(nameError = "Exercise name must not be blank") }
            return
        }
        // Rep-range rules (every exercise, built-in and custom alike):
        // both bounds or neither, min <= max, >= 0 (repository validation boundary).
        val minText = snapshot.defaultRepMinText.trim()
        val maxText = snapshot.defaultRepMaxText.trim()
        val min = minText.toIntOrNull()
        val max = maxText.toIntOrNull()
        val error = when {
            minText.isEmpty() && maxText.isEmpty() -> null
            minText.isEmpty() || maxText.isEmpty() ->
                "Enter both bounds or leave both empty"
            min == null || max == null -> "Numbers only"
            min < 0 || max < 0 -> "Reps must be 0 or more"
            min > max -> "Minimum must not exceed maximum"
            else -> null
        }
        if (error != null) {
            _state.update { it.copy(repRangeError = error) }
            return
        }
        // Duration-range rules (Task 7): same all-or-nothing shape, with the
        // 1..86 400 s engineering band (repository validation boundary).
        val durMinText = snapshot.defaultDurationMinText.trim()
        val durMaxText = snapshot.defaultDurationMaxText.trim()
        val durMin = durMinText.toIntOrNull()
        val durMax = durMaxText.toIntOrNull()
        val durationError = when {
            durMinText.isEmpty() && durMaxText.isEmpty() -> null
            durMinText.isEmpty() || durMaxText.isEmpty() ->
                "Enter both bounds or leave both empty"
            durMin == null || durMax == null -> "Whole seconds only"
            durMin !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS ||
                durMax !in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS ->
                "Duration must be within $MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS seconds"
            durMin > durMax -> "Minimum must not exceed maximum"
            else -> null
        }
        if (durationError != null) {
            _state.update { it.copy(durationRangeError = durationError) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, errorMessage = null, message = null) }
            try {
                val existing = snapshot.exerciseId
                    ?.let { exerciseRepository.getExercise(it) }
                val saved = when {
                    existing == null -> Exercise(
                        exerciseId = "",
                        name = snapshot.name.trim(),
                        category = snapshot.category,
                        equipment = snapshot.equipment.trim().ifBlank { null },
                        // Deprecated legacy classification: the deterministic frozen alias of
                        // the load mode — never authoritative (plan §24A.3).
                        exerciseType = snapshot.loadMode.legacyExerciseTypeAlias,
                        loadMode = snapshot.loadMode,
                        measurementMode = snapshot.measurementMode,
                        weightConvention = snapshot.weightConvention,
                        defaultRepMin = parseRep(snapshot.defaultRepMinText),
                        defaultRepMax = parseRep(snapshot.defaultRepMaxText),
                        defaultDurationMinSeconds = parseRep(snapshot.defaultDurationMinText),
                        defaultDurationMaxSeconds = parseRep(snapshot.defaultDurationMaxText),
                        isCustom = true,
                        isArchived = snapshot.isArchived,
                        createdAt = 0L,
                        updatedAt = 0L,
                    )

                    // Built-in and custom alike: every field is written. A built-in keeps its
                    // identity (isCustom stays false); changing measurement/load mode never
                    // rewrites past workouts — session exercises keep their frozen snapshots.
                    else -> existing.copy(
                        name = snapshot.name.trim(),
                        category = snapshot.category,
                        equipment = snapshot.equipment.trim().ifBlank { null },
                        exerciseType = snapshot.loadMode.legacyExerciseTypeAlias,
                        loadMode = snapshot.loadMode,
                        measurementMode = snapshot.measurementMode,
                        weightConvention = snapshot.weightConvention,
                        defaultRepMin = parseRep(snapshot.defaultRepMinText),
                        defaultRepMax = parseRep(snapshot.defaultRepMaxText),
                        defaultDurationMinSeconds = parseRep(snapshot.defaultDurationMinText),
                        defaultDurationMaxSeconds = parseRep(snapshot.defaultDurationMaxText),
                        isArchived = snapshot.isArchived,
                    )
                }
                exerciseRepository.saveExercise(saved)
                // Saved: the editor pops back to the screen that opened it and reports the
                // confirmation there; the draft baseline moves to the saved state so no discard
                // prompt can appear on the way out.
                _state.update { current ->
                    val defaults = current.builtInDefaults
                    val savedState = current.copy(
                        isSaving = false,
                        saved = true,
                        savedConfirmation =
                            if (snapshot.isArchived) "Exercise archived" else "Exercise saved",
                        canRestoreBuiltInDefaults =
                            defaults != null && saved.differsFromBuiltInCatalog(defaults),
                    )
                    savedState.copy(initialDraft = exerciseDraftOf(savedState))
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSaving = false, message = error.message ?: "Unexpected error")
                }
            }
        }
    }

    /**
     * Resets an edited built-in exercise to its frozen catalog definition (the "Restore original
     * values" action): name, category, equipment, load handling, measurement mode, weight
     * convention and default targets. The archived state and workout history are untouched; the
     * form reloads from the restored row and the dirty baseline moves with it, so leaving the
     * editor never prompts. The action is hidden once the row equals its catalog definition.
     */
    fun restoreBuiltInDefaults() {
        val snapshot = _state.value
        val exerciseId = snapshot.exerciseId ?: return
        if (!snapshot.isBuiltIn || snapshot.isSaving) return
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, errorMessage = null, message = null) }
            try {
                val restored = exerciseRepository.restoreBuiltInDefaults(exerciseId)
                _state.update { current ->
                    val restoredState = current.copy(
                        isSaving = false,
                        name = restored.name,
                        category = restored.category,
                        equipment = restored.equipment.orEmpty(),
                        exerciseType = restored.exerciseType,
                        loadMode = restored.loadMode,
                        measurementMode = restored.measurementMode,
                        weightConvention = restored.weightConvention,
                        defaultRepMinText = restored.defaultRepMin?.toString().orEmpty(),
                        defaultRepMaxText = restored.defaultRepMax?.toString().orEmpty(),
                        defaultDurationMinText =
                            restored.defaultDurationMinSeconds?.toString().orEmpty(),
                        defaultDurationMaxText =
                            restored.defaultDurationMaxSeconds?.toString().orEmpty(),
                        canRestoreBuiltInDefaults = false,
                    )
                    restoredState.copy(initialDraft = exerciseDraftOf(restoredState))
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }

    private fun parseRep(text: String): Int? = text.trim().toIntOrNull()
}