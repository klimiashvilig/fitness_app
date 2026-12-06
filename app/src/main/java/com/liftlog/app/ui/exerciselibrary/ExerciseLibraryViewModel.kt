package com.liftlog.app.ui.exerciselibrary

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.ui.components.filterExercises
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExerciseLibraryUiState(
    val isLoading: Boolean = true,
    val query: String = "",
    /** null = "All" categories. */
    val category: ExerciseCategory? = null,
    val showArchived: Boolean = false,
    /** Everything the repository returned under the current archived setting. */
    val allExercises: List<Exercise> = emptyList(),
    /** Search + category filter applied (pure [filterExercises]); the list shown. */
    val visibleExercises: List<Exercise> = emptyList(),
    val errorMessage: String? = null,
)

/**
 * Exercise library ViewModel (plan §6.1): ensures the frozen catalog is seeded, then
 * exposes search + category filtering over built-in and custom exercises. Archiving is
 * edited through the exercise editor (exercises are archive-only, never deleted).
 */
class ExerciseLibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val exerciseRepository = (application as LiftLogApp).container.exerciseRepository

    private val _state = MutableStateFlow(ExerciseLibraryUiState())
    val state: StateFlow<ExerciseLibraryUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /** Seeds the catalog (idempotent) and reloads under the current archived setting. */
    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                exerciseRepository.ensureCatalogSeeded()
                val showArchived = _state.value.showArchived
                val all = exerciseRepository.getExercises(includeArchived = showArchived)
                _state.update { state ->
                    state.copy(
                        isLoading = false,
                        allExercises = all,
                        visibleExercises = filterExercises(all, state.query, state.category),
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(isLoading = false, errorMessage = error.message ?: "Unexpected error")
                }
            }
        }
    }

    fun setQuery(query: String) {
        _state.update { state ->
            state.copy(
                query = query,
                visibleExercises = filterExercises(state.allExercises, query, state.category),
            )
        }
    }

    fun setCategory(category: ExerciseCategory?) {
        _state.update { state ->
            state.copy(
                category = category,
                visibleExercises = filterExercises(state.allExercises, state.query, category),
            )
        }
    }

    fun setShowArchived(show: Boolean) {
        _state.update { it.copy(showArchived = show) }
        refresh() // archived visibility is a repository concern (includeArchived)
    }
}