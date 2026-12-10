package com.liftlog.app.data.repo

import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.WorkoutSession
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * JVM tests for the repository validation layer — the enforcement point for the value
 * invariants of ARCHITECTURE.md §5.3 (Room's annotation DSL cannot express SQLite CHECK
 * constraints; see the Task 2 decision recorded in the plan §27 decision log).
 *
 * These are the same invariants the instrumentation tests exercise end-to-end through the
 * real database; here they are proven as pure functions without Android (ARCHITECTURE.md §16.1).
 */
class RepositoryValidationTest {

    // ---- Exercise ----

    @Test
    fun exerciseRejectsBlankName() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(exercise(name = "   "))
        }
    }

    @Test
    fun exerciseAcceptsFullOrNoDefaultRepRange() {
        Validation.requireExercise(exercise(defaultRepMin = 5, defaultRepMax = 8))
        Validation.requireExercise(exercise(defaultRepMin = null, defaultRepMax = null))
    }

    @Test
    fun exerciseRejectsInvertedDefaultRepRange() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(exercise(defaultRepMin = 8, defaultRepMax = 5))
        }
    }

    @Test
    fun exerciseRejectsHalfSpecifiedDefaultRepRange() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(exercise(defaultRepMin = 5, defaultRepMax = null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(exercise(defaultRepMin = null, defaultRepMax = 5))
        }
    }

    // ---- Load mode vs weight-convention consistency (Task 7, plan §24A.3/§24A.5) ----

    @Test
    fun exerciseRejectsLoadedLoadModesWithoutConvention() {
        // EXTERNAL_WEIGHT / BODYWEIGHT_PLUS_LOAD must state PER_ITEM or COMBINED_TOTAL — the
        // dumbbell convention may never be implicit (analytics must not mix conventions).
        // This REPLACES the v1 exercise_type coupling (Task 7): load handling is its own
        // dimension, independent of what the exercise measures.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(
                exercise().copy(loadMode = LoadMode.EXTERNAL_WEIGHT, weightConvention = WeightConvention.NONE),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(
                exercise().copy(
                    loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
                    weightConvention = WeightConvention.NONE,
                ),
            )
        }
    }

    @Test
    fun exerciseRejectsConventionForNonLoadedLoadModes() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(
                exercise().copy(
                    loadMode = LoadMode.BODYWEIGHT_ONLY,
                    weightConvention = WeightConvention.COMBINED_TOTAL,
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireExercise(
                exercise().copy(
                    loadMode = LoadMode.NO_EXTERNAL_LOAD,
                    weightConvention = WeightConvention.PER_ITEM,
                ),
            )
        }
        // A TIMED exercise is representable WITH external weight — measurement and load are
        // independent (plan §24A.1): DURATION + EXTERNAL_WEIGHT + PER_ITEM is valid.
        Validation.requireExercise(
            exercise().copy(
                measurementMode = MeasurementMode.DURATION,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                weightConvention = WeightConvention.PER_ITEM,
            ),
        )
    }

    @Test
    fun exerciseAcceptsConsistentLoadModeConventionPairs() {
        Validation.requireExercise(
            exercise().copy(loadMode = LoadMode.EXTERNAL_WEIGHT, weightConvention = WeightConvention.PER_ITEM),
        )
        Validation.requireExercise(
            exercise().copy(
                loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
                weightConvention = WeightConvention.COMBINED_TOTAL,
            ),
        )
        Validation.requireExercise(
            exercise().copy(loadMode = LoadMode.BODYWEIGHT_ONLY, weightConvention = WeightConvention.NONE),
        )
        Validation.requireExercise(
            exercise().copy(loadMode = LoadMode.NO_EXTERNAL_LOAD, weightConvention = WeightConvention.NONE),
        )
        // All three measurement modes are valid under any consistent load pairing — the
        // dimensions are independent.
        MeasurementMode.entries.forEach { mode ->
            Validation.requireExercise(
                exercise().copy(loadMode = LoadMode.EXTERNAL_WEIGHT, measurementMode = mode),
            )
        }
    }

    // ---- Routine ----

    @Test
    fun routineRejectsBlankName() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireRoutine(routine(name = ""))
        }
    }

    @Test
    fun routineExerciseRejectsBadOrderAndTargets() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireRoutineExercise(routineExercise(exerciseOrder = 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireRoutineExercise(routineExercise(targetSets = 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireRoutineExercise(routineExercise(defaultRestSeconds = -1))
        }
        Validation.requireRoutineExercise(routineExercise(exerciseOrder = 1, targetSets = 3))
    }

    // ---- Session ----

    @Test
    fun sessionRejectsCompletionBeforeStart() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSession(session(startedAt = 2_000L, completedAt = 1_000L))
        }
        Validation.requireSession(session(startedAt = 1_000L, completedAt = null))
        Validation.requireSession(session(startedAt = 1_000L, completedAt = 1_000L))
    }

    @Test
    fun sessionRejectsBlankNameAndNonPositiveStartedAt() {
        // Task 4 start flows create sessions; the boundary rejects unusable identity/timestamps.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSession(session(startedAt = 1_000L, completedAt = null).copy(sessionName = "  "))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSession(session(startedAt = 0L, completedAt = null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSession(session(startedAt = -1L, completedAt = null))
        }
    }

    @Test
    fun sessionExerciseOrderingMustBeAContiguousPermutation() {
        Validation.requireSessionExerciseOrdering(
            listOf(sessionExercise(1), sessionExercise(2), sessionExercise(3)),
        )
        Validation.requireSessionExerciseOrdering(emptyList())
        // Gaps, duplicates, and zero/negative orders are all rejected at the boundary.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSessionExerciseOrdering(listOf(sessionExercise(1), sessionExercise(3)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSessionExerciseOrdering(listOf(sessionExercise(1), sessionExercise(1)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSessionExerciseOrdering(listOf(sessionExercise(0), sessionExercise(1)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSessionExerciseOrdering(listOf(sessionExercise(2), sessionExercise(3)))
        }
    }

    @Test
    fun setOrderingMustBeAContiguousPermutation() {
        Validation.requireSetOrdering(
            listOf(setEntry(setNumber = 1), setEntry(setNumber = 2).copy(setId = "b"), setEntry(setNumber = 3).copy(setId = "c")),
        )
        Validation.requireSetOrdering(emptyList())
        // A gap (1 then 3) is not a normalized ordering.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetOrdering(listOf(setEntry(setNumber = 1), setEntry(setNumber = 3).copy(setId = "b")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetOrdering(listOf(setEntry(setNumber = 1), setEntry(setNumber = 1).copy(setId = "b")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetOrdering(listOf(setEntry(setNumber = 2), setEntry(setNumber = 3).copy(setId = "b")))
        }
    }

    // ---- SetEntry (the §5.3 invariant core) ----

    @Test
    fun setRejectsNegativeWeight() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(weightKg = -0.5))
        }
        Validation.requireSetEntry(setEntry(weightKg = null))
        Validation.requireSetEntry(setEntry(weightKg = 0.0))
        Validation.requireSetEntry(setEntry(weightKg = 100.25))
    }

    @Test
    fun setRejectsNegativeReps() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(actualReps = -1))
        }
        Validation.requireSetEntry(setEntry(actualReps = null))
        Validation.requireSetEntry(setEntry(actualReps = 0))
    }

    @Test
    fun setRequiresFullTargetRangeWhenSpecified() {
        // Both null = explicit Unspecified bucket — allowed (§8.1).
        Validation.requireSetEntry(setEntry(targetRepMin = null, targetRepMax = null))
        // Both present and ordered — allowed.
        Validation.requireSetEntry(setEntry(targetRepMin = 4, targetRepMax = 6))
        // Half-specified — rejected (buckets are exact pairs, §8.1).
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(targetRepMin = 4, targetRepMax = null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(targetRepMin = null, targetRepMax = 6))
        }
        // Inverted — rejected.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(targetRepMin = 6, targetRepMax = 4))
        }
    }

    @Test
    fun setRejectsRirOutsideZeroToTen() {
        Validation.requireSetEntry(setEntry(rir = null))
        Validation.requireSetEntry(setEntry(rir = 0))
        Validation.requireSetEntry(setEntry(rir = 10))
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(rir = -1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(rir = 11))
        }
    }

    @Test
    fun setRejectsZeroSetNumber() {
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(setNumber = 0))
        }
        Validation.requireSetEntry(setEntry(setNumber = 1))
    }

    // ---- Task 7: duration values and the snapshot-keyed set rules ----

    @Test
    fun setDurationMustBeWithinTheEngineeringBand() {
        // 1..86 400 s or null; 0, negatives, and absurd values are rejected (§24A.5).
        Validation.requireSetEntry(setEntry(actualDurationSeconds = null))
        Validation.requireSetEntry(setEntry(actualDurationSeconds = 1))
        Validation.requireSetEntry(setEntry(actualDurationSeconds = 86_400))
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(actualDurationSeconds = 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(actualDurationSeconds = -5))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(actualDurationSeconds = 86_401))
        }
    }

    @Test
    fun setDurationTargetRangeFollowsTheRepAllOrNothingRule() {
        Validation.requireSetEntry(
            setEntry(targetDurationMinSeconds = null, targetDurationMaxSeconds = null),
        )
        Validation.requireSetEntry(setEntry(targetDurationMinSeconds = 30, targetDurationMaxSeconds = 45))
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(targetDurationMinSeconds = 30, targetDurationMaxSeconds = null))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(targetDurationMinSeconds = 45, targetDurationMaxSeconds = 30))
        }
        // A target outside the sanity band is nonsensical and rejected.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntry(setEntry(targetDurationMinSeconds = 0, targetDurationMaxSeconds = 45))
        }
    }

    @Test
    fun repsModeSetsMustNotRecordDuration() {
        val snapshot = sessionExercise(
            measurementMode = MeasurementMode.REPS,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
        )
        Validation.requireSetEntryForSnapshot(
            setEntry(actualReps = 8, weightKg = 60.0),
            snapshot,
        )
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(
                setEntry(actualDurationSeconds = 30),
                snapshot,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(
                setEntry(targetDurationMinSeconds = 30, targetDurationMaxSeconds = 45),
                snapshot,
            )
        }
    }

    @Test
    fun durationModeSetsMustNotRecordReps() {
        val snapshot = sessionExercise(
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.NO_EXTERNAL_LOAD,
            weightConvention = WeightConvention.NONE,
        )
        Validation.requireSetEntryForSnapshot(
            setEntry(weightKg = null, actualReps = null, targetRepMin = null, targetRepMax = null,
                actualDurationSeconds = 38),
            snapshot,
        )
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(
                setEntry(weightKg = null, actualDurationSeconds = 38).copy(actualReps = 10),
                snapshot,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(
                setEntry(
                    weightKg = null, actualReps = null, actualDurationSeconds = 38,
                    targetRepMin = 4, targetRepMax = 6,
                ),
                snapshot,
            )
        }
    }

    @Test
    fun repsAndDurationCompletedSetsRecordAtLeastOneChannel() {
        val snapshot = sessionExercise(measurementMode = MeasurementMode.REPS_AND_DURATION)
        // Completed with reps, duration, or both — all valid.
        Validation.requireSetEntryForSnapshot(
            setEntry(isCompleted = true, actualReps = 8),
            snapshot,
        )
        Validation.requireSetEntryForSnapshot(
            setEntry(isCompleted = true, actualReps = null, actualDurationSeconds = 40),
            snapshot,
        )
        Validation.requireSetEntryForSnapshot(
            setEntry(isCompleted = true, actualReps = 8, actualDurationSeconds = 40),
            snapshot,
        )
        // Completed with NEITHER channel — rejected.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(
                setEntry(isCompleted = true, actualReps = null),
                snapshot,
            )
        }
        // Incomplete sets may leave channels empty in EVERY mode.
        Validation.requireSetEntryForSnapshot(
            setEntry(isCompleted = false, actualReps = null),
            snapshot,
        )
    }

    @Test
    fun externalWeightIsOnlyPermittedUnderLoadedLoadSnapshots() {
        // A BODYWEIGHT_ONLY / NO_EXTERNAL_LOAD session exercise never accepts a weight value —
        // keyed on the SNAPSHOT, never on the current library exercise (§24A.5).
        val noLoad = sessionExercise(
            measurementMode = MeasurementMode.REPS,
            loadMode = LoadMode.NO_EXTERNAL_LOAD,
            weightConvention = WeightConvention.NONE,
        )
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(setEntry(weightKg = 10.0), noLoad)
        }
        Validation.requireSetEntryForSnapshot(
            setEntry(weightKg = null, actualReps = 12),
            noLoad,
        )
        // The same set IS valid under a loaded snapshot — the library row is irrelevant here.
        Validation.requireSetEntryForSnapshot(
            setEntry(weightKg = 10.0),
            sessionExercise(loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD),
        )
    }

    @Test
    fun sessionScopeRechecksTheLoadConventionPair() {
        // Belt-and-braces: an inconsistent snapshot pair is rejected at session scope too.
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireSetEntryForSnapshot(
                setEntry(weightKg = null, actualReps = 5),
                sessionExercise(loadMode = LoadMode.EXTERNAL_WEIGHT, weightConvention = WeightConvention.NONE),
            )
        }
    }

    @Test
    fun snapshotRulesNeverLookAtTheCurrentLibraryConfiguration() {
        // The rules are pure functions over (set, snapshots): the same stored set validates
        // identically no matter what the exercise row says today — the acceptance property
        // behind "a later exercise edit can never reinterpret history" (§24A.5).
        val frozenDurationSnapshot = sessionExercise(
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
            weightConvention = WeightConvention.COMBINED_TOTAL,
        )
        val weightedHistoricalSet = setEntry(
            weightKg = 10.0,
            actualReps = null,
            targetRepMin = null,
            targetRepMax = null,
            actualDurationSeconds = 42,
        )
        Validation.requireSetEntryForSnapshot(weightedHistoricalSet, frozenDurationSnapshot)
    }

    // ---- Bodyweight ----

    @Test
    fun bodyweightRejectsNonPositiveWeight() {
        // Task 5: a bodyweight must be positive — zero and negative are meaningless (§4).
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = -0.1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = 0.0))
        }
        Validation.requireBodyweight(bodyweight(weightKg = 0.1))
        Validation.requireBodyweight(bodyweight(weightKg = 82.35))
    }

    @Test
    fun bodyweightRejectsNonFiniteWeight() {
        // NaN and infinity can never be stored legitimately (Task 5 §4).
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = Double.NaN))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = Double.POSITIVE_INFINITY))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = Double.NEGATIVE_INFINITY))
        }
    }

    @Test
    fun bodyweightRejectsNonPositiveMeasuredAt() {
        // measured_at is a real timestamp: positive UTC millis, consistent with started_at (§4).
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = 80.0, measuredAt = 0L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            Validation.requireBodyweight(bodyweight(weightKg = 80.0, measuredAt = -1L))
        }
        Validation.requireBodyweight(bodyweight(weightKg = 80.0, measuredAt = 1L))
    }

    // ---- fixtures ----

    private fun exercise(
        name: String = "Bench Press",
        defaultRepMin: Int? = null,
        defaultRepMax: Int? = null,
    ) = Exercise(
        exerciseId = "ex-1",
        name = name,
        category = ExerciseCategory.CHEST,
        equipment = "Barbell",
        exerciseType = ExerciseType.WEIGHTED,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        measurementMode = MeasurementMode.REPS,
        weightConvention = WeightConvention.COMBINED_TOTAL,
        defaultRepMin = defaultRepMin,
        defaultRepMax = defaultRepMax,
        isCustom = false,
        isArchived = false,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun routine(name: String = "Push Day") = WorkoutRoutine(
        routineId = "r-1",
        name = name,
        description = null,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun routineExercise(
        exerciseOrder: Int = 1,
        targetSets: Int = 3,
        defaultRepMin: Int? = null,
        defaultRepMax: Int? = null,
        defaultRestSeconds: Int? = null,
    ) = RoutineExercise(
        routineExerciseId = "re-1",
        routineId = "r-1",
        exerciseId = "ex-1",
        exerciseOrder = exerciseOrder,
        targetSets = targetSets,
        defaultRepMin = defaultRepMin,
        defaultRepMax = defaultRepMax,
        defaultRestSeconds = defaultRestSeconds,
    )

    private fun session(startedAt: Long, completedAt: Long?) = WorkoutSession(
        sessionId = "s-1",
        routineId = null,
        routineNameSnapshot = null,
        sessionName = "Morning",
        startedAt = startedAt,
        completedAt = completedAt,
        notes = null,
        createdAt = startedAt,
        updatedAt = startedAt,
    )

    private fun sessionExercise(
        exerciseOrder: Int = 1,
        measurementMode: MeasurementMode = MeasurementMode.REPS,
        loadMode: LoadMode = LoadMode.EXTERNAL_WEIGHT,
        weightConvention: WeightConvention = WeightConvention.COMBINED_TOTAL,
    ) = SessionExercise(
        sessionExerciseId = "se-$exerciseOrder",
        sessionId = "s-1",
        exerciseId = "ex-1",
        exerciseOrder = exerciseOrder,
        notes = null,
        measurementMode = measurementMode,
        loadMode = loadMode,
        weightConvention = weightConvention,
    )

    private fun setEntry(
        setNumber: Int = 1,
        weightKg: Double? = 60.0,
        actualReps: Int? = 8,
        targetRepMin: Int? = null,
        targetRepMax: Int? = null,
        rir: Int? = null,
        isCompleted: Boolean = false,
        actualDurationSeconds: Int? = null,
        targetDurationMinSeconds: Int? = null,
        targetDurationMaxSeconds: Int? = null,
    ) = SetEntry(
        setId = "set-1",
        sessionExerciseId = "se-1",
        setNumber = setNumber,
        weightKg = weightKg,
        actualReps = actualReps,
        targetRepMin = targetRepMin,
        targetRepMax = targetRepMax,
        actualDurationSeconds = actualDurationSeconds,
        targetDurationMinSeconds = targetDurationMinSeconds,
        targetDurationMaxSeconds = targetDurationMaxSeconds,
        isWarmup = false,
        isCompleted = isCompleted,
        rir = rir,
        createdAt = 1L,
        updatedAt = 1L,
    )

    private fun bodyweight(weightKg: Double, measuredAt: Long = 1L) = BodyweightMeasurement(
        measurementId = "bw-1",
        measuredAt = measuredAt,
        weightKg = weightKg,
        notes = null,
        createdAt = 1L,
        updatedAt = 1L,
    )
}