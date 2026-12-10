package com.liftlog.app.domain.analytics

import java.util.TimeZone

/**
 * Duration-channel analytics (Task 7, plan §8.4/§9.2, ARCHITECTURE.md §20.5) — the exact
 * Task 6 weight-chart rules mirrored per channel, with ONE hard invariant: duration and
 * repetition values are NEVER mixed in a chart or record calculation. Routing is by the
 * STORED channel (`actual_duration_seconds IS NOT NULL`), never by any mode field — the
 * session snapshot and the current exercise configuration govern validation/UI/interpretation,
 * not analytics routing.
 *
 * Pure Kotlin over row projections; JVM-unit-testable on fixtures (ARCHITECTURE.md §16.1).
 */

/**
 * One eligible historical duration set projected by the analytics SQL query — never the Room
 * entity (ARCHITECTURE.md §3). The query already restricts rows to the selected exercise
 * through completed sessions and pushes eligibility (`is_completed`, `is_warmup`, non-null
 * duration) into SQL; the flags are ALSO carried here so the pure aggregator re-checks them
 * defensively, mirroring [ChartSetRow].
 */
data class DurationSetRow(
    val setId: String,
    val startedAt: Long,
    val actualDurationSeconds: Int?,
    val targetDurationMinSeconds: Int?,
    val targetDurationMaxSeconds: Int?,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val updatedAt: Long,
)

/**
 * The exact target-DURATION bucket (ARCHITECTURE.md §20.5): the bucket key is the exact pair
 * `(target_duration_min_seconds, target_duration_max_seconds)`; `(null, null)` is the explicit
 * **Unspecified** series and is never merged with a defined range — the same rule as
 * [RepRangeBucket], kept structurally separate so rep and duration buckets can never collide.
 */
data class DurationBucket(val targetDurationMinSeconds: Int?, val targetDurationMaxSeconds: Int?) {

    val isUnspecified: Boolean
        get() = targetDurationMinSeconds == null && targetDurationMaxSeconds == null

    /** Legend/tooltip label: "30–45 s" or "Unspecified" (seconds are canonical, no unit conv). */
    fun label(): String = when {
        isUnspecified -> "Unspecified"
        else -> "${targetDurationMinSeconds}–${targetDurationMaxSeconds} s"
    }

    companion object {
        /**
         * Deterministic bucket order for a chart: defined ranges sorted by `(min, max)`
         * ascending; the Unspecified bucket is always the LAST series (explicit, never merged
         * into a defined range) — identical semantics to [RepRangeBucket.stableOrder].
         */
        fun stableOrder(buckets: List<DurationBucket>): List<DurationBucket> {
            val defined = buckets.filter { !it.isUnspecified }.sortedWith(
                compareBy({ it.targetDurationMinSeconds!! }, { it.targetDurationMaxSeconds!! }),
            )
            val unspecified = buckets.firstOrNull { it.isUnspecified }
            return if (unspecified == null) defined else defined + unspecified
        }
    }
}

/**
 * One plotted duration chart point: the MAXIMUM eligible duration for one
 * `(bucket, local date)` group, with the deterministic tooltip representative — per-set
 * durations are never summed (mirrors the max-weight rule, ARCHITECTURE.md §20.5).
 * Tie representative: greatest `updatedAt`, then lexicographically smallest `setId`, with the
 * tie count retained — identical to the weight chart's rule.
 */
data class DurationChartPoint(
    val dayStartMillis: Long,
    val durationSeconds: Int,
    val setId: String,
    val tiedSetCount: Int,
)

/** One plotted duration series: a target-duration bucket and its per-date points. */
data class DurationChartSeries(
    val bucket: DurationBucket,
    val points: List<DurationChartPoint>,
)

/** The aggregated duration chart model for one exercise within one time window. */
data class DurationChart(
    /** Series in [DurationBucket.stableOrder]; empty when there is no usable data. */
    val series: List<DurationChartSeries>,
) {
    val hasData: Boolean get() = series.isNotEmpty()
}

/**
 * The duration-progression aggregation (ARCHITECTURE.md §20.5 — mirrors §8.1 per channel).
 *
 * **Eligible records:** completed sessions only (guaranteed by the SQL join), completed sets
 * (`isCompleted`), working sets (`!isWarmup`), non-null `actualDurationSeconds` — SQL applies
 * all of these at the boundary and this object re-checks them defensively so the rule is
 * unit-tested on the pure algorithm.
 *
 * **Date grouping:** the session's local calendar date derived from `startedAt` using
 * [timeZone] — identical to the weight chart ([ChartAggregator.localDayStart]).
 *
 * **Aggregation value:** `max(actualDurationSeconds)` within each `(bucket, localDate)` group.
 *
 * **Tie behavior:** among the sets sharing the maximum duration the tooltip representative is
 * the one with the greatest `updatedAt`, tie-broken by the lexicographically smallest `setId`;
 * the tie count is retained for the "(+N tied sets)" tooltip note.
 */
object DurationChartAggregator {

    /** True for rows the duration chart may plot (ARCHITECTURE.md §20.5 eligibility). */
    fun isEligible(row: DurationSetRow): Boolean =
        row.isCompleted && !row.isWarmup && row.actualDurationSeconds != null

    /**
     * Aggregates eligible rows into the duration chart model. [timeZone] must be supplied
     * explicitly (the device's current zone at query time) for determinism and testability.
     */
    fun aggregate(rows: List<DurationSetRow>, timeZone: TimeZone): DurationChart {
        val eligible = rows.filter(::isEligible)
        if (eligible.isEmpty()) return DurationChart(emptyList())

        data class Group(
            var maxSeconds: Int,
            var representative: DurationSetRow,
            var tiedCount: Int,
        )

        val grouped = HashMap<Pair<DurationBucket, Long>, Group>()
        for (row in eligible) {
            val seconds = row.actualDurationSeconds!!
            val bucket = DurationBucket(row.targetDurationMinSeconds, row.targetDurationMaxSeconds)
            val dayStart = ChartAggregator.localDayStart(row.startedAt, timeZone)
            val key = bucket to dayStart
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = Group(seconds, row, 1)
            } else if (seconds > existing.maxSeconds) {
                grouped[key] = Group(seconds, row, 1)
            } else if (seconds == existing.maxSeconds) {
                // Tie: keep the representative with the greatest updated_at, then smallest id;
                // every tied set counts toward the tie total (identical rule to the weight chart).
                val incumbent = existing.representative
                if (row.updatedAt > incumbent.updatedAt ||
                    (row.updatedAt == incumbent.updatedAt && row.setId < incumbent.setId)
                ) {
                    existing.representative = row
                }
                existing.tiedCount += 1
            }
        }

        val byBucket = grouped.keys.map { it.first }.distinct()
        val series = DurationBucket.stableOrder(byBucket).map { bucket ->
            val points = grouped
                .filterKeys { it.first == bucket }
                .entries
                .sortedBy { it.key.second }
                .map { (key, group) ->
                    DurationChartPoint(
                        dayStartMillis = key.second,
                        durationSeconds = group.maxSeconds,
                        setId = group.representative.setId,
                        tiedSetCount = group.tiedCount,
                    )
                }
            DurationChartSeries(bucket = bucket, points = points)
        }
        return DurationChart(series)
    }
}

/**
 * Duration personal records (plan §9.2, ARCHITECTURE.md §20.5): the LONGEST duration per
 * bucket and per actual-duration variant, recalculated on demand — never persisted, never
 * mixed with repetition records, and never feeding an estimated 1RM (Epley is
 * repetition-based). Deterministic tie handling identical to the weight records.
 */
object DurationRecordsAnalyzer {

    /** True for rows a duration record may be computed from (completed, working set). */
    fun isEligible(row: DurationSetRow): Boolean = DurationChartAggregator.isEligible(row)

    /**
     * The longest working-set duration per target-duration bucket, with the deterministic
     * representative (greatest `updated_at`, tie-broken by lexicographically smallest `setId`
     * — the same tie rule as the weight records). Buckets in [DurationBucket] stable order.
     */
    fun bestPerBucket(rows: List<DurationSetRow>): List<DurationBucketRecord> {
        val byBucket = HashMap<DurationBucket, DurationSetRow>()
        for (row in rows) {
            if (!isEligible(row)) continue
            val bucket = DurationBucket(row.targetDurationMinSeconds, row.targetDurationMaxSeconds)
            val incumbent = byBucket[bucket]
            if (incumbent == null || beatsForMaxDuration(row, incumbent)) {
                byBucket[bucket] = row
            }
        }
        return DurationBucket.stableOrder(byBucket.keys.toList()).map { bucket ->
            val row = byBucket.getValue(bucket)
            DurationBucketRecord(
                bucket = bucket,
                durationSeconds = row.actualDurationSeconds!!,
                startedAt = row.startedAt,
                sourceSetId = row.setId,
            )
        }
    }

    /**
     * The longest duration per actual-duration count — "meaningful" variants only: positive
     * second counts (a 0-second set carries no meaningful identity; the write boundary already
     * rejects 0, so this is a defensive filter). Ordered by seconds ascending.
     */
    fun bestPerDurationSeconds(rows: List<DurationSetRow>): List<DurationSecondsRecord> {
        val bySeconds = HashMap<Int, DurationSetRow>()
        for (row in rows) {
            if (!isEligible(row)) continue
            val seconds = row.actualDurationSeconds!!
            if (seconds <= 0) continue
            val incumbent = bySeconds[seconds]
            if (incumbent == null || beatsForMaxDuration(row, incumbent)) {
                bySeconds[seconds] = row
            }
        }
        return bySeconds.toSortedMap().map { (seconds, row) ->
            DurationSecondsRecord(
                durationSeconds = seconds,
                startedAt = row.startedAt,
                sourceSetId = row.setId,
            )
        }
    }

    /** Max-duration ordering: duration, then updated_at desc, then setId asc. */
    private fun beatsForMaxDuration(candidate: DurationSetRow, incumbent: DurationSetRow): Boolean {
        val candidateSeconds = candidate.actualDurationSeconds!!
        val incumbentSeconds = incumbent.actualDurationSeconds!!
        return candidateSeconds > incumbentSeconds ||
            (candidateSeconds == incumbentSeconds &&
                (candidate.updatedAt > incumbent.updatedAt ||
                    (candidate.updatedAt == incumbent.updatedAt &&
                        candidate.setId < incumbent.setId)))
    }
}

/**
 * The longest completed working-set duration within one target-duration bucket (plan §9.2).
 * [startedAt] is the record-setting session's start instant, for the date shown with the
 * record. [sourceSetId] is the deterministic tie identity, made observable.
 */
data class DurationBucketRecord(
    val bucket: DurationBucket,
    val durationSeconds: Int,
    val startedAt: Long,
    val sourceSetId: String,
)

/** The longest completed working-set duration at one actual-duration count (plan §9.2). */
data class DurationSecondsRecord(
    val durationSeconds: Int,
    val startedAt: Long,
    val sourceSetId: String,
)