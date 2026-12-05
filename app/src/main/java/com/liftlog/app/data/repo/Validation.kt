package com.liftlog.app.data.repo

import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SetEntry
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
 * - weight_kg >= 0 or NULL; bodyweight weight_kg >= 0 (non-null)
 * - actual_reps >= 0 or NULL
 * - target rep range: both bounds NULL (the explicit "Unspecified" bucket) or both present
 *   with min <= max — a half-specified range is rejected (§8.1 buckets are exact pairs)
 * - rir in 0..10 or NULL
 * - ordering integers >= 1 (§11.4 "ordering ints >= 1")
 * - non-blank names for exercises and routines
 * - completed_at >= started_at when both present (§11.4 timestamp sanity)
 *
 * These are pure functions so they are JVM-unit-testable without Android (ARCHITECTURE.md §16.1).
 */
internal object Validation {

    fun requireExercise(exercise: Exercise) {
        require(exercise.name.isNotBlank()) { "Exercise name must not be blank" }
        requireRepRange(exercise.defaultRepMin, exercise.defaultRepMax, "exercise default rep range")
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
        require(session.completedAt == null || session.completedAt >= session.startedAt) {
            "completed_at must not precede started_at"
        }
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

    fun requireBodyweight(measurement: BodyweightMeasurement) {
        require(measurement.weightKg >= 0.0) { "Bodyweight must be >= 0" }
    }

    /** Both bounds NULL (Unspecified bucket) or both present with min <= max (§5.3/§8.1). */
    private fun requireRepRange(min: Int?, max: Int?, context: String) {
        if (min == null && max == null) return
        require(min != null && max != null) { "$context must specify both bounds or neither" }
        require(min!! <= max) { "$context minimum must not exceed maximum" }
        require(min >= 0) { "$context values must be >= 0" }
    }

    const val MAX_RIR = 10
}