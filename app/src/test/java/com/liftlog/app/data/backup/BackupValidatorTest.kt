package com.liftlog.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** One test per validation rule a–f, plus legacy-shape acceptance (BACKUP.md — validation). */
class BackupValidatorTest {

    private fun withTables(tables: BackupTables) = BackupFixtures.validFile().copy(tables = tables)

    private fun expectValidationFailure(file: BackupFile): BackupValidationException {
        try {
            BackupValidator.validate(file)
            fail("Expected BackupValidationException")
        } catch (error: BackupValidationException) {
            require(error.message!!.isNotBlank())
            return error
        }
        throw AssertionError("unreachable")
    }

    // ---- Rule a: unique primary keys within each table ----

    @Test
    fun duplicatePrimaryKeyInExercisesIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            exercises = listOf(
                BackupFixtures.validExercise(),
                BackupFixtures.validExercise().copy(name = "Copy"),
            ),
        )
        val error = expectValidationFailure(withTables(tables))
        require(error.message!!.contains("exercises"))
    }

    @Test
    fun duplicatePrimaryKeyInEveryOtherTableIsRejected() {
        val base = BackupFixtures.validTables()
        val cases = listOf(
            base.copy(workoutRoutines = base.workoutRoutines + base.workoutRoutines.first()) to "workout_routines",
            base.copy(
                routineExercises = base.routineExercises + base.routineExercises.first(),
            ) to "routine_exercises",
            base.copy(workoutSessions = base.workoutSessions + base.workoutSessions.first()) to "workout_sessions",
            base.copy(
                sessionExercises = base.sessionExercises + base.sessionExercises.first(),
            ) to "session_exercises",
            base.copy(setEntries = base.setEntries + base.setEntries.first()) to "set_entries",
            base.copy(
                bodyweightMeasurements = base.bodyweightMeasurements + base.bodyweightMeasurements.first(),
            ) to "bodyweight_measurements",
        )
        cases.forEach { (tables, tableName) ->
            val error = expectValidationFailure(withTables(tables))
            require(error.message!!.contains(tableName)) { "Expected table name in: ${error.message}" }
        }
    }

    // ---- Rule b: foreign keys resolve inside the payload ----

    @Test
    fun routineExerciseWithDanglingRoutineIdIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            routineExercises = listOf(BackupFixtures.validRoutineExercise().copy(routineId = "nope")),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("routine"))
    }

    @Test
    fun routineExerciseWithDanglingExerciseIdIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            routineExercises = listOf(BackupFixtures.validRoutineExercise().copy(exerciseId = "nope")),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("exercise"))
    }

    @Test
    fun sessionExerciseWithDanglingSessionIdIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            sessionExercises = listOf(BackupFixtures.validSessionExercise().copy(sessionId = "nope")),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("session"))
    }

    @Test
    fun sessionExerciseWithDanglingExerciseIdIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            sessionExercises = listOf(BackupFixtures.validSessionExercise().copy(exerciseId = "nope")),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("exercise"))
    }

    @Test
    fun setEntryWithDanglingSessionExerciseIdIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(sessionExerciseId = "nope")),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("session exercise"))
    }

    // ---- Rule: the v4 rest band (null or 0..86,400 seconds) ----

    @Test
    fun sessionExerciseRestSecondsAboveTheRestoreBandIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            sessionExercises = listOf(
                BackupFixtures.validSessionExercise().copy(restSeconds = 86_401),
            ),
        )
        require(
            expectValidationFailure(withTables(tables)).message!!.contains("rest_seconds"),
        )
    }

    @Test
    fun sessionExerciseRestSecondsBelowZeroIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            sessionExercises = listOf(
                BackupFixtures.validSessionExercise().copy(restSeconds = -1),
            ),
        )
        require(
            expectValidationFailure(withTables(tables)).message!!.contains("rest_seconds"),
        )
    }

    @Test
    fun sessionExerciseRestSecondsWithinTheRestoreBandIsAccepted() {
        listOf(null, 0, 45, 86_400).forEach { rest ->
            val tables = BackupFixtures.validTables().copy(
                sessionExercises = listOf(
                    BackupFixtures.validSessionExercise().copy(restSeconds = rest),
                ),
            )
            BackupValidator.validate(withTables(tables))
        }
    }

    // ---- Rule c: enum-valued columns parse ----

    @Test
    fun badExerciseEnumIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            exercises = listOf(BackupFixtures.validExercise().copy(loadMode = "NOT_A_LOAD_MODE")),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("load_mode"))
    }

    @Test
    fun badSessionExerciseEnumIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            sessionExercises = listOf(
                BackupFixtures.validSessionExercise().copy(measurementMode = "QUICK"),
            ),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("measurement_mode"))
    }

    // ---- Rule d: basic value sanity ----

    @Test
    fun negativeWeightIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(weightKg = -0.5)),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("weight"))
    }

    @Test
    fun negativeRepsIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(actualReps = -1)),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("rep"))
    }

    @Test
    fun rirOutsideZeroToTenIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(rir = 11)),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("RIR"))
    }

    @Test
    fun targetRepRangeMinAboveMaxIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(targetRepMin = 9, targetRepMax = 5)),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("rep range"))
    }

    @Test
    fun durationOutsideOneTo86400IsRejected() {
        val tooShort = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(actualDurationSeconds = 0)),
        )
        require(expectValidationFailure(withTables(tooShort)).message!!.contains("duration"))
        val tooLong = BackupFixtures.validTables().copy(
            setEntries = listOf(BackupFixtures.validSetEntry().copy(actualDurationSeconds = 86_401)),
        )
        require(expectValidationFailure(withTables(tooLong)).message!!.contains("duration"))
    }

    @Test
    fun targetDurationRangeMinAboveMaxIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            setEntries = listOf(
                BackupFixtures.validSetEntry().copy(targetDurationMinSeconds = 120, targetDurationMaxSeconds = 60),
            ),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("duration range"))
    }

    @Test
    fun negativeBodyweightWeightIsRejected() {
        val tables = BackupFixtures.validTables().copy(
            bodyweightMeasurements = listOf(BackupFixtures.validBodyweight().copy(weightKg = -1.0)),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("negative weight"))
    }

    // ---- Rule e: at most one unfinished session ----

    @Test
    fun twoUnfinishedSessionsAreRejected() {
        val tables = BackupFixtures.validTables().copy(
            workoutSessions = listOf(
                BackupFixtures.validSession("se-1", completedAt = null),
                BackupFixtures.validSession("se-2", completedAt = null),
            ),
        )
        require(expectValidationFailure(withTables(tables)).message!!.contains("unfinished"))
    }

    @Test
    fun oneUnfinishedSessionIsAccepted() {
        val tables = BackupFixtures.validTables().copy(
            workoutSessions = listOf(
                BackupFixtures.validSession("se-1", completedAt = null),
                BackupFixtures.validSession("se-2", completedAt = 1_796_428_900_000L),
            ),
        )
        BackupValidator.validate(withTables(tables))
    }

    // ---- Rule f: empty tables are fine; the valid fixture passes ----

    @Test
    fun allEmptyTablesAreValid() {
        BackupValidator.validate(
            withTables(
                BackupTables(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
            ),
        )
    }

    @Test
    fun validFixturePasses() {
        assertEquals(BackupFixtures.validFile(), BackupFixtures.validFile())
        BackupValidator.validate(BackupFixtures.validFile())
    }

    // ---- Legacy anomaly shapes from the shipped v1→v2 migration are accepted verbatim ----

    @Test
    fun legacyAnomalyShapesAreAccepted() {
        // L1: repetition targets recorded on a DURATION-snapshot session exercise.
        val durationSnapshot = BackupFixtures.validSessionExercise().copy(measurementMode = "DURATION")
        val legacyL1 = BackupFixtures.validTables().copy(
            sessionExercises = listOf(durationSnapshot),
            setEntries = listOf(
                BackupFixtures.validSetEntry().copy(
                    actualDurationSeconds = 60,
                    actualReps = 10,
                    targetRepMin = 5,
                    targetRepMax = 10,
                ),
            ),
        )
        BackupValidator.validate(withTables(legacyL1))

        // L2: external weight recorded under a no-load snapshot.
        val noLoadSnapshot = BackupFixtures.validSessionExercise().copy(
            measurementMode = "REPS",
            loadMode = "NO_EXTERNAL_LOAD",
            weightConvention = "NONE",
        )
        val legacyL2 = BackupFixtures.validTables().copy(
            sessionExercises = listOf(noLoadSnapshot),
            setEntries = listOf(BackupFixtures.validSetEntry().copy(weightKg = 20.0)),
        )
        BackupValidator.validate(withTables(legacyL2))
    }

    // ---- Portable preferences: only values that parse to the app's stored types ----

    @Test
    fun validPortablePreferencesAreAccepted() {
        BackupValidator.validate(
            BackupFixtures.validFile().copy(
                preferences = BackupPreferences(
                    weightUnit = "KG",
                    appearance = "LIGHT",
                    visualStyle = "RETRO",
                ),
            ),
        )
    }

    @Test
    fun unknownWeightUnitIsRejected() {
        val error = expectValidationFailure(
            BackupFixtures.validFile().copy(
                preferences = BackupPreferences(weightUnit = "STONE", appearance = "DARK"),
            ),
        )
        require(error.message!!.contains("preferences.weight_unit"))
    }

    @Test
    fun unknownAppearanceIsRejected() {
        val error = expectValidationFailure(
            BackupFixtures.validFile().copy(
                preferences = BackupPreferences(weightUnit = "LB", appearance = "NEON"),
            ),
        )
        require(error.message!!.contains("preferences.appearance"))
    }

    @Test
    fun unknownVisualStyleIsRejected() {
        val error = expectValidationFailure(
            BackupFixtures.validFile().copy(
                preferences = BackupPreferences(visualStyle = "ART_DECO"),
            ),
        )
        require(error.message!!.contains("preferences.visual_style"))
    }

    @Test
    fun missingPortablePreferenceKeysAreAccepted() {
        // The codec decodes a missing preference key to null; the validator accepts it and
        // the app default applies after restore (DataStoreBackupSettings removes null keys).
        BackupValidator.validate(BackupFixtures.validFile().copy(preferences = BackupPreferences()))
    }
}