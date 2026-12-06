package com.liftlog.app.ui.exerciselibrary

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.ui.components.allowsExternalLoad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExerciseEditorUiState(
    val isLoading: Boolean = true,
    /** null = creating a new custom exercise. */
    val exerciseId: String? = null,
    /** Built-in exercises: rename + archive only (ARCHITECTURE.md §5.5 management rules). */
    val isBuiltIn: Boolean = false,
    val name: String = "",
    val category: ExerciseCategory = ExerciseCategory.OTHER,
    val equipment: String = "",
    val exerciseType: ExerciseType = ExerciseType.WEIGHTED,
    val weightConvention: WeightConvention = WeightConvention.COMBINED_TOTAL,
    val defaultRepMinText: String = "",
    val defaultRepMaxText: String = "",
    val isArchived: Boolean = false,
    val nameError: String? = null,
    val repRangeError: String? = null,
    val isSaving: Boolean = false,
    /** Persistent load failure (ErrorState + retry). */
    val errorMessage: String? = null,
    /** One-shot snackbar text. */
    val message: String? = null,
    /** One-shot: save succeeded; the screen pops back. */
    val saved: Boolean = false,
)

/**
 * Exercise editor ViewModel (plan §6.2): custom exercises are fully editable; built-in
 * exercises allow rename + archive only (their type/category/convention are catalog-owned
 * and frozen — ARCHITECTURE.md §5.5). Exercises are archive-only; there is no delete.
 * Type/convention consistency is validated here for the UI and re-checked by the
 * repository validation boundary on every save.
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
                    _state.update {
                        ExerciseEditorUiState(isLoading = false)
                    }
                } else {
                    val exercise = exerciseRepository.getExercise(exerciseId)
                        ?: throw IllegalArgumentException("Exercise not found")
                    _state.update {
                        it.copy(
                            isLoading = false,
                            exerciseId = exercise.exerciseId,
                            isBuiltIn = !exercise.isCustom,
                            name = exercise.name,
                            category = exercise.category,
                            equipment = exercise.equipment.orEmpty(),
                            exerciseType = exercise.exerciseType,
                            weightConvention = exercise.weightConvention,
                            defaultRepMinText = exercise.defaultRepMin?.toString().orEmpty(),
                            defaultRepMaxText = exercise.defaultRepMax?.toString().orEmpty(),
                            isArchived = exercise.isArchived,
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
     * Switching type keeps the convention consistent: loaded types default to COMBINED_TOTAL
     * when the previous convention was NONE; non-loaded types force NONE (validation rule).
     */
    fun onExerciseTypeChange(value: ExerciseType) {
        _state.update { state ->
            val convention = if (value.allowsExternalLoad()) {
                if (state.weightConvention == WeightConvention.NONE) {
                    WeightConvention.COMBINED_TOTAL
                } else {
                    state.weightConvention
                }
            } else {
                WeightConvention.NONE
            }
            state.copy(exerciseType = value, weightConvention = convention)
        }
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

    fun onArchivedChange(value: Boolean) {
        _state.update { it.copy(isArchived = value) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun save() {
        val snapshot = _state.value
        if (snapshot.name.isBlank()) {
            _state.update { it.copy(nameError = "Exercise name must not be blank") }
            return
        }
        // Rep-range rules (custom exercises only; built-ins keep their frozen range):
        // both bounds or neither, min <= max, >= 0 (repository validation boundary).
        if (!snapshot.isBuiltIn) {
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
                        exerciseType = snapshot.exerciseType,
                        weightConvention = snapshot.weightConvention,
                        defaultRepMin = parseRep(snapshot.defaultRepMinText),
                        defaultRepMax = parseRep(snapshot.defaultRepMaxText),
                        isCustom = true,
                        isArchived = snapshot.isArchived,
                        createdAt = 0L,
                        updatedAt = 0L,
                    )

                    snapshot.isBuiltIn -> existing.copy(
                        // Built-in management rules: rename + archive only.
                        name = snapshot.name.trim(),
                        isArchived = snapshot.isArchived,
                    )

                    else -> existing.copy(
                        name = snapshot.name.trim(),
                        category = snapshot.category,
                        equipment = snapshot.equipment.trim().ifBlank { null },
                        exerciseType = snapshot.exerciseType,
                        weightConvention = snapshot.weightConvention,
                        defaultRepMin = parseRep(snapshot.defaultRepMinText),
                        defaultRepMax = parseRep(snapshot.defaultRepMaxText),
                        isArchived = snapshot.isArchived,
                    )
                }
                exerciseRepository.saveExercise(saved)
                _state.update {
                    it.copy(
                        isSaving = false,
                        saved = true,
                        message = if (snapshot.isArchived) "Exercise archived" else "Exercise saved",
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSaving = false, message = error.message ?: "Unexpected error")
                }
            }
        }
    }

    private fun parseRep(text: String): Int? = text.trim().toIntOrNull()
}