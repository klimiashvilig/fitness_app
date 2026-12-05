package com.liftlog.app.domain.model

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