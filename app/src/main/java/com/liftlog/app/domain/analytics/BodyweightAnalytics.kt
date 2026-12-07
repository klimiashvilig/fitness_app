package com.liftlog.app.domain.analytics

import com.liftlog.app.domain.model.BodyweightMeasurement

/**
 * Pure bodyweight summary rules (ARCHITECTURE.md §6/§8.3, plan §8.3 — Task 5 scope).
 *
 * Task 5 is CRUD + latest/previous summary only; charts, period changes, and the optional
 * rolling average belong to Task 6 and are deliberately not implemented here.
 *
 * Deterministic ordering: newest first by `measured_at`, ties broken by `measurement_id`
 * ascending — the same rule the SQL queries use, mirrored here as a pure function so the
 * ordering contract is JVM-unit-testable and repository/UI code shares one definition.
 * Latest/previous are chosen by **timestamp, never insertion order** (plan §8.3).
 */
object BodyweightAnalytics {

    /** Newest first by measured time, deterministic tie-break on the measurement id. */
    fun sortedNewestFirst(
        measurements: List<BodyweightMeasurement>,
    ): List<BodyweightMeasurement> = measurements.sortedWith(
        compareByDescending<BodyweightMeasurement> { it.measuredAt }
            .thenBy { it.measurementId },
    )

    /**
     * The newest two measurements as (latest, previous?) from a list already in
     * [sortedNewestFirst] order. Fewer than two measurements yield a null previous — callers
     * show "first measurement", never a zero difference.
     */
    fun latestAndPrevious(
        newestFirst: List<BodyweightMeasurement>,
    ): Pair<BodyweightMeasurement, BodyweightMeasurement?> {
        val latest = newestFirst.first()
        return latest to newestFirst.getOrNull(1)
    }

    /**
     * `latest.weightKg - previous.weightKg` (plan §8.3): positive = increased, negative =
     * decreased. Null when there is no previous measurement (the difference is unavailable —
     * it is never reported as zero).
     */
    fun differenceKg(
        latest: BodyweightMeasurement,
        previous: BodyweightMeasurement?,
    ): Double? = previous?.let { latest.weightKg - it.weightKg }
}