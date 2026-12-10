package com.liftlog.app.data.repo

import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SessionExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import com.liftlog.app.domain.model.WorkoutSession
import com.liftlog.app.domain.model.allowsExternalWeight
import com.liftlog.app.domain.model.showsDuration
import com.liftlog.app.domain.model.showsReps
import com.liftlog.app.domain.model.tracksWeightConvention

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
 * - load mode vs weight convention agreement (loaded modes state PER_ITEM/COMBINED_TOTAL;
 *   BODYWEIGHT_ONLY/NO_EXTERNAL_LOAD are NONE — Task 7, replacing the v1 `exercise_type`
 *   coupling; plan §24A.3/§24A.5)
 * - duration values/targets: seconds in the 1..86 400 s engineering band, all-or-nothing
 *   target ranges (Task 7, plan §24A.5)
 * - per-set channel exclusivity keyed on the SESSION-EXERCISE SNAPSHOT mode, plus the
 *   external-weight permission keyed on the load snapshot ([requireSetEntryForSnapshot])
 *
 * These are pure functions so they are JVM-unit-testable without Android (ARCHITECTURE.md §16.1).
 */
internal object Validation {

    fun requireExercise(exercise: Exercise) {
        require(exercise.name.isNotBlank()) { "Exercise name must not be blank" }
        requireRepRange(exercise.defaultRepMin, exercise.defaultRepMax, "exercise default rep range")
        requireDurationRange(
            exercise.defaultDurationMinSeconds,
            exercise.defaultDurationMaxSeconds,
            "exercise default duration range",
        )
        requireWeightConventionMatchesLoadMode(exercise)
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
        requireDurationRange(
            routineExercise.defaultDurationMinSeconds,
            routineExercise.defaultDurationMaxSeconds,
            "routine exercise default duration range",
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
        require(setEntry.actualDurationSeconds == null ||
            setEntry.actualDurationSeconds in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) {
            "Actual duration must be a whole number of seconds within " +
                "$MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS or null"
        }
        requireDurationRange(
            setEntry.targetDurationMinSeconds,
            setEntry.targetDurationMaxSeconds,
            "target duration range",
        )
        require(setEntry.rir == null || setEntry.rir in 0..MAX_RIR) {
            "RIR must be within 0..$MAX_RIR"
        }
    }

    /**
     * Snapshot-keyed set validation (Task 7, plan §24A.5): the governing rules for a set of a
     * session exercise come from that session exercise's IMMUTABLE configuration snapshots —
     * never from the current library exercise. Applied on every create and every edit, new and
     * historical alike, so a later exercise-library change can never invalidate a stored set.
     *
     * - Channel exclusivity per the measurement snapshot: `REPS` → duration columns null;
     *   `DURATION` → repetition columns null; `REPS_AND_DURATION` → either or both, and a
     *   COMPLETED set records at least one channel (incomplete sets may leave channels empty
     *   in every mode).
     * - External-weight permission per the load snapshot: a set may record a weight only when
     *   the load mode is EXTERNAL_WEIGHT or BODYWEIGHT_PLUS_LOAD.
     * - The load mode ↔ weight convention rule is re-checked at session scope against the
     *   snapshots (belt-and-braces; the snapshots are copied from an already-validated
     *   exercise).
     */
    fun requireSetEntryForSnapshot(setEntry: SetEntry, sessionExercise: SessionExercise) {
        requireSetEntry(setEntry)
        val mode = sessionExercise.measurementMode
        if (!mode.showsDuration) {
            require(
                setEntry.actualDurationSeconds == null &&
                    setEntry.targetDurationMinSeconds == null &&
                    setEntry.targetDurationMaxSeconds == null,
            ) { "A ${mode.name} set must not record duration values" }
        }
        if (!mode.showsReps) {
            require(
                setEntry.actualReps == null &&
                    setEntry.targetRepMin == null &&
                    setEntry.targetRepMax == null,
            ) { "A ${mode.name} set must not record repetition values" }
        }
        if (mode == MeasurementMode.REPS_AND_DURATION && setEntry.isCompleted) {
            require(setEntry.actualReps != null || setEntry.actualDurationSeconds != null) {
                "A completed reps-and-duration set must record reps, duration, or both"
            }
        }
        if (setEntry.weightKg != null) {
            require(sessionExercise.loadMode.allowsExternalWeight) {
                "This exercise does not record external weight " +
                    "(${sessionExercise.loadMode.name})"
            }
        }
        requireLoadModeConventionPair(sessionExercise.loadMode, sessionExercise.weightConvention)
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
     * Duration target range (Task 7, plan §24A.5): the rep all-or-nothing rule verbatim —
     * both bounds NULL (Unspecified) or both present — with each bound inside the same
     * 1..86 400 s sanity band as actual durations (a target outside it is nonsensical;
     * uniform bounds keep validation simple — engineering decision).
     */
    private fun requireDurationRange(min: Int?, max: Int?, context: String) {
        if (min == null && max == null) return
        require(min != null && max != null) { "$context must specify both bounds or neither" }
        require(min!! in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) {
            "$context minimum must be within " +
                "$MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS seconds"
        }
        require(max!! in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) {
            "$context maximum must be within " +
                "$MIN_DURATION_SECONDS..$MAX_DURATION_SECONDS seconds"
        }
        require(min <= max) { "$context minimum must not exceed maximum" }
    }

    /**
     * Load mode and weight convention must agree (Task 7, plan §24A.3 — REPLACES the v1
     * `exercise_type` coupling): loaded modes (EXTERNAL_WEIGHT, BODYWEIGHT_PLUS_LOAD) must
     * state how load is tracked (PER_ITEM = one dumbbell, COMBINED_TOTAL = total), and
     * BODYWEIGHT_ONLY / NO_EXTERNAL_LOAD must be NONE. This keeps the dumbbell convention
     * explicit so analytics can never mix conventions (plan §6.2/§8.1).
     */
    private fun requireWeightConventionMatchesLoadMode(exercise: Exercise) {
        requireLoadModeConventionPair(exercise.loadMode, exercise.weightConvention)
    }

    /** The shared load mode ↔ weight convention pair rule (exercise level and session scope). */
    private fun requireLoadModeConventionPair(loadMode: LoadMode, convention: WeightConvention) {
        if (loadMode.tracksWeightConvention) {
            require(convention != WeightConvention.NONE) {
                "$loadMode exercises must specify PER_ITEM or COMBINED_TOTAL"
            }
        } else {
            require(convention == WeightConvention.NONE) {
                "$loadMode exercises must use the NONE weight convention"
            }
        }
    }

    const val MAX_RIR = 10

    /**
     * Duration sanity band (Task 7, plan §24A.5) — an ENGINEERING limit, not a product rule:
     * it rejects meaningless/absurd values (0, negatives, unit mistakes, a 24 h ceiling) at
     * the write boundary.
     */
    const val MIN_DURATION_SECONDS = 1
    const val MAX_DURATION_SECONDS = 86_400
}