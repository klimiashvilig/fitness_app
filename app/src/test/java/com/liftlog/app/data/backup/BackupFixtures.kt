package com.liftlog.app.data.backup

/** Fixture builders for backup unit tests: a minimal VALID payload plus copy helpers. */
internal object BackupFixtures {

    fun validFile(): BackupFile = BackupFile(
        formatVersion = BackupCodec.FORMAT_VERSION,
        schemaVersion = 2,
        appVersionName = "0.1.0",
        exportedAtEpochMs = 1_796_428_800_123L,
        tables = validTables(),
        preferences = BackupPreferences(weightUnit = "LB", appearance = "DARK", visualStyle = "MODERN"),
    )

    fun validTables(): BackupTables = BackupTables(
        exercises = listOf(validExercise()),
        workoutRoutines = listOf(validRoutine()),
        routineExercises = listOf(validRoutineExercise()),
        workoutSessions = listOf(validSession()),
        sessionExercises = listOf(validSessionExercise()),
        setEntries = listOf(validSetEntry()),
        bodyweightMeasurements = listOf(validBodyweight()),
    )

    fun validExercise(id: String = "ex-1") = ExerciseDto(
        exerciseId = id,
        name = "Bench Press",
        category = "CHEST",
        equipment = "Barbell",
        exerciseType = "WEIGHTED",
        loadMode = "EXTERNAL_WEIGHT",
        measurementMode = "REPS",
        weightConvention = "COMBINED_TOTAL",
        defaultRepMin = 5,
        defaultRepMax = 8,
        defaultDurationMinSeconds = null,
        defaultDurationMaxSeconds = null,
        isCustom = false,
        isArchived = false,
        createdAt = 1_796_428_800_000L,
        updatedAt = 1_796_428_800_000L,
    )

    fun validRoutine(id: String = "rt-1") = RoutineDto(
        routineId = id,
        name = "Push day",
        description = null,
        createdAt = 1_796_428_800_000L,
        updatedAt = 1_796_428_800_000L,
    )

    fun validRoutineExercise(id: String = "re-1") = RoutineExerciseDto(
        routineExerciseId = id,
        routineId = "rt-1",
        exerciseId = "ex-1",
        exerciseOrder = 1,
        targetSets = 3,
        defaultRepMin = 5,
        defaultRepMax = 8,
        defaultDurationMinSeconds = null,
        defaultDurationMaxSeconds = null,
        defaultRestSeconds = 90,
    )

    /** A COMPLETED session by default; pass completedAt = null for an unfinished one. */
    fun validSession(id: String = "se-1", completedAt: Long? = 1_796_428_900_000L) = SessionDto(
        sessionId = id,
        routineId = "rt-1",
        routineNameSnapshot = "Push day",
        sessionName = "Morning workout",
        startedAt = 1_796_428_800_000L,
        completedAt = completedAt,
        notes = null,
        createdAt = 1_796_428_800_000L,
        updatedAt = 1_796_428_900_000L,
    )

    fun validSessionExercise(id: String = "sx-1") = SessionExerciseDto(
        sessionExerciseId = id,
        sessionId = "se-1",
        exerciseId = "ex-1",
        exerciseOrder = 1,
        notes = null,
        measurementMode = "REPS",
        loadMode = "EXTERNAL_WEIGHT",
        weightConvention = "COMBINED_TOTAL",
    )

    fun validSetEntry(id: String = "st-1") = SetEntryDto(
        setId = id,
        sessionExerciseId = "sx-1",
        setNumber = 1,
        weightKg = 82.5,
        actualReps = 8,
        targetRepMin = 5,
        targetRepMax = 8,
        actualDurationSeconds = null,
        targetDurationMinSeconds = null,
        targetDurationMaxSeconds = null,
        isWarmup = false,
        isCompleted = true,
        rir = 2,
        createdAt = 1_796_428_800_000L,
        updatedAt = 1_796_428_800_000L,
    )

    fun validBodyweight(id: String = "bw-1") = BodyweightDto(
        measurementId = id,
        measuredAt = 1_796_428_800_000L,
        weightKg = 82.5,
        notes = null,
        createdAt = 1_796_428_800_000L,
        updatedAt = 1_796_428_800_000L,
    )
}