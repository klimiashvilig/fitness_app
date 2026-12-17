package com.liftlog.app.data.backup

import com.liftlog.app.data.repo.Validation
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.VisualStyle

/**
 * Structural validation of a decoded backup payload (BACKUP.md — validation rules). Pure:
 * it never touches the database. The FIRST failure throws [BackupValidationException] with
 * a readable message.
 *
 * Deliberately structure-only: the snapshot-consistency checks from the repository
 * validation layer are NOT applied, so legacy anomaly row shapes that the shipped v1→v2
 * migration can produce (rep targets on DURATION-snapshot sets; weight under a no-load
 * snapshot) are accepted verbatim — a backup must restore exactly what it contains.
 */
object BackupValidator {

    /**
     * The restore band for rest-between-sets seconds: null (no rest planned) or a whole
     * number of seconds inside 0..86,400 — the same engineering band as duration targets.
     */
    private const val MIN_RESTORE_REST_SECONDS = 0
    private const val MAX_RESTORE_REST_SECONDS = 86_400

    fun validate(file: BackupFile) {
        // Rule f (all seven table keys present) is guaranteed by the strict codec: every
        // key is a required, non-nullable field, so a missing key fails at decode time.
        validateExercises(file.tables.exercises)
        validateUnique("workout_routines", file.tables.workoutRoutines.map { it.routineId })
        validateUnique("routine_exercises", file.tables.routineExercises.map { it.routineExerciseId })
        validateUnique("workout_sessions", file.tables.workoutSessions.map { it.sessionId })
        validateUnique("session_exercises", file.tables.sessionExercises.map { it.sessionExerciseId })
        validateUnique("set_entries", file.tables.setEntries.map { it.setId })
        validateUnique(
            "bodyweight_measurements",
            file.tables.bodyweightMeasurements.map { it.measurementId },
        )

        val routineIds = file.tables.workoutRoutines.mapTo(mutableSetOf()) { it.routineId }
        val exerciseIds = file.tables.exercises.mapTo(mutableSetOf()) { it.exerciseId }
        val sessionIds = file.tables.workoutSessions.mapTo(mutableSetOf()) { it.sessionId }
        val sessionExerciseIds = file.tables.sessionExercises.mapTo(mutableSetOf()) { it.sessionExerciseId }

        file.tables.routineExercises.forEach { row ->
            if (row.routineId !in routineIds) {
                throw BackupValidationException(
                    "Routine slot ${row.routineExerciseId} references unknown routine '${row.routineId}'.",
                )
            }
            if (row.exerciseId !in exerciseIds) {
                throw BackupValidationException(
                    "Routine slot ${row.routineExerciseId} references unknown exercise '${row.exerciseId}'.",
                )
            }
        }
        file.tables.sessionExercises.forEach { row ->
            if (row.sessionId !in sessionIds) {
                throw BackupValidationException(
                    "Session exercise ${row.sessionExerciseId} references unknown session '${row.sessionId}'.",
                )
            }
            if (row.exerciseId !in exerciseIds) {
                throw BackupValidationException(
                    "Session exercise ${row.sessionExerciseId} references unknown exercise '${row.exerciseId}'.",
                )
            }
        }
        file.tables.setEntries.forEach { row ->
            if (row.sessionExerciseId !in sessionExerciseIds) {
                throw BackupValidationException(
                    "Set ${row.setId} references unknown session exercise '${row.sessionExerciseId}'.",
                )
            }
        }

        file.tables.exercises.forEach { exercise ->
            parseEnum<ExerciseCategory>("exercises.${exercise.exerciseId}.category", exercise.category)
            parseEnum<ExerciseType>("exercises.${exercise.exerciseId}.exercise_type", exercise.exerciseType)
            parseEnum<LoadMode>("exercises.${exercise.exerciseId}.load_mode", exercise.loadMode)
            parseEnum<MeasurementMode>("exercises.${exercise.exerciseId}.measurement_mode", exercise.measurementMode)
            parseEnum<WeightConvention>("exercises.${exercise.exerciseId}.weight_convention", exercise.weightConvention)
        }
        file.tables.sessionExercises.forEach { row ->
            parseEnum<MeasurementMode>("session_exercises.${row.sessionExerciseId}.measurement_mode", row.measurementMode)
            parseEnum<LoadMode>("session_exercises.${row.sessionExerciseId}.load_mode", row.loadMode)
            parseEnum<WeightConvention>("session_exercises.${row.sessionExerciseId}.weight_convention", row.weightConvention)
            val rest = row.restSeconds
            if (rest != null && rest !in MIN_RESTORE_REST_SECONDS..MAX_RESTORE_REST_SECONDS) {
                throw BackupValidationException(
                    "Session exercise ${row.sessionExerciseId} has rest_seconds $rest; " +
                        "the restore band is null or " +
                        "$MIN_RESTORE_REST_SECONDS..$MAX_RESTORE_REST_SECONDS seconds.",
                )
            }
        }

        file.tables.setEntries.forEach { row -> validateSetEntry(row) }
        file.tables.bodyweightMeasurements.forEach { row ->
            if (row.weightKg < 0.0) {
                throw BackupValidationException(
                    "Bodyweight measurement ${row.measurementId} has a negative weight.",
                )
            }
            row.weightUnit?.let {
                parseEnum<WeightUnit>("bodyweight_measurements.${row.measurementId}.weight_unit", it)
            }
        }
        file.tables.setEntries.forEach { row ->
            row.weightUnit?.let {
                parseEnum<WeightUnit>("set_entries.${row.setId}.weight_unit", it)
            }
        }

        val unfinished = file.tables.workoutSessions.count { it.completedAt == null }
        if (unfinished > 1) {
            throw BackupValidationException(
                "The backup contains $unfinished unfinished workouts; at most one is allowed.",
            )
        }

        // Portable preferences: every non-null value must parse to the app's stored type, so
        // a hand-edited file can never write arbitrary strings into DataStore. A missing key
        // decodes to null and is accepted — the app default applies after restore.
        file.preferences.weightUnit?.let {
            parseEnum<WeightUnit>("preferences.weight_unit", it)
        }
        file.preferences.appearance?.let {
            parseEnum<AppearancePreference>("preferences.appearance", it)
        }
        file.preferences.visualStyle?.let {
            parseEnum<VisualStyle>("preferences.visual_style", it)
        }
    }

    private fun validateExercises(exercises: List<ExerciseDto>) {
        validateUnique("exercises", exercises.map { it.exerciseId })
    }

    private fun validateUnique(table: String, ids: List<String>) {
        val duplicates = ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (duplicates.isNotEmpty()) {
            throw BackupValidationException(
                "Table $table contains duplicate primary key(s): ${duplicates.joinToString()}.",
            )
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(field: String, value: String) {
        if (enumValues<T>().none { it.name == value }) {
            throw BackupValidationException(
                "Unknown $field value '$value' (expected one of " +
                    "${enumValues<T>().joinToString { it.name }}).",
            )
        }
    }

    /**
     * Basic value sanity only (weight >= 0, reps >= 0, rir 0..10, target min <= max,
     * duration in the shared engineering band). Snapshot-consistency rules are NOT applied —
     * legacy anomaly shapes are accepted verbatim.
     */
    private fun validateSetEntry(row: SetEntryDto) {
        if (row.weightKg != null && row.weightKg < 0.0) {
            throw BackupValidationException("Set ${row.setId} has a negative weight.")
        }
        if (row.actualReps != null && row.actualReps < 0) {
            throw BackupValidationException("Set ${row.setId} has a negative rep count.")
        }
        if (row.rir != null && row.rir !in 0..Validation.MAX_RIR) {
            throw BackupValidationException("Set ${row.setId} has RIR outside 0..${Validation.MAX_RIR}.")
        }
        if (row.targetRepMin != null && row.targetRepMax != null && row.targetRepMin > row.targetRepMax) {
            throw BackupValidationException(
                "Set ${row.setId} has a target rep range whose minimum exceeds its maximum.",
            )
        }
        val actualDuration = row.actualDurationSeconds
        if (actualDuration != null && actualDuration !in Validation.MIN_DURATION_SECONDS..Validation.MAX_DURATION_SECONDS) {
            throw BackupValidationException(
                "Set ${row.setId} has a duration outside " +
                    "${Validation.MIN_DURATION_SECONDS}..${Validation.MAX_DURATION_SECONDS} seconds.",
            )
        }
        val durationMin = row.targetDurationMinSeconds
        val durationMax = row.targetDurationMaxSeconds
        if (durationMin != null && durationMax != null && durationMin > durationMax) {
            throw BackupValidationException(
                "Set ${row.setId} has a target duration range whose minimum exceeds its maximum.",
            )
        }
        if (durationMin != null && durationMin !in Validation.MIN_DURATION_SECONDS..Validation.MAX_DURATION_SECONDS) {
            throw BackupValidationException(
                "Set ${row.setId} has a target duration minimum outside " +
                    "${Validation.MIN_DURATION_SECONDS}..${Validation.MAX_DURATION_SECONDS} seconds.",
            )
        }
        if (durationMax != null && durationMax !in Validation.MIN_DURATION_SECONDS..Validation.MAX_DURATION_SECONDS) {
            throw BackupValidationException(
                "Set ${row.setId} has a target duration maximum outside " +
                    "${Validation.MIN_DURATION_SECONDS}..${Validation.MAX_DURATION_SECONDS} seconds.",
            )
        }
    }
}