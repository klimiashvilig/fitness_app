package com.liftlog.app.domain.model

import com.liftlog.app.data.db.SeedExercises
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Integrity of the built-in alias table: every key is a real frozen seed UUID, every alias is
 * non-blank, normalized-unique within its exercise, and never equals a DIFFERENT seeded
 * exercise's normalized name (an alias must never impersonate another exercise). Custom
 * exercises never carry aliases.
 */
class ExerciseAliasesTest {

    private val seedIds = SeedExercises.catalog.map { it.exerciseId }.toSet()
    private val seedNames = SeedExercises.catalog.associate { it.exerciseId to it.name }

    private fun exercise(id: String, name: String, custom: Boolean = false) = Exercise(
        exerciseId = id,
        name = name,
        category = ExerciseCategory.CHEST,
        equipment = null,
        exerciseType = ExerciseType.WEIGHTED,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        measurementMode = MeasurementMode.REPS,
        weightConvention = WeightConvention.COMBINED_TOTAL,
        defaultRepMin = null,
        defaultRepMax = null,
        isCustom = custom,
        isArchived = false,
        createdAt = 0L,
        updatedAt = 0L,
    )

    @Test
    fun everyAliasKeyIsARealSeedUuid() {
        for (key in ALIASES_BY_SEED_ID.keys) {
            assertTrue("Alias table key is not a seeded UUID: $key", key in seedIds)
        }
        // An id outside the catalog never resolves to aliases.
        val unknown = exercise("00000000-0000-0000-0000-000000000000", "Ghost Exercise")
        assertEquals(emptyList<String>(), aliasesFor(unknown))
    }

    @Test
    fun aliasesAreNonBlankNormalizedUniqueAndNeverAnotherExercisesName() {
        val nameByNormalized = mutableMapOf<String, String>()
        for ((id, name) in seedNames) nameByNormalized.putIfAbsent(normalizeAlias(name), id)

        for (entity in SeedExercises.catalog) {
            val domain = exercise(entity.exerciseId, entity.name)
            val aliases = aliasesFor(domain)
            val seen = mutableSetOf<String>()
            for (alias in aliases) {
                assertTrue("Alias of ${entity.name} must not be blank: '$alias'", alias.isNotBlank())
                val normalized = normalizeAlias(alias)
                assertTrue(
                    "Alias '$alias' of ${entity.name} is duplicated after normalization",
                    seen.add(normalized),
                )
                val owner = nameByNormalized[normalized]
                assertTrue(
                    "Alias '$alias' of ${entity.name} equals another exercise's name",
                    owner == null || owner == entity.exerciseId,
                )
            }
        }
        // Spot-check the documented headline aliases exist and point at the right exercises.
        assertEquals(listOf("RDL"), aliasesFor(exercise("99aae7c4-622c-4e4f-86c2-19dbf7016bff", "Romanian Deadlift")))
        assertTrue(aliasesFor(exercise("72e6fe27-dacb-4d80-8b13-c2a702f2fc9c", "Shoulder Press")).contains("OHP"))
    }

    @Test
    fun customExercisesHaveNoAliases() {
        val custom = exercise("11111111-1111-1111-1111-111111111111", "My RDL Variant", custom = true)
        assertEquals(emptyList<String>(), aliasesFor(custom))
    }
}