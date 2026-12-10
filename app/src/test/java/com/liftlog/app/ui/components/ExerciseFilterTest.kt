package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the pure exercise search + category filter (plan §6.1: search and category
 * filtering compose sensibly). Archived visibility is a repository concern, not this
 * filter's.
 */
class ExerciseFilterTest {

    private fun exercise(name: String, category: ExerciseCategory) = Exercise(
        exerciseId = name,
        name = name,
        category = category,
        equipment = null,
        exerciseType = ExerciseType.WEIGHTED,
        loadMode = com.liftlog.app.domain.model.LoadMode.EXTERNAL_WEIGHT,
        measurementMode = com.liftlog.app.domain.model.MeasurementMode.REPS,
        weightConvention = WeightConvention.COMBINED_TOTAL,
        defaultRepMin = null,
        defaultRepMax = null,
        isCustom = false,
        isArchived = false,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private val sample = listOf(
        exercise("Bench Press", ExerciseCategory.CHEST),
        exercise("Incline Bench Press", ExerciseCategory.CHEST),
        exercise("Squat", ExerciseCategory.LEGS),
        exercise("Leg Press", ExerciseCategory.LEGS),
        exercise("Pull-ups", ExerciseCategory.BACK),
    )

    @Test
    fun blankQueryAndNullCategoryReturnEverything() {
        assertEquals(sample, filterExercises(sample, "", null))
        assertEquals(sample, filterExercises(sample, "   ", null))
    }

    @Test
    fun queryMatchesCaseInsensitivelyAfterTrimming() {
        val result = filterExercises(sample, "  BENCH ", null)
        assertEquals(listOf("Bench Press", "Incline Bench Press"), result.map { it.name })
    }

    @Test
    fun queryMatchesNameSubstring() {
        val result = filterExercises(sample, "press", null)
        assertEquals(listOf("Bench Press", "Incline Bench Press", "Leg Press"), result.map { it.name })
    }

    @Test
    fun categoryFiltersAlone() {
        val result = filterExercises(sample, "", ExerciseCategory.LEGS)
        assertEquals(listOf("Squat", "Leg Press"), result.map { it.name })
    }

    @Test
    fun queryAndCategoryComposeWithAnd() {
        val result = filterExercises(sample, "press", ExerciseCategory.LEGS)
        assertEquals(listOf("Leg Press"), result.map { it.name })
        // No exercise in LEGS matches "bench" -> empty, not the whole category.
        assertTrue(filterExercises(sample, "bench", ExerciseCategory.LEGS).isEmpty())
    }

    @Test
    fun noMatchesReturnEmpty() {
        assertTrue(filterExercises(sample, "zzz", null).isEmpty())
        assertTrue(filterExercises(sample, "", ExerciseCategory.CARDIO).isEmpty())
    }
}