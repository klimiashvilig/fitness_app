package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory

/**
 * Pure search + category filter for exercise lists (plan §6.1: browse/search/filter by
 * category; Task 3: "search and category filtering should compose sensibly").
 *
 * Search matches the exercise name, trimmed and case-insensitive; a null [category] means
 * "All". Both compose with AND. Archived visibility is the repository's concern
 * (`includeArchived`), not this filter's. Pure Kotlin → JVM-unit-testable.
 */
internal fun filterExercises(
    exercises: List<Exercise>,
    query: String,
    category: ExerciseCategory?,
): List<Exercise> {
    val normalizedQuery = query.trim()
    return exercises.filter { exercise ->
        (category == null || exercise.category == category) &&
            (normalizedQuery.isEmpty() ||
                exercise.name.contains(normalizedQuery, ignoreCase = true))
    }
}