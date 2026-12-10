package com.liftlog.app.domain.model

/**
 * What an exercise measures per set (Task 7, plan §24A.3 / ARCHITECTURE.md §20.2 —
 * approved D-T7-1, 2026-12-10). Independent of [LoadMode] and [WeightConvention]: a timed
 * exercise may be weighted (weighted plank, weighted dead hang).
 *
 * Stored as TEXT enum names via the Room converter convention (ARCHITECTURE.md §5.1).
 */
enum class MeasurementMode {
    /** Counted repetitions; duration columns stay null. */
    REPS,

    /** Timed holds; repetition columns stay null. */
    DURATION,

    /** Reps, duration, or both per set (either channel may be populated; a completed set
     *  records at least one channel). */
    REPS_AND_DURATION,
}

/** Whether the set row offers a repetition input in this mode (Task 7 §24A.5). */
val MeasurementMode.showsReps: Boolean get() = this != MeasurementMode.DURATION

/** Whether the set row offers a duration (seconds) input in this mode (Task 7 §24A.5). */
val MeasurementMode.showsDuration: Boolean get() = this != MeasurementMode.REPS

/**
 * How an exercise handles external load (Task 7, plan §24A.3 — approved D-T7-1). The new
 * authoritative load-handling dimension; it REPLACES the dual-meaning [ExerciseType] coupling
 * in validation (ARCHITECTURE.md §20.2). [ExerciseType] itself is retained as a deprecated
 * legacy classification — never rewritten, never authoritative.
 *
 * Stored as TEXT enum names via the Room converter convention (ARCHITECTURE.md §5.1).
 */
enum class LoadMode {
    /** External load is the exercise's weight (legacy WEIGHTED). */
    EXTERNAL_WEIGHT,

    /** Bodyweight movement plus optional external load (legacy BODYWEIGHT_PLUS_LOAD). */
    BODYWEIGHT_PLUS_LOAD,

    /** Bodyweight movement only; no external load. */
    BODYWEIGHT_ONLY,

    /** No external load is recorded; the model makes no bodyweight-only claim
     *  (legacy REP_ONLY and legacy TIMED — the truthful neutral backfill). */
    NO_EXTERNAL_LOAD,
}

/**
 * Whether a set of this load mode may record an external weight (Task 7 validation, keyed on
 * the session-exercise snapshot — plan §24A.5). Mirrored by the repository validation boundary.
 */
val LoadMode.allowsExternalWeight: Boolean
    get() = this == LoadMode.EXTERNAL_WEIGHT || this == LoadMode.BODYWEIGHT_PLUS_LOAD

/** Whether this load mode records external weight with an explicit per-item/total convention. */
val LoadMode.tracksWeightConvention: Boolean get() = allowsExternalWeight

/**
 * The deterministic frozen legacy alias written to [Exercise.exerciseType] for exercises saved
 * through the new model (plan §24A.3): the shim only keeps the legacy NOT NULL column
 * populated for legacy readers/exports — it is never used for validation, UI behavior, or
 * analytics, and it is never rewritten on existing rows.
 */
val LoadMode.legacyExerciseTypeAlias: ExerciseType
    get() = when (this) {
        LoadMode.EXTERNAL_WEIGHT -> ExerciseType.WEIGHTED
        LoadMode.BODYWEIGHT_PLUS_LOAD -> ExerciseType.BODYWEIGHT_PLUS_LOAD
        LoadMode.BODYWEIGHT_ONLY -> ExerciseType.BODYWEIGHT_ONLY
        LoadMode.NO_EXTERNAL_LOAD -> ExerciseType.REP_ONLY
    }

/**
 * Legacy → new mapping for EXISTING rows (migration backfill + catalog seeding; plan §24A.3
 * table). v1 validation guaranteed the pairings, so each mapping only declares what existing
 * rows already are — no stored value is reinterpreted.
 */
val ExerciseType.legacyMeasurementMode: MeasurementMode
    get() = if (this == ExerciseType.TIMED) MeasurementMode.DURATION else MeasurementMode.REPS

val ExerciseType.legacyLoadMode: LoadMode
    get() = when (this) {
        ExerciseType.WEIGHTED -> LoadMode.EXTERNAL_WEIGHT
        ExerciseType.BODYWEIGHT_PLUS_LOAD -> LoadMode.BODYWEIGHT_PLUS_LOAD
        ExerciseType.BODYWEIGHT_ONLY -> LoadMode.BODYWEIGHT_ONLY
        ExerciseType.REP_ONLY -> LoadMode.NO_EXTERNAL_LOAD
        ExerciseType.TIMED -> LoadMode.NO_EXTERNAL_LOAD
    }

/**
 * How an exercise tracks load (plan §6.2). Stored as TEXT enum names — never ordinals
 * (ARCHITECTURE.md §5.1) — and copied conceptually into analytics so charts/records never
 * mix conventions (ARCHITECTURE.md §5.2).
 */
enum class WeightConvention {
    /** Non-weighted exercise (e.g. timed plank). */
    NONE,

    /** Dumbbell-style: the logged weight is for ONE item. */
    PER_ITEM,

    /** Barbell-style: the logged weight is the COMBINED total load. */
    COMBINED_TOTAL,
}

/**
 * Exercise behavior classes (ARCHITECTURE.md §5.2 exercise_type).
 * Stored as TEXT enum names — never ordinals (ARCHITECTURE.md §5.1).
 */
enum class ExerciseType {
    /** Loaded work; weight is the primary metric. */
    WEIGHTED,

    /** Bodyweight movement plus optional external load (e.g. weighted pull-ups). */
    BODYWEIGHT_PLUS_LOAD,

    /** Bodyweight movement only; no external load. */
    BODYWEIGHT_ONLY,

    /** Repetition-only exercise; weight is never recorded. */
    REP_ONLY,

    /** Timed exercise (duration, not reps); actual reps stay null. */
    TIMED,
}

/**
 * Exercise library categories (plan §6.1). Stored as TEXT enum names
 * (ARCHITECTURE.md §5.1/§5.2 "enum-ish text: CHEST..OTHER").
 */
enum class ExerciseCategory {
    CHEST,
    BACK,
    SHOULDERS,
    BICEPS,
    TRICEPS,
    LEGS,
    GLUTES,
    CORE,
    CARDIO,
    OTHER,
}