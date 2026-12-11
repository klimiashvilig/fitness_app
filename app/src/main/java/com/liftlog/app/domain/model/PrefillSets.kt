package com.liftlog.app.domain.model

/**
 * Opt-in prefill of one session exercise from a previous performance (plan §7.3, Task 4).
 *
 * Prefill is an **aid, not an assertion about today's performance**:
 *
 * - Only fields the user has not entered yet are filled. An existing set's weight, target
 *   range, reps, RIR, warm-up flag, and completion state are never overwritten — a half-typed
 *   or deliberately empty field keeps its current value, so the action can never silently
 *   discard entered data.
 * - `actualReps`, `actualDurationSeconds`, and `rir` are never carried forward: they are
 *   results, not plan. A previous rep count or hold duration is shown as history and must not
 *   become "today's" number (Task 7 extends the plan-vs-results rule to the duration channel).
 * - Target values are filled PER CHANNEL under the frozen session configuration
 *   ([measurementMode]/[allowsExternalWeight]): a rep target is only filled in rep-capable
 *   modes, a duration target only in duration-capable modes, and a previous weight only when
 *   the load mode records external load — a copied suggestion can never be invalid under the
 *   session's own snapshot rules (plan §24A.5/§24A.6).
 * - A completion flag is never copied: completion is derived from the logged channels, and
 *   prefilled rows carry no results, so they start not logged.
 * - The entered weight unit travels with a copied weight suggestion (it declares the
 *   number's unit; nothing is converted).
 * - Sets beyond the current exercise's count are appended as brand-new rows (fresh UUIDs via
 *   [newId]) so the prefilled rows are independent records, not shared with the source session.
 *
 * Pure Kotlin and deterministic given [newId], so the semantics are JVM-unit-testable
 * (ARCHITECTURE.md §16.1). The repository applies the result transactionally.
 */
fun prefillSets(
    sessionExerciseId: String,
    existing: List<SetEntry>,
    previous: List<SetEntry>,
    newId: () -> String = { newRecordId() },
    measurementMode: MeasurementMode = MeasurementMode.REPS,
    allowsExternalWeight: Boolean = true,
): List<SetEntry> {
    val ordered = existing.sortedBy { it.setNumber }
    val filled = ordered.mapIndexed { index, set ->
        val source = previous.getOrNull(index)
        if (source == null) {
            set
        } else {
            set.copy(
                weightKg = set.weightKg
                    ?: if (allowsExternalWeight) source.weightKg else null,
                // The entered unit travels with a copied weight suggestion — it declares the
                // number's unit, never converts it.
                weightUnit = set.weightUnit
                    ?: if (allowsExternalWeight) source.weightUnit else null,
                targetRepMin = set.targetRepMin
                    ?: if (measurementMode.showsReps) source.targetRepMin else null,
                targetRepMax = set.targetRepMax
                    ?: if (measurementMode.showsReps) source.targetRepMax else null,
                targetDurationMinSeconds = set.targetDurationMinSeconds
                    ?: if (measurementMode.showsDuration) source.targetDurationMinSeconds else null,
                targetDurationMaxSeconds = set.targetDurationMaxSeconds
                    ?: if (measurementMode.showsDuration) source.targetDurationMaxSeconds else null,
            )
        }
    }
    val appended = previous.drop(ordered.size).mapIndexed { index, source ->
        SetEntry(
            setId = newId(),
            sessionExerciseId = sessionExerciseId,
            setNumber = ordered.size + index + 1,
            weightKg = if (allowsExternalWeight) source.weightKg else null,
            weightUnit = if (allowsExternalWeight) source.weightUnit else null,
            actualReps = null,
            actualDurationSeconds = null,
            targetRepMin = if (measurementMode.showsReps) source.targetRepMin else null,
            targetRepMax = if (measurementMode.showsReps) source.targetRepMax else null,
            targetDurationMinSeconds =
                if (measurementMode.showsDuration) source.targetDurationMinSeconds else null,
            targetDurationMaxSeconds =
                if (measurementMode.showsDuration) source.targetDurationMaxSeconds else null,
            isWarmup = source.isWarmup,
            isCompleted = false,
            rir = null,
            createdAt = 0L,
            updatedAt = 0L,
        )
    }
    return filled + appended
}