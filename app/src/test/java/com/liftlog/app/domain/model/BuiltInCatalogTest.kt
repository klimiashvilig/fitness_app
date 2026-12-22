package com.liftlog.app.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for [differsFromBuiltInCatalog] — the catalog-owned field comparison that
 * decides whether a built-in exercise's "Restore original values" action is offered. Only the
 * fields the reset actually changes participate; identity, the archived state, and timestamps
 * never make a row "modified".
 */
class BuiltInCatalogTest {

    private fun defaults() = Exercise(
        exerciseId = "2417a0c4-0157-481b-bbf4-ecb5836a8189",
        name = "Push-up",
        category = ExerciseCategory.CHEST,
        equipment = "Bodyweight",
        exerciseType = ExerciseType.BODYWEIGHT_ONLY,
        loadMode = LoadMode.BODYWEIGHT_ONLY,
        measurementMode = MeasurementMode.REPS,
        weightConvention = WeightConvention.NONE,
        defaultRepMin = null,
        defaultRepMax = null,
        defaultDurationMinSeconds = null,
        defaultDurationMaxSeconds = null,
        isCustom = false,
        isArchived = false,
        createdAt = 1_796_428_800_000L,
        updatedAt = 1_796_428_800_000L,
    )

    @Test
    fun unmodifiedExerciseDoesNotDiffer() {
        val defaults = defaults()
        assertFalse(defaults.differsFromBuiltInCatalog(defaults))
        // A row that only differs in archived state / timestamps / custom flag still reads as
        // unmodified: restore never touches those, so the action stays hidden.
        assertFalse(
            defaults.copy(isArchived = true, updatedAt = 9L, createdAt = 8L)
                .differsFromBuiltInCatalog(defaults),
        )
        assertFalse(
            defaults.copy(isCustom = true).differsFromBuiltInCatalog(defaults),
        )
    }

    @Test
    fun eachCatalogOwnedFieldDifferenceIsDetected() {
        val defaults = defaults()
        val variations = listOf(
            defaults.copy(name = "My Push-up"),
            defaults.copy(category = ExerciseCategory.BACK),
            defaults.copy(equipment = "Barbell"),
            defaults.copy(equipment = null),
            defaults.copy(exerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD),
            defaults.copy(loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD),
            defaults.copy(measurementMode = MeasurementMode.DURATION),
            defaults.copy(weightConvention = WeightConvention.COMBINED_TOTAL),
            defaults.copy(defaultRepMin = 5, defaultRepMax = 10),
            defaults.copy(defaultDurationMinSeconds = 20, defaultDurationMaxSeconds = 40),
        )
        variations.forEach { modified ->
            assertTrue(
                "Difference must be detected: $modified",
                modified.differsFromBuiltInCatalog(defaults),
            )
        }
    }

    @Test
    fun defaultTargetEditsAreDetected() {
        val defaults = defaults()
        // The catalog ships unspecified default targets; ANY bound set by the user differs.
        assertTrue(defaults.copy(defaultRepMax = 12).differsFromBuiltInCatalog(defaults))
        assertTrue(defaults.copy(defaultRepMin = 0).differsFromBuiltInCatalog(defaults))
        assertTrue(
            defaults.copy(defaultDurationMaxSeconds = 60)
                .differsFromBuiltInCatalog(defaults),
        )
        // Setting the bounds BACK to the catalog values reads as unmodified.
        val edited = defaults.copy(defaultRepMin = 5, defaultRepMax = 10)
        assertFalse(
            edited.copy(defaultRepMin = null, defaultRepMax = null)
                .differsFromBuiltInCatalog(defaults),
        )
    }
}
