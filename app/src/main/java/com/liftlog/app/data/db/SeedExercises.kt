package com.liftlog.app.data.db

import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.legacyLoadMode
import com.liftlog.app.domain.model.legacyMeasurementMode

/**
 * The frozen predefined exercise catalog (plan §6.1, ARCHITECTURE.md §5.5 — "final list
 * frozen in Task 3").
 *
 * Seeding lifecycle (recorded decision, plan §27):
 * - The schema stays at **version 1**. Seeding is NOT a migration and NOT an `onCreate`-only
 *   callback: [com.liftlog.app.data.repo.ExerciseRepository.ensureCatalogSeeded] runs an
 *   idempotent `INSERT OR IGNORE` through [ExerciseDao.insertIfAbsent] whenever a feature
 *   first needs the catalog. This also populates an already-created, empty version-1
 *   development database (created during Task 2), which never sees `onCreate` again.
 * - Every built-in exercise has a **fixed UUID literal** in the table below (ARCHITECTURE.md
 *   §5.4: fixed, well-known UUIDs so a `.fitlog` merge can match them by identity). IDs are
 *   frozen with the catalog (2026-12-05) and are NEVER changed, even if a name is renamed.
 * - `INSERT OR IGNORE` only fills in MISSING rows: user edits to built-ins, archived state,
 *   and custom exercises are never overwritten by later launches or catalog updates.
 * - Future catalog ADDITIONS: append new rows with NEW fixed UUIDs (generated once, never
 *   reused or altered); existing rows are untouched on the next `ensureCatalogSeeded`.
 *   Future catalog RENAMES: not applied automatically — a rename is a library-level edit of
 *   the existing row (ARCHITECTURE.md §5.2: renames propagate to history via the live join);
 *   re-seeding must never silently rename user-visible rows.
 * - Seed rows carry a fixed [CATALOG_FROZEN_AT] timestamp so the same built-in has identical
 *   metadata on every device (deterministic backups/merges).
 *
 * Type/convention rules (enforced by [com.liftlog.app.data.repo.Validation] and asserted by
 * SeedCatalogTest): load modes EXTERNAL_WEIGHT and BODYWEIGHT_PLUS_LOAD use PER_ITEM or
 * COMBINED_TOTAL; BODYWEIGHT_ONLY and NO_EXTERNAL_LOAD use NONE. TIMED rows exist only as
 * catalog data (duration-based exercises such as planks and cardio machines) — since Task 7
 * they are value-loggable as `DURATION` measurement mode through the same legacy mapping the
 * v1 → v2 migration applies; a seeded row's [ExerciseEntity.measurementMode] / [ExerciseEntity.loadMode]
 * are derived from its legacy type via the approved plan §24A.3 mapping so a fresh install and
 * a migrated database agree row-for-row.
 */
object SeedExercises {

    /** Fixed catalog-freeze timestamp (2026-12-05T00:00:00Z) shared by every seed row. */
    const val CATALOG_FROZEN_AT: Long = 1_796_428_800_000L

    /**
     * The frozen catalog. Order is irrelevant (the UI orders by name/category); the fixed IDs
     * are the contract.
     */
    val catalog: List<ExerciseEntity> = listOf(
        // ---- Chest ----
        seed("26bb3f4e-8498-4ad3-a666-640e5b5711a9", "Bench Press", ExerciseCategory.CHEST, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("dce7f8db-90aa-46dd-88e9-f960cce9841e", "Incline Bench Press", ExerciseCategory.CHEST, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("4ec93fbd-26f9-4bd9-a8fb-18299ae186d6", "Dumbbell Fly", ExerciseCategory.CHEST, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("307ba003-116c-43cb-aadd-414cfe3c9561", "Incline Dumbbell Press", ExerciseCategory.CHEST, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("5662d28e-b45a-4cc8-844f-768aa0864f96", "Cable Crossover", ExerciseCategory.CHEST, "Cable", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("2417a0c4-0157-481b-bbf4-ecb5836a8189", "Push-up", ExerciseCategory.CHEST, "Bodyweight", ExerciseType.BODYWEIGHT_ONLY, WeightConvention.NONE),
        seed("49f1c592-5c10-4556-b797-9d8523662feb", "Dip", ExerciseCategory.CHEST, "Bodyweight", ExerciseType.BODYWEIGHT_PLUS_LOAD, WeightConvention.COMBINED_TOTAL),
        // ---- Back ----
        seed("97a418b6-0152-49dc-b1e7-c6366e1b2adc", "Pull-ups", ExerciseCategory.BACK, "Bodyweight", ExerciseType.BODYWEIGHT_PLUS_LOAD, WeightConvention.COMBINED_TOTAL),
        seed("d2e180bc-6bd1-4d48-8e5f-b5f11bf2c4a9", "Lat Pulldown", ExerciseCategory.BACK, "Cable", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("941f7f68-da28-4f05-aab4-ee847ff87953", "Seated Row", ExerciseCategory.BACK, "Cable", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("a9d9ad7a-4913-4d70-a266-9b500ad17597", "Barbell Row", ExerciseCategory.BACK, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("7a11d2fb-fa62-45b5-a5cc-7875f09dd518", "One-Arm Dumbbell Row", ExerciseCategory.BACK, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("f12f6a7c-1c42-451f-818f-6d43bb505a20", "Deadlift", ExerciseCategory.BACK, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        // ---- Shoulders ----
        seed("72e6fe27-dacb-4d80-8b13-c2a702f2fc9c", "Shoulder Press", ExerciseCategory.SHOULDERS, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("59565904-877b-4c1e-882e-6ad9315fcb80", "Dumbbell Shoulder Press", ExerciseCategory.SHOULDERS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("e27eae0d-29f4-4073-94a8-0af57ef64a0c", "Lateral Raises", ExerciseCategory.SHOULDERS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("dfaf054b-ecde-4709-9155-2e934e8d21a2", "Front Raise", ExerciseCategory.SHOULDERS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("8ac3f38e-7f19-4f73-8bf8-1ecc7873f041", "Rear Delt Fly", ExerciseCategory.SHOULDERS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("863ca2b6-4944-41e5-9bd7-5e91718fb237", "Upright Row", ExerciseCategory.SHOULDERS, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        // ---- Biceps ----
        seed("3b5f2833-1ec6-4794-a16c-3b4ffc1032fd", "Barbell Curl", ExerciseCategory.BICEPS, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("78b24e13-03cb-41fe-89dc-0ec6f7266f67", "Hammer Curl", ExerciseCategory.BICEPS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("645aa31a-6ada-475a-a07e-333271169ef4", "Incline Dumbbell Curl", ExerciseCategory.BICEPS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("8ecddcaf-8e69-4fdd-b1a7-1686c1c4fa4c", "Preacher Curl", ExerciseCategory.BICEPS, "EZ Bar", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("f6f0811a-3547-4f4c-b63c-b2a0f640c0da", "Concentration Curl", ExerciseCategory.BICEPS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        // ---- Triceps ----
        seed("8d6c6dfe-0506-460d-a767-0e1e63c16050", "Triceps Pushdown", ExerciseCategory.TRICEPS, "Cable", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("8d96d0f0-35b4-4743-bdb1-52bff97129d3", "Overhead Triceps Extension", ExerciseCategory.TRICEPS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("ea0a1f04-90f8-49ec-be07-ba4623e680b1", "Close-Grip Bench Press", ExerciseCategory.TRICEPS, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("ff48879e-3699-4da4-b92c-1a8f0eed3396", "Bench Dip", ExerciseCategory.TRICEPS, "Bodyweight", ExerciseType.BODYWEIGHT_ONLY, WeightConvention.NONE),
        seed("1c21ce82-5f07-459b-897c-ba62a11c1519", "Triceps Kickback", ExerciseCategory.TRICEPS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        // ---- Legs ----
        seed("347728ca-668c-479c-8243-5831046767f2", "Squat", ExerciseCategory.LEGS, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("590cc555-089e-4fcc-adb8-640f1625b00d", "Leg Press", ExerciseCategory.LEGS, "Machine", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("b22dbc7f-626a-4290-93be-ba4e0e55c006", "Leg Extension", ExerciseCategory.LEGS, "Machine", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("c74bc42f-6086-4730-888e-6af1eace6862", "Leg Curl", ExerciseCategory.LEGS, "Machine", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("cd51b234-53ed-466d-92d1-eb807d5f5ebe", "Goblet Squat", ExerciseCategory.LEGS, "Kettlebell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("d19546c3-040f-4dda-b90a-e45e3ed4dd73", "Walking Lunge", ExerciseCategory.LEGS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("32bea05e-0650-43a5-953d-069f61bb1d6e", "Bulgarian Split Squat", ExerciseCategory.LEGS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("96f34afc-484f-4560-b631-ef71857678c8", "Standing Calf Raise", ExerciseCategory.LEGS, "Machine", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        // Catalog additions (new fixed UUIDs generated once, never reused — see lifecycle).
        seed("c861db39-6424-404b-a4d3-e6a0a054fdce", "Spanish Squat Isometric", ExerciseCategory.LEGS, "Band", ExerciseType.TIMED, WeightConvention.NONE),
        seed("ce103789-713e-43b4-98cc-9181058801d4", "Tempo Split Squat", ExerciseCategory.LEGS, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("0905ebf1-9c1d-4501-806d-d187cd717e78", "Copenhagen Plank", ExerciseCategory.LEGS, "Bodyweight", ExerciseType.TIMED, WeightConvention.NONE),
        // ---- Glutes ----
        seed("d6a0212a-7932-4cba-9890-7ab4427cebd1", "Hip Thrust", ExerciseCategory.GLUTES, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("99aae7c4-622c-4e4f-86c2-19dbf7016bff", "Romanian Deadlift", ExerciseCategory.GLUTES, "Barbell", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        seed("8bd9b26c-33e0-4784-91b9-1e68381ba815", "Cable Kickback", ExerciseCategory.GLUTES, "Cable", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        // ---- Core ----
        seed("aceb972a-bf22-4b78-a29e-0bd629c21c74", "Plank", ExerciseCategory.CORE, null, ExerciseType.TIMED, WeightConvention.NONE),
        seed("d9f1e7a4-bcd0-4b00-a8af-ed6d22ede052", "Side Plank", ExerciseCategory.CORE, null, ExerciseType.TIMED, WeightConvention.NONE),
        seed("84c21426-6e5a-4f0e-b0ee-c70c2d68340f", "Crunches", ExerciseCategory.CORE, "Bodyweight", ExerciseType.BODYWEIGHT_PLUS_LOAD, WeightConvention.COMBINED_TOTAL),
        seed("b3266e58-74d6-45fd-8593-b13094bd14ff", "Hanging Leg Raise", ExerciseCategory.CORE, "Bodyweight", ExerciseType.BODYWEIGHT_ONLY, WeightConvention.NONE),
        seed("ca9eafa1-179d-43cb-af14-db97222ae6d6", "Cable Crunch", ExerciseCategory.CORE, "Cable", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
        // ---- Cardio ----
        seed("3074591c-4532-43eb-a56e-7539a7343a87", "Treadmill", ExerciseCategory.CARDIO, null, ExerciseType.TIMED, WeightConvention.NONE),
        seed("ccd694da-67ae-493d-a76c-99243e2b8ac8", "Stationary Bike", ExerciseCategory.CARDIO, null, ExerciseType.TIMED, WeightConvention.NONE),
        seed("0bdad433-6e99-412a-a421-48a7c5fd8174", "Rowing Machine", ExerciseCategory.CARDIO, null, ExerciseType.TIMED, WeightConvention.NONE),
        seed("a4a0cc61-bada-433d-bfda-fdea6df85654", "Jump Rope", ExerciseCategory.CARDIO, null, ExerciseType.TIMED, WeightConvention.NONE),
        // ---- Other ----
        seed("7f4ecfe5-e208-4d8a-b00d-40bb9d716ab8", "Farmer's Carry", ExerciseCategory.OTHER, "Dumbbell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("942a9a9f-f3f8-4360-8ceb-626b0ea08491", "Kettlebell Swing", ExerciseCategory.OTHER, "Kettlebell", ExerciseType.WEIGHTED, WeightConvention.PER_ITEM),
        seed("df2a4709-587c-4573-807e-a22f0e76e16f", "Burpee", ExerciseCategory.OTHER, "Bodyweight", ExerciseType.REP_ONLY, WeightConvention.NONE),
        seed("92e9aa69-0eca-4f37-b438-0d7c4ea1d078", "Sled Push", ExerciseCategory.OTHER, "Sled", ExerciseType.WEIGHTED, WeightConvention.COMBINED_TOTAL),
    )

    /**
     * Frozen catalog CORRECTIONS for EXISTING installs — built-in rows whose shipped
     * configuration was wrong. [com.liftlog.app.data.repo.ExerciseRepository.ensureCatalogSeeded]
     * applies each one as a CONDITIONAL update that rewrites the row ONLY while it still holds
     * the old shipped values (legacy type + load mode + weight convention): a row the user has
     * already edited in those dimensions keeps the owner's value, a custom exercise that merely
     * shares the name never matches, and an already-corrected row is a no-op. The update bumps
     * `updated_at`. Frozen session-exercise snapshots in past workouts are NEVER changed — an
     * in-progress workout keeps its snapshot; the correction only affects the library row and
     * future sessions.
     *
     * Currently one entry — Push-up shipped as BODYWEIGHT_PLUS_LOAD + COMBINED_TOTAL (a weight
     * field) but is a bodyweight-only movement, corrected to BODYWEIGHT_ONLY + NONE. Future
     * corrections append NEW entries here; existing entries stay frozen (one-shot, conditional,
     * idempotent).
     */
    val catalogCorrections: List<CatalogCorrection> = listOf(
        CatalogCorrection(
            exerciseId = "2417a0c4-0157-481b-bbf4-ecb5836a8189", // Push-up
            oldExerciseType = ExerciseType.BODYWEIGHT_PLUS_LOAD,
            oldLoadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
            oldWeightConvention = WeightConvention.COMBINED_TOTAL,
            newExerciseType = ExerciseType.BODYWEIGHT_ONLY,
            newLoadMode = LoadMode.BODYWEIGHT_ONLY,
            newWeightConvention = WeightConvention.NONE,
        ),
    )

    private fun seed(
        exerciseId: String,
        name: String,
        category: ExerciseCategory,
        equipment: String?,
        exerciseType: ExerciseType,
        weightConvention: WeightConvention,
    ) = ExerciseEntity(
        exerciseId = exerciseId,
        name = name,
        category = category,
        equipment = equipment,
        exerciseType = exerciseType,
        weightConvention = weightConvention,
        // Task 7: derive the authoritative configuration from the legacy type with the
        // approved §24A.3 mapping — identical to the migration backfill, so seeded rows and
        // migrated rows agree row-for-row.
        measurementMode = exerciseType.legacyMeasurementMode,
        loadMode = exerciseType.legacyLoadMode,
        // Exercise-level target ranges stay unspecified in the catalog; routines and sets
        // define targets (plan §6.3/§7.2). Users may set them on custom exercises.
        defaultRepMin = null,
        defaultRepMax = null,
        isCustom = false,
        isArchived = false,
        createdAt = CATALOG_FROZEN_AT,
        updatedAt = CATALOG_FROZEN_AT,
    )
}

/**
 * One frozen-catalog correction: the shipped values a built-in row must STILL hold for the
 * correction to apply, and the values it is corrected to. See [SeedExercises.catalogCorrections].
 */
data class CatalogCorrection(
    val exerciseId: String,
    val oldExerciseType: ExerciseType,
    val oldLoadMode: LoadMode,
    val oldWeightConvention: WeightConvention,
    val newExerciseType: ExerciseType,
    val newLoadMode: LoadMode,
    val newWeightConvention: WeightConvention,
)