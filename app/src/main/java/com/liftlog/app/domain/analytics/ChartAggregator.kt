package com.liftlog.app.domain.analytics

import java.util.Calendar
import java.util.TimeZone

/**
 * One eligible historical set as projected by the analytics SQL query — never the Room entity
 * (ARCHITECTURE.md §3/§9). The query already restricts rows to the selected exercise through
 * completed sessions and pushes the eligibility filters (`is_completed`, `is_warmup`,
 * non-null weight) into SQL; the flags are ALSO carried here so the pure aggregator re-checks
 * them defensively and the exclusion rules are JVM-unit-testable on fixtures that contain
 * warm-up and incomplete sets (plan §24 required fixtures).
 *
 * [startedAt] is the session's UTC-millisecond start instant — the date-grouping and
 * time-window source (storage stays UTC; ARCHITECTURE.md §5.1/§8.1).
 */
data class ChartSetRow(
    val setId: String,
    val startedAt: Long,
    val weightKg: Double,
    val actualReps: Int?,
    val targetRepMin: Int?,
    val targetRepMax: Int?,
    val isWarmup: Boolean,
    val isCompleted: Boolean,
    val updatedAt: Long,
)

/**
 * The exact target-repetition-range bucket (ARCHITECTURE.md §8.1): the bucket key is the exact
 * pair `(target_rep_min, target_rep_max)`; `(null, null)` is the explicit **Unspecified**
 * series and is never merged with a defined range. Different pairs are never merged.
 */
data class RepRangeBucket(val targetRepMin: Int?, val targetRepMax: Int?) {

    val isUnspecified: Boolean
        get() = targetRepMin == null && targetRepMax == null

    /** Legend/tooltip label: "4–6 reps" or "Unspecified" (plan §8.1 explicit naming). */
    fun label(): String = when {
        isUnspecified -> "Unspecified"
        else -> "${targetRepMin}–${targetRepMax} reps"
    }

    companion object {
        /**
         * Deterministic bucket order for a chart: defined ranges sorted by `(min, max)`
         * ascending; the Unspecified bucket is always the LAST series (explicit, never merged
         * into a defined range). Same input set → same order → same colors across restarts
         * (ARCHITECTURE.md §8.1 stable series colors).
         */
        fun stableOrder(buckets: List<RepRangeBucket>): List<RepRangeBucket> {
            val defined = buckets.filter { !it.isUnspecified }.sortedWith(
                compareBy({ it.targetRepMin!! }, { it.targetRepMax!! }),
            )
            val unspecified = buckets.firstOrNull { it.isUnspecified }
            return if (unspecified == null) defined else defined + unspecified
        }
    }
}

/**
 * One plotted chart point: the maximum eligible weight for one `(bucket, local date)` group,
 * with the deterministic tooltip representative (ARCHITECTURE.md §8.1).
 *
 * [dayStartMillis] is the local-midnight instant of the session's local calendar date (device
 * time zone at query time) — the chart's date x-value. [tiedSetCount] is how many sets shared
 * the maximum weight, so the tooltip can show "(+N tied sets)". [actualReps]/[setId] describe
 * the representative set: among tied maxima the greatest `updatedAt`, tie-broken by the
 * lexicographically smallest `setId`.
 */
data class ChartPoint(
    val dayStartMillis: Long,
    val weightKg: Double,
    val actualReps: Int?,
    val setId: String,
    val tiedSetCount: Int,
)

/** One plotted series: a target-range bucket and its per-date points (chronological). */
data class ChartSeries(
    val bucket: RepRangeBucket,
    val points: List<ChartPoint>,
)

/** The aggregated chart model for one exercise within one time window. */
data class ExerciseChart(
    /** Series in [RepRangeBucket.stableOrder]; empty when there is no usable data. */
    val series: List<ChartSeries>,
) {
    val hasData: Boolean get() = series.isNotEmpty()
}

/**
 * The exercise-progression aggregation (ARCHITECTURE.md §8.1, plan §8.1 — exact rules).
 *
 * **Eligible records:** completed sessions only (guaranteed by the SQL join), completed sets
 * (`isCompleted`), working sets (`!isWarmup`), non-null weight — the SQL query applies all of
 * these at the database boundary and this function re-checks the flags defensively so the rule
 * is unit-tested on the pure algorithm. The underlying historical rows are never mutated.
 *
 * **Bucketing:** exact `(target_rep_min, target_rep_max)` pair; `(null, null)` = the explicit
 * Unspecified series (the repository validation boundary rejects half-specified ranges, so a
 * bucket is either fully specified or fully null — ARCHITECTURE.md §5.3/§8.1).
 *
 * **Date grouping:** the session's local calendar date derived from `startedAt` using
 * [timeZone] (the device's current time zone at query time). Storage stays UTC. Documented
 * limitation (ARCHITECTURE.md §8.1): traveling/changing time zones can shift an old session's
 * local date bucket; stored timestamps are never rewritten.
 *
 * **Aggregation value:** `max(weightKg)` within each `(bucket, localDate)` group.
 *
 * **Tie behavior:** among the sets sharing the maximum weight the tooltip representative is
 * the one with the greatest `updatedAt`, tie-broken by the lexicographically smallest `setId`;
 * the tie count is retained for the "(+N tied sets)" tooltip note.
 */
object ChartAggregator {

    /** True for rows the primary chart may plot (ARCHITECTURE.md §8.1 eligibility). */
    fun isEligible(row: ChartSetRow): Boolean =
        row.isCompleted && !row.isWarmup

    /**
     * The local-midnight instant (UTC millis) of [epochMillis]'s local calendar date in
     * [timeZone] — the chart's date axis value. Calendar-based (`java.util.Calendar` is the
     * standard API at minSdk 24; the project's documented local↔UTC convention, Task 5).
     */
    fun localDayStart(epochMillis: Long, timeZone: TimeZone): Long =
        Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    /**
     * Aggregates eligible rows into the chart model. [timeZone] must be supplied explicitly
     * (the device's current zone at query time) so the result is deterministic and testable.
     */
    fun aggregate(rows: List<ChartSetRow>, timeZone: TimeZone): ExerciseChart {
        val eligible = rows.filter(::isEligible)
        if (eligible.isEmpty()) return ExerciseChart(emptyList())

        // Group by (bucket, local date); fold each group to its max-weight representative.
        data class Group(
            var maxWeight: Double,
            var representative: ChartSetRow,
            var tiedCount: Int,
        )

        val grouped = HashMap<Pair<RepRangeBucket, Long>, Group>()
        for (row in eligible) {
            val bucket = RepRangeBucket(row.targetRepMin, row.targetRepMax)
            val dayStart = localDayStart(row.startedAt, timeZone)
            val key = bucket to dayStart
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = Group(row.weightKg, row, 1)
            } else if (row.weightKg > existing.maxWeight) {
                grouped[key] = Group(row.weightKg, row, 1)
            } else if (row.weightKg == existing.maxWeight) {
                // Tie: keep the representative with the greatest updated_at, then smallest id;
                // every tied set counts toward the tie total.
                val incumbent = existing.representative
                val winsTie = row.updatedAt > incumbent.updatedAt ||
                    (row.updatedAt == incumbent.updatedAt && row.setId < incumbent.setId)
                grouped[key] = existing.copy(
                    representative = if (winsTie) row else incumbent,
                    tiedCount = existing.tiedCount + 1,
                )
            }
        }

        val byBucket = grouped.keys.map { it.first }.distinct()
        return ExerciseChart(
            series = RepRangeBucket.stableOrder(byBucket).map { bucket ->
                val points = grouped
                    .filterKeys { it.first == bucket }
                    .map { (pair, group) ->
                        ChartPoint(
                            dayStartMillis = pair.second,
                            weightKg = group.maxWeight,
                            actualReps = group.representative.actualReps,
                            setId = group.representative.setId,
                            tiedSetCount = group.tiedCount,
                        )
                    }
                    .sortedBy { it.dayStartMillis }
                ChartSeries(bucket = bucket, points = points)
            },
        )
    }
}
