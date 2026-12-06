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
 * - `actualReps` and `rir` are never carried forward: they are results, not plan. A previous
 *   rep count is shown as history and must not become "today's" number.
 * - A completion flag is never copied. Every row this function produces is incomplete.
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
): List<SetEntry> {
    val ordered = existing.sortedBy { it.setNumber }
    val filled = ordered.mapIndexed { index, set ->
        val source = previous.getOrNull(index)
        if (source == null) {
            set
        } else {
            set.copy(
                weightKg = set.weightKg ?: source.weightKg,
                targetRepMin = set.targetRepMin.takeIf { it != null } ?: source.targetRepMin,
                targetRepMax = set.targetRepMax.takeIf { it != null } ?: source.targetRepMax,
            )
        }
    }
    val appended = previous.drop(ordered.size).mapIndexed { index, source ->
        SetEntry(
            setId = newId(),
            sessionExerciseId = sessionExerciseId,
            setNumber = ordered.size + index + 1,
            weightKg = source.weightKg,
            actualReps = null,
            targetRepMin = source.targetRepMin,
            targetRepMax = source.targetRepMax,
            isWarmup = source.isWarmup,
            isCompleted = false,
            rir = null,
            createdAt = 0L,
            updatedAt = 0L,
        )
    }
    return filled + appended
}