package com.liftlog.app.domain.analytics

import com.liftlog.app.domain.model.BodyweightMeasurement

/**
 * Pure bodyweight summary rules (ARCHITECTURE.md §6/§8.3, plan §8.3).
 *
 * Task 5 implemented the deterministic ordering + latest/previous + latest-minus-previous-
 * difference part; Task 6 adds the selected-period change for the bodyweight chart
 * (last − first measurement within the filtered window). The optional seven-day rolling
 * average is deliberately NOT implemented — rendering it honestly (line breaks on days
 * without data, never false interpolation) would compromise chart clarity, so it stays a
 * documented deferred option.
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

    /**
     * Change over a selected period (plan §8.3 / Task 6): **last − first** measurement within
     * the given (already time-filtered) measurements, ordered by the same deterministic
     * timestamp rule as the rest of this object. Null for an empty window — an honest "no data
     * in this period" state, never a fake zero. Single measurement → 0.0 difference within the
     * window is NOT reported either: with one point there is no period change, so the caller
     * shows the unavailable state (the same "first measurement" honesty as [differenceKg]).
     */
    fun periodChangeKg(measurements: List<BodyweightMeasurement>): Double? {
        if (measurements.size < 2) return null
        val ordered = measurements.sortedWith(
            compareBy<BodyweightMeasurement> { it.measuredAt }.thenBy { it.measurementId },
        )
        val first = ordered.first()
        val last = ordered.last()
        return last.weightKg - first.weightKg
    }
}