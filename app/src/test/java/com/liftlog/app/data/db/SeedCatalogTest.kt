package com.liftlog.app.data.db

import com.liftlog.app.data.repo.Validation
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.allowsExternalWeight
import com.liftlog.app.domain.model.legacyLoadMode
import com.liftlog.app.domain.model.legacyMeasurementMode
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM contract tests for the frozen predefined catalog (ARCHITECTURE.md §5.4/§5.5, plan
 * §6.1). These guard the seeding contract that instrumentation tests exercise end-to-end:
 * stable identities, valid type/convention combinations, full category coverage, and the
 * named examples from the product plan.
 */
class SeedCatalogTest {

    @Test
    fun catalogHasStableUniqueUuidIdentities() {
        val ids = SeedExercises.catalog.map { it.exerciseId }
        assertEquals("Seed UUIDs must be unique", ids.size, ids.toSet().size)
        ids.forEach { id ->
            // Canonical 36-char UUID form (plan §10, ARCHITECTURE.md §5.1); fromString
            // throws IllegalArgumentException on malformed input.
            assertEquals(36, id.length)
            UUID.fromString(id)
        }
    }

    @Test
    fun catalogNamesAreNonBlankAndUnique() {
        val names = SeedExercises.catalog.map { it.name }
        names.forEach { assertTrue("Seed name must not be blank", it.isNotBlank()) }
        assertEquals(
            "Seed names must be unique (case-insensitive)",
            names.size,
            names.map { it.lowercase() }.toSet().size,
        )
    }

    @Test
    fun catalogCoversEveryLibraryCategory() {
        val covered = SeedExercises.catalog.map { it.category }.toSet()
        assertEquals(ExerciseCategory.entries.toSet(), covered)
    }

    @Test
    fun catalogContainsEveryNamedExampleFromPlanSection61() {
        val names = SeedExercises.catalog.map { it.name }.toSet()
        val named = listOf(
            "Bench Press", "Incline Bench Press", "Dumbbell Fly", "Pull-ups", "Lat Pulldown",
            "Seated Row", "Shoulder Press", "Lateral Raises", "Barbell Curl", "Hammer Curl",
            "Triceps Pushdown", "Squat", "Leg Press", "Leg Extension", "Leg Curl", "Hip Thrust",
            "Romanian Deadlift", "Plank", "Crunches", "Hanging Leg Raise",
        )
        named.forEach { name ->
            assertTrue("Missing named example: $name", name in names)
        }
    }

    @Test
    fun catalogTypeConventionCombinationsAreValid() {
        SeedExercises.catalog.forEach { entity ->
            val loaded = entity.exerciseType == ExerciseType.WEIGHTED ||
                entity.exerciseType == ExerciseType.BODYWEIGHT_PLUS_LOAD
            if (loaded) {
                assertNotEquals(
                    "${entity.name}: loaded types need PER_ITEM or COMBINED_TOTAL",
                    WeightConvention.NONE,
                    entity.weightConvention,
                )
            } else {
                assertEquals(
                    "${entity.name}: non-loaded types must be NONE",
                    WeightConvention.NONE,
                    entity.weightConvention,
                )
            }
            // Every seed row must pass the repository validation boundary.
            Validation.requireExercise(
                Exercise(
                    exerciseId = entity.exerciseId,
                    name = entity.name,
                    category = entity.category,
                    equipment = entity.equipment,
                    exerciseType = entity.exerciseType,
                    loadMode = entity.loadMode,
                    measurementMode = entity.measurementMode,
                    weightConvention = entity.weightConvention,
                    defaultRepMin = entity.defaultRepMin,
                    defaultRepMax = entity.defaultRepMax,
                    isCustom = entity.isCustom,
                    isArchived = entity.isArchived,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt,
                ),
            )
        }
    }

    @Test
    fun catalogMeasurementAndLoadConfigurationMatchTheLegacyMapping() {
        // Task 7: seeded rows derive measurement_mode/load_mode from their legacy type with the
        // approved §24A.3 mapping — identical to the v1 → v2 migration backfill, so a fresh
        // install and a migrated database agree row-for-row.
        SeedExercises.catalog.forEach { entity ->
            assertEquals(
                "${entity.name}: legacy mapping mismatch",
                entity.exerciseType.legacyMeasurementMode,
                entity.measurementMode,
            )
            assertEquals(
                "${entity.name}: legacy mapping mismatch",
                entity.exerciseType.legacyLoadMode,
                entity.loadMode,
            )
            // Every TIMED catalog row is DURATION and value-loggable as such (D-T7-4).
            if (entity.exerciseType == ExerciseType.TIMED) {
                assertEquals(MeasurementMode.DURATION, entity.measurementMode)
                assertEquals(LoadMode.NO_EXTERNAL_LOAD, entity.loadMode)
            }
        }
    }

    @Test
    fun catalogRowsAreBuiltInUnarchivedWithFrozenMetadata() {
        SeedExercises.catalog.forEach { entity ->
            assertFalse("${entity.name} must be a built-in", entity.isCustom)
            assertFalse("${entity.name} must start unarchived", entity.isArchived)
            assertEquals(SeedExercises.CATALOG_FROZEN_AT, entity.createdAt)
            assertEquals(SeedExercises.CATALOG_FROZEN_AT, entity.updatedAt)
            // Exercise-level target ranges stay unspecified in the catalog (plan §6.3/§7.2).
            assertNull(entity.defaultRepMin)
            assertNull(entity.defaultRepMax)
        }
    }

    @Test
    fun catalogHasExactlyFiftySixRowsIncludingTheThreeAddedLegsExercises() {
        assertEquals(56, SeedExercises.catalog.size)
        val additions = listOf(
            Triple(
                "c861db39-6424-404b-a4d3-e6a0a054fdce",
                "Spanish Squat Isometric",
                Pair(ExerciseType.TIMED, WeightConvention.NONE),
            ),
            Triple(
                "ce103789-713e-43b4-98cc-9181058801d4",
                "Tempo Split Squat",
                Pair(ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
            ),
            Triple(
                "0905ebf1-9c1d-4501-806d-d187cd717e78",
                "Copenhagen Plank",
                Pair(ExerciseType.TIMED, WeightConvention.NONE),
            ),
        )
        additions.forEach { (id, name, expected) ->
            val row = SeedExercises.catalog.firstOrNull { it.exerciseId == id }
            assertNotNull("Missing catalog addition: $name", row)
            row!!
            assertEquals(name, row.name)
            assertEquals(ExerciseCategory.LEGS, row.category)
            assertEquals(expected.first, row.exerciseType)
            assertEquals(expected.second, row.weightConvention)
        }
    }

    @Test
    fun frozenTimestampIsTheDocumentedCatalogFreezeInstant() {
        // 2026-12-05T00:00:00Z — the Task 3 catalog freeze date.
        assertEquals(1_796_428_800_000L, SeedExercises.CATALOG_FROZEN_AT)
    }

    @Test
    fun pushUpIsSeededAsBodyweightOnly() {
        // Push-up is a bodyweight-only movement: no external weight, no weight convention.
        val pushUp = SeedExercises.catalog.first { it.name == "Push-up" }
        assertEquals("2417a0c4-0157-481b-bbf4-ecb5836a8189", pushUp.exerciseId)
        assertEquals(ExerciseType.BODYWEIGHT_ONLY, pushUp.exerciseType)
        assertEquals(LoadMode.BODYWEIGHT_ONLY, pushUp.loadMode)
        assertEquals(WeightConvention.NONE, pushUp.weightConvention)
        assertEquals(MeasurementMode.REPS, pushUp.measurementMode)
        assertFalse("Push-up must not offer a weight field", pushUp.loadMode.allowsExternalWeight)
    }

    @Test
    fun catalogCorrectionsTargetFrozenRowsAndLandOnValidConfigurations() {
        SeedExercises.catalogCorrections.forEach { correction ->
            // The target is a frozen built-in catalog row …
            val row = SeedExercises.catalog.firstOrNull { it.exerciseId == correction.exerciseId }
            assertNotNull("Correction target must exist in the frozen catalog", row)
            assertFalse("Correction target must be a built-in", row!!.isCustom)
            // … the correction actually changes something …
            assertNotEquals(correction.oldExerciseType, correction.newExerciseType)
            assertNotEquals(correction.oldLoadMode, correction.newLoadMode)
            assertNotEquals(correction.oldWeightConvention, correction.newWeightConvention)
            // … and the corrected configuration passes the repository validation boundary.
            Validation.requireExercise(
                Exercise(
                    exerciseId = correction.exerciseId,
                    name = row.name,
                    category = row.category,
                    equipment = row.equipment,
                    exerciseType = correction.newExerciseType,
                    loadMode = correction.newLoadMode,
                    measurementMode = row.measurementMode,
                    weightConvention = correction.newWeightConvention,
                    defaultRepMin = row.defaultRepMin,
                    defaultRepMax = row.defaultRepMax,
                    defaultDurationMinSeconds = row.defaultDurationMinSeconds,
                    defaultDurationMaxSeconds = row.defaultDurationMaxSeconds,
                    isCustom = false,
                    isArchived = false,
                    createdAt = row.createdAt,
                    updatedAt = row.updatedAt,
                ),
            )
        }
    }
}