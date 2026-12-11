package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM coverage for the picker's duplicate-aware name suggestions. */
class ExerciseSimilarityTest {

    private fun exercise(id: String, name: String, category: ExerciseCategory = ExerciseCategory.CHEST) =
        Exercise(
            exerciseId = id,
            name = name,
            category = category,
            equipment = null,
            exerciseType = ExerciseType.WEIGHTED,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            measurementMode = MeasurementMode.REPS,
            weightConvention = WeightConvention.COMBINED_TOTAL,
            defaultRepMin = null,
            defaultRepMax = null,
            isCustom = false,
            isArchived = false,
            createdAt = 0L,
            updatedAt = 0L,
        )

    private val catalog = listOf(
        exercise("e1", "Bench Press"),
        exercise("e2", "Pull-Up", ExerciseCategory.BACK),
        exercise("e3", "Romanian Deadlift", ExerciseCategory.LEGS),
        exercise("e4", "Lat Pulldown", ExerciseCategory.BACK),
        exercise("e5", "Incline DB Press"),
        exercise("e6", "Cable Fly"),
        exercise("e7", "Squat", ExerciseCategory.LEGS),
        exercise("e8", "Overhead Press"),
    )

    @Test
    fun caseInsensitiveMatching() {
        val result = similarExercises("BENCH PRESS", catalog)
        assertEquals("e1", result.first().exerciseId)
    }

    @Test
    fun punctuationHyphensAndExtraSpacesAreIgnored() {
        assertEquals("e1", similarExercises("  bench--press! ", catalog).first().exerciseId)
        assertEquals("e2", similarExercises("pull up", catalog).first().exerciseId)
        assertEquals("e2", similarExercises("PULL-UP", catalog).first().exerciseId)
    }

    @Test
    fun prefixAndTokenMatching() {
        // "lat" prefixes the token "lat" of "Lat Pulldown".
        assertEquals("e4", similarExercises("lat", catalog).first().exerciseId)
        // Both tokens match (prefix), the single-token name does not.
        assertEquals("e1", similarExercises("bench press", catalog).first().exerciseId)
    }

    @Test
    fun spacelessMatchesCompactForms() {
        assertEquals("e1", similarExercises("benchpress", catalog).first().exerciseId)
        assertEquals("e2", similarExercises("pullup", catalog).first().exerciseId)
    }

    @Test
    fun smallTyposToleratedOnLongerTokens() {
        // "romainian" is one edit away from "romanian" (token length >= 8 → distance 2 allowed).
        val result = similarExercises("romainian deadlift", catalog)
        assertEquals("e3", result.first().exerciseId)
        // Short tokens (< 4 chars) get no typo tolerance: "sqt" is 2 edits from "squat"
        // and is not a prefix, so it must not match.
        assertTrue(similarExercises("sqt", listOf(exercise("e9", "Squat"))).isEmpty())
    }

    @Test
    fun exactAndPrefixMatchesRankFirst() {
        // "press" prefix-matches two names; the exact-ish compact match wins over the typo.
        val result = similarExercises("press", catalog)
        assertTrue(result.isNotEmpty())
        assertEquals("e1", result.first().exerciseId) // Bench Press: token prefix, first in list
        // An exact match beats every fuzzy candidate.
        val exact = similarExercises("cable fly", catalog)
        assertEquals("e6", exact.first().exerciseId)
    }

    @Test
    fun shortQueriesReturnNothing() {
        assertTrue(similarExercises("", catalog).isEmpty())
        assertTrue(similarExercises("b", catalog).isEmpty())
        assertTrue(similarExercises("  ", catalog).isEmpty())
    }

    @Test
    fun limitCapsTheResults() {
        val many = (1..10).map { exercise("m$it", "Press $it") }
        val result = similarExercises("press", many, limit = 5)
        assertEquals(5, result.size)
    }

    @Test
    fun orderingIsStableForEqualScores() {
        val result = similarExercises("press", catalog)
        // Every "… Press" candidate scores equally; list order is preserved.
        val ids = result.map { it.exerciseId }
        assertEquals(listOf("e1", "e5", "e8"), ids)
    }

    @Test
    fun unrelatedQueriesMatchNothing() {
        assertTrue(similarExercises("xyzzy", catalog).isEmpty())
    }
}