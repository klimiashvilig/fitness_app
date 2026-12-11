package com.liftlog.app.ui.components

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import com.liftlog.app.domain.model.tracksWeightConvention
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The inline create form's choices. Default rep/duration ranges stay EMPTY — the picker's
 * quick form collects only what the prompt requires; the full exercise editor remains the
 * place for defaults.
 */
data class CustomExerciseDraft(
    val name: String,
    val category: ExerciseCategory,
    val measurementMode: MeasurementMode,
    val loadMode: LoadMode,
    val weightConvention: WeightConvention,
)

/**
 * Persists a custom exercise created from the exercise picker's inline form. The creation
 * path REUSES the exercise editor's rules: the repository validation boundary
 * (`Validation.requireExercise`) is the single source of truth, the legacy
 * [com.liftlog.app.domain.model.ExerciseType] column is written as the deterministic frozen
 * alias of the load mode, and the exercise is saved through `ExerciseRepository.saveExercise`
 * exactly like the library editor saves it. A duplicate name (case- and punctuation-insensitive
 * against the CURRENT library listing) is rejected here with an explicit error before the
 * repository is touched.
 */
class ExercisePickerCreateViewModel(application: Application) : AndroidViewModel(application) {

    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository

    private val _state = MutableStateFlow(ExercisePickerCreateState())
    val state: StateFlow<ExercisePickerCreateState> = _state.asStateFlow()

    /** Clears the previous attempt's error/success state when the form (re)opens. */
    fun reset() {
        _state.update { ExercisePickerCreateState() }
    }

    /**
     * Saves [draft] as a new custom exercise. On success the saved row is delivered through
     * [onCreated] (the caller adds it to the routine/workout exactly like picking an existing
     * exercise). Failures surface as [ExercisePickerCreateState.errorMessage].
     */
    fun create(draft: CustomExerciseDraft, onCreated: (Exercise) -> Unit) {
        val name = draft.name.trim()
        if (name.isBlank()) {
            _state.update { it.copy(errorMessage = "Exercise name must not be blank") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val existing = exerciseRepository.getExercises()
                val duplicate = existing.firstOrNull {
                    normalizeName(it.name) == normalizeName(name)
                }
                if (duplicate != null) {
                    _state.update {
                        it.copy(
                            isSaving = false,
                            errorMessage =
                                "An exercise named \u201c${duplicate.name}\u201d already exists",
                        )
                    }
                    return@launch
                }
                val saved = exerciseRepository.saveExercise(
                    Exercise(
                        exerciseId = "",
                        name = name,
                        category = draft.category,
                        equipment = null,
                        // Deprecated legacy classification: the deterministic frozen alias of
                        // the load mode — never authoritative.
                        exerciseType = draft.loadMode.legacyExerciseTypeAlias,
                        loadMode = draft.loadMode,
                        measurementMode = draft.measurementMode,
                        weightConvention = draft.weightConvention,
                        defaultRepMin = null,
                        defaultRepMax = null,
                        defaultDurationMinSeconds = null,
                        defaultDurationMaxSeconds = null,
                        isCustom = true,
                        isArchived = false,
                        createdAt = 0L,
                        updatedAt = 0L,
                    ),
                )
                _state.update { it.copy(isSaving = false) }
                onCreated(saved)
            } catch (error: Exception) {
                _state.update {
                    it.copy(isSaving = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }
}

/** UI state of the picker's inline create form. */
data class ExercisePickerCreateState(
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Keeps the convention consistent with the load mode exactly like the exercise editor does:
 * loaded modes default to COMBINED_TOTAL when the previous convention was NONE; the non-loaded
 * modes force NONE (the repository validation boundary re-checks this on every save).
 */
internal fun conventionForLoadMode(
    loadMode: LoadMode,
    previous: WeightConvention,
): WeightConvention = when {
    loadMode.tracksWeightConvention ->
        if (previous == WeightConvention.NONE) WeightConvention.COMBINED_TOTAL else previous
    else -> WeightConvention.NONE
}