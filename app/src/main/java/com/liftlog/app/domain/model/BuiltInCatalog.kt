package com.liftlog.app.domain.model

/**
 * Whether an exercise row differs from its frozen catalog definition in any CATALOG-OWNED
 * field — the fields "Restore original values" resets. Identity ([Exercise.exerciseId],
 * [Exercise.isCustom]), the archived state, and the timestamps are deliberately excluded:
 * restoring never archives/unarchives an exercise and never rewrites row metadata, so a row
 * that only differs in those fields still reads as "equals its catalog definition".
 *
 * [defaults] is the seed entity for the same frozen UUID (see
 * [com.liftlog.app.data.repo.ExerciseRepository.getBuiltInDefaults]); the comparison drives
 * the editor's restore-action visibility (hidden when the exercise is unmodified).
 */
fun Exercise.differsFromBuiltInCatalog(defaults: Exercise): Boolean =
    name != defaults.name ||
        category != defaults.category ||
        equipment != defaults.equipment ||
        exerciseType != defaults.exerciseType ||
        loadMode != defaults.loadMode ||
        measurementMode != defaults.measurementMode ||
        weightConvention != defaults.weightConvention ||
        defaultRepMin != defaults.defaultRepMin ||
        defaultRepMax != defaults.defaultRepMax ||
        defaultDurationMinSeconds != defaults.defaultDurationMinSeconds ||
        defaultDurationMaxSeconds != defaults.defaultDurationMaxSeconds
