package com.liftlog.app.ui.components

import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.matchesExerciseAlias
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search behavior for the abbreviation aliases: "rdl"/"RDL"/" rdl "/"r.d.l." find Romanian
 * Deadlift in [filterExercises] and rank it first in [similarExercises]; "ohp" finds the
 * seeded barbell Shoulder Press (the catalog has no exercise literally named "Overhead
 * Press"); a 1-character query never alias-matches; plain name search is unchanged.
 */
class ExerciseAliasSearchTest {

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
        exercise("26bb3f4e-8498-4ad3-a666-640e5b5711a9", "Bench Press"),
        exercise("99aae7c4-622c-4e4f-86c2-19dbf7016bff", "Romanian Deadlift", ExerciseCategory.GLUTES),
        exercise("72e6fe27-dacb-4d80-8b13-c2a702f2fc9c", "Shoulder Press", ExerciseCategory.SHOULDERS),
        exercise("97a418b6-0152-49dc-b1e7-c6366e1b2adc", "Pull-ups", ExerciseCategory.BACK),
        exercise("d2e180bc-6bd1-4d48-8e5f-b5f11bf2c4a9", "Lat Pulldown", ExerciseCategory.BACK),
    )

    private fun names(exercises: List<Exercise>) = exercises.map { it.name }

    @Test
    fun rdlFindingsRomanianDeadliftInFilterExercises() {
        for (query in listOf("rdl", "RDL", " rdl ", "r.d.l.", "R D L")) {
            val result = filterExercises(catalog, query, null)
            assertTrue("'$query' must find Romanian Deadlift: $result", names(result).contains("Romanian Deadlift"))
        }
    }

    @Test
    fun ohpFindsTheSeededShoulderPress() {
        val result = filterExercises(catalog, "ohp", null)
        assertEquals(listOf("Shoulder Press"), names(result))
        // The long-form synonym works too.
        assertTrue(names(filterExercises(catalog, "military press", null)).contains("Shoulder Press"))
    }

    @Test
    fun singleCharacterQueryNeverAliasMatches() {
        // "d" is a name substring of several exercises (e.g. "Romanian Deadlift"), but it
        // must NOT drag in exercises whose names lack it (e.g. "Bench Press", "Pull-ups").
        val result = names(filterExercises(catalog, "d", null))
        assertFalse("1-char query must not alias-match Bench Press", result.contains("Bench Press"))
        assertFalse("1-char query must not alias-match Pull-ups", result.contains("Pull-ups"))
        // And the result is exactly the name-substring matches.
        assertEquals(
            catalog.filter { it.name.contains("d", ignoreCase = true) }.map { it.name },
            result,
        )
    }

    @Test
    fun aliasPrefixMatchesButSingleLetterDoesNot() {
        assertTrue(names(filterExercises(catalog, "rd", null)).contains("Romanian Deadlift"))
        // The 2-character floor lives in the matcher itself: "rd" may prefix-match "RDL",
        // "r" must not (a 1-char query would drag in everything).
        assertFalse(matchesExerciseAlias(listOf("RDL"), "r"))
        assertTrue(matchesExerciseAlias(listOf("RDL"), "rd"))
        assertTrue(matchesExerciseAlias(listOf("RDL"), "rdl"))
    }

    @Test
    fun exactAliasRanksFirstInSimilarExercises() {
        assertEquals("Romanian Deadlift", similarExercises("rdl", catalog).first().name)
        assertEquals("Romanian Deadlift", similarExercises("RDL", catalog).first().name)
        assertEquals("Shoulder Press", similarExercises("ohp", catalog).first().name)
        // A prefix of the alias also surfaces it.
        assertEquals("Romanian Deadlift", similarExercises("rd", catalog).first().name)
    }

    @Test
    fun plainNameSearchIsUnchanged() {
        assertEquals(listOf("Bench Press"), names(filterExercises(catalog, "bench", null)))
        assertEquals(listOf("Lat Pulldown"), names(filterExercises(catalog, "lat", null)))
        assertTrue(names(filterExercises(catalog, "", null)).containsAll(names(catalog)))
        // Name matching stays substring + case-insensitive + trimmed, exactly as before.
        assertEquals(listOf("Bench Press"), names(filterExercises(catalog, "  BENCH ", null)))
    }
}