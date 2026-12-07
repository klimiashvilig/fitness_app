package com.liftlog.app.data.repo

import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.WorkoutSession

/**
 * Value invariants for persisted records (ARCHITECTURE.md §5.3, plan §10/§11.3).
 *
 * The approved architecture lists these as SQLite CHECK constraints "where cheap". Room's
 * annotation DSL cannot express CHECK constraints (verified against Room 2.8.5 — the
 * @Entity/@ColumnInfo surface has no CHECK support), so the invariants are enforced here,
 * at the repository validation boundary — the only sanctioned write path (ARCHITECTURE.md §3
 * boundary rules; backup/restore imports insert via repositories/DAOs only after their own
 * full validation, ARCHITECTURE.md §11.4). Every check is covered by JVM unit tests
 * (RepositoryValidationTest) and mirrored by instrumentation tests.
 *
 * Semantics match ARCHITECTURE.md §5.3 + the §11.4 import validator:
 * - weight_kg >= 0 or NULL; bodyweight weight_kg positive and finite (Task 5) + measured_at > 0
 * - actual_reps >= 0 or NULL
 * - target rep range: both bounds NULL (the explicit "Unspecified" bucket) or both present
 *   with min <= max — a half-specified range is rejected (§8.1 buckets are exact pairs)
 * - rir in 0..10 or NULL
 * - ordering integers >= 1 (§11.4 "ordering ints >= 1")
 * - non-blank names for exercises, routines, and workout sessions
 * - started_at is a positive UTC-millisecond timestamp; completed_at >= started_at when both
 *   present (§11.4 timestamp sanity)
 * - session exercise order and set numbers are normalized permutations of 1..n inside the
 *   transactional reorder/bulk primitives (§5.3 — reordering may hold transient duplicates
 *   mid-transaction, so the normalized result is what is validated)
 * - exercise type vs weight convention agreement (loaded types state PER_ITEM/COMBINED_TOTAL;
 *   non-loaded types are NONE — plan §6.2, added in Task 3)
 *
 * These are pure functions so they are JVM-unit-testable without Android (ARCHITECTURE.md §16.1).
 */
internal object Validation {

    fun requireExercise(exercise: Exercise) {
        require(exercise.name.isNotBlank()) { "Exercise name must not be blank" }
        requireRepRange(exercise.defaultRepMin, exercise.defaultRepMax, "exercise default rep range")
        requireWeightConventionMatchesType(exercise)
    }

    fun requireRoutine(routine: WorkoutRoutine) {
        require(routine.name.isNotBlank()) { "Routine name must not be blank" }
    }

    fun requireRoutineExercise(routineExercise: RoutineExercise) {
        require(routineExercise.exerciseOrder >= 1) { "Routine exercise order must be >= 1" }
        require(routineExercise.targetSets >= 1) { "Target sets must be >= 1" }
        requireRepRange(
            routineExercise.defaultRepMin,
            routineExercise.defaultRepMax,
            "routine exercise default rep range",
        )
        require(routineExercise.defaultRestSeconds == null || routineExercise.defaultRestSeconds >= 0) {
            "Default rest seconds must be >= 0"
        }
    }

    fun requireSession(session: WorkoutSession) {
        require(session.sessionName.isNotBlank()) { "Session name must not be blank" }
        require(session.startedAt > 0) { "started_at must be a positive UTC millisecond timestamp" }
        require(session.completedAt == null || session.completedAt >= session.startedAt) {
            "completed_at must not precede started_at"
        }
    }

    /**
     * A session's exercise order must be a permutation of 1..n — no gaps, no duplicates,
     * nothing below 1 (ARCHITECTURE.md §5.3 "ordering integers >= 1"; §5.3 also documents that
     * reordering writes transient duplicates *inside* a transaction, so the normalized result
     * is what gets validated here).
     */
    fun requireSessionExerciseOrdering(exercises: List<SessionExercise>) {
        requireOrdering(
            exercises.map { it.exerciseOrder },
            "Session exercise order",
        )
    }

    /** Same 1..n normalization rule for the sets of one session exercise (§5.3). */
    fun requireSetOrdering(sets: List<SetEntry>) {
        requireOrdering(
            sets.map { it.setNumber },
            "Set number",
        )
    }

    /** An ordering is valid when it is exactly a permutation of 1..n (empty list allowed). */
    private fun requireOrdering(values: List<Int>, label: String) {
        if (values.isEmpty()) return
        require(values.min() == 1) { "$label must start at 1" }
        require(values.max() == values.size) { "$label must be contiguous 1..${values.size}" }
        require(values.distinct().size == values.size) { "$label values must be unique" }
    }

    fun requireSetEntry(setEntry: SetEntry) {
        require(setEntry.setNumber >= 1) { "Set number must be >= 1" }
        require(setEntry.weightKg == null || setEntry.weightKg >= 0.0) {
            "Weight must be >= 0 or null"
        }
        require(setEntry.actualReps == null || setEntry.actualReps >= 0) {
            "Actual reps must be >= 0 or null"
        }
        requireRepRange(setEntry.targetRepMin, setEntry.targetRepMax, "target rep range")
        require(setEntry.rir == null || setEntry.rir in 0..MAX_RIR) {
            "RIR must be within 0..$MAX_RIR"
        }
    }

    /**
     * A bodyweight measurement must carry a **positive, finite** kilogram value — zero and
     * negative weights are meaningless for body mass, and NaN/infinity can never be stored
     * legitimately (Task 5, `LIFTLOG_TASK5_PROMPT.md` §4). [measuredAt] must be a positive
     * UTC-millisecond timestamp, consistent with the session `started_at` rule; notes are
     * unconstrained nullable text (no rule to enforce).
     */
    fun requireBodyweight(measurement: BodyweightMeasurement) {
        require(measurement.weightKg.isFinite() && measurement.weightKg > 0.0) {
            "Bodyweight must be a positive, finite number of kilograms"
        }
        require(measurement.measuredAt > 0) {
            "measured_at must be a positive UTC millisecond timestamp"
        }
    }

    /** Both bounds NULL (Unspecified bucket) or both present with min <= max (§5.3/§8.1). */
    private fun requireRepRange(min: Int?, max: Int?, context: String) {
        if (min == null && max == null) return
        require(min != null && max != null) { "$context must specify both bounds or neither" }
        require(min!! <= max) { "$context minimum must not exceed maximum" }
        require(min >= 0) { "$context values must be >= 0" }
    }

    /**
     * Exercise type and weight convention must agree (plan §6.2, ARCHITECTURE.md §5.2):
     * loaded types (WEIGHTED, BODYWEIGHT_PLUS_LOAD) must state how load is tracked
     * (PER_ITEM = one dumbbell, COMBINED_TOTAL = total), and non-loaded types
     * (BODYWEIGHT_ONLY, REP_ONLY, TIMED) must be NONE. This keeps the dumbbell convention
     * explicit so analytics can never mix conventions (plan §6.2/§8.1).
     */
    private fun requireWeightConventionMatchesType(exercise: Exercise) {
        val loadsWeight = exercise.exerciseType == ExerciseType.WEIGHTED ||
            exercise.exerciseType == ExerciseType.BODYWEIGHT_PLUS_LOAD
        if (loadsWeight) {
            require(exercise.weightConvention != WeightConvention.NONE) {
                "${exercise.exerciseType} exercises must specify PER_ITEM or COMBINED_TOTAL"
            }
        } else {
            require(exercise.weightConvention == WeightConvention.NONE) {
                "${exercise.exerciseType} exercises must use the NONE weight convention"
            }
        }
    }

    const val MAX_RIR = 10
}