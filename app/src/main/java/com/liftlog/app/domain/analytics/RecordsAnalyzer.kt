package com.liftlog.app.domain.analytics

/**
 * Personal records and the estimated one-repetition maximum (ARCHITECTURE.md §8.2, plan §8.2/§9.2
 * — Task 6). Pure Kotlin over [ChartSetRow] projections; JVM-unit-testable on fixtures.
 *
 * Records are **recalculated on demand** — the source set rows stay authoritative and no PR
 * table is persisted (ARCHITECTURE.md §6/§8.2). Exercise and weight-convention identity stay
 * separate: the analytics query is per-exercise and the convention is a property of that one
 * exercise, so conventions can never mix inside a record; archived exercises keep their
 * historical rows and therefore their records.
 *
 * Eligibility mirrors the chart rule (ARCHITECTURE.md §8.1/§8.2): completed working sets only —
 * warm-up and incomplete sets are excluded here as well as at the SQL boundary.
 */
object RecordsAnalyzer {

    /** True for rows a record may be computed from (completed, working set — §8.2). */
    fun isEligible(row: ChartSetRow): Boolean =
        row.isCompleted && !row.isWarmup

    /**
     * The highest working-set weight per target-range bucket, with the deterministic
     * representative (greatest `updated_at`, tie-broken by lexicographically smallest `setId` —
     * the same tie rule as the chart's tooltip representative). Buckets in [RepRangeBucket]
     * stable order.
     */
    fun bestPerBucket(rows: List<ChartSetRow>): List<BucketRecord> {
        val byBucket = HashMap<RepRangeBucket, ChartSetRow>()
        for (row in rows) {
            if (!isEligible(row)) continue
            val bucket = RepRangeBucket(row.targetRepMin, row.targetRepMax)
            val incumbent = byBucket[bucket]
            if (incumbent == null || beatsForMaxWeight(row, incumbent)) {
                byBucket[bucket] = row
            }
        }
        return RepRangeBucket.stableOrder(byBucket.keys.toList()).map { bucket ->
            val row = byBucket.getValue(bucket)
            BucketRecord(
                bucket = bucket,
                weightKg = row.weightKg,
                actualReps = row.actualReps,
                startedAt = row.startedAt,
                sourceSetId = row.setId,
            )
        }
    }

    /**
     * The highest weight per actual-repetition count — "meaningful" variants only: sets with a
     * positive repetition count (a 0-rep set carries no meaningful best-lift identity). Ties use
     * the same deterministic rule. Ordered by reps ascending for a compact display.
     */
    fun bestPerRepCount(rows: List<ChartSetRow>): List<RepCountRecord> {
        val byReps = HashMap<Int, ChartSetRow>()
        for (row in rows) {
            if (!isEligible(row)) continue
            val reps = row.actualReps ?: continue
            if (reps <= 0) continue
            val incumbent = byReps[reps]
            if (incumbent == null || beatsForMaxWeight(row, incumbent)) {
                byReps[reps] = row
            }
        }
        return byReps.toSortedMap().map { (reps, row) ->
            RepCountRecord(
                actualReps = reps,
                weightKg = row.weightKg,
                startedAt = row.startedAt,
                sourceSetId = row.setId,
            )
        }
    }

    /**
     * The Epley estimate: `1RM ≈ weight × (1 + reps / 30)` (the approved formula,
     * ARCHITECTURE.md §8.2). UI must label the result as an estimate — never an actual lift.
     */
    fun epleyEstimateKg(weightKg: Double, reps: Int): Double =
        weightKg * (1.0 + reps / 30.0)

    /**
     * The estimated 1RM per target-range bucket, computed from the **best eligible set per
     * bucket**: the set that maximizes the Epley estimate; sets with missing or invalid
     * repetition data (null or non-positive reps) are skipped — an estimate is never invented
     * from incomplete data. Deterministic tie handling: greatest estimate, then greatest
     * weight, then greatest `updated_at`, then lexicographically smallest `setId`.
     */
    fun estimatedOneRepMaxPerBucket(rows: List<ChartSetRow>): List<EstimatedOneRepMax> {
        val byBucket = HashMap<RepRangeBucket, ChartSetRow>()
        val estimates = HashMap<RepRangeBucket, Double>()
        for (row in rows) {
            if (!isEligible(row)) continue
            val reps = row.actualReps ?: continue
            if (reps <= 0) continue
            val bucket = RepRangeBucket(row.targetRepMin, row.targetRepMax)
            val estimate = epleyEstimateKg(row.weightKg, reps)
            val incumbent = byBucket[bucket]
            if (incumbent == null || beatsForEstimate(row, reps, estimate, incumbent, estimates[bucket])) {
                byBucket[bucket] = row
                estimates[bucket] = estimate
            }
        }
        return RepRangeBucket.stableOrder(byBucket.keys.toList()).map { bucket ->
            val row = byBucket.getValue(bucket)
            EstimatedOneRepMax(
                bucket = bucket,
                estimateKg = estimates.getValue(bucket),
                sourceWeightKg = row.weightKg,
                sourceReps = row.actualReps!!,
                startedAt = row.startedAt,
                sourceSetId = row.setId,
            )
        }
    }

    /** Max-weight ordering: weight, then updated_at desc, then setId asc. */
    private fun beatsForMaxWeight(candidate: ChartSetRow, incumbent: ChartSetRow): Boolean =
        candidate.weightKg > incumbent.weightKg ||
            (candidate.weightKg == incumbent.weightKg &&
                (candidate.updatedAt > incumbent.updatedAt ||
                    (candidate.updatedAt == incumbent.updatedAt &&
                        candidate.setId < incumbent.setId)))

    /**
     * Epley-best ordering per the documented deterministic rule: estimate, then weight, then
     * updated_at, then setId. The incumbent's estimate may be null only when there is none
     * (unreachable for a present incumbent, guarded defensively).
     */
    private fun beatsForEstimate(
        candidate: ChartSetRow,
        candidateReps: Int,
        candidateEstimate: Double,
        incumbent: ChartSetRow,
        incumbentEstimate: Double?,
    ): Boolean {
        val incumbentValue = incumbentEstimate
            ?: epleyEstimateKg(incumbent.weightKg, incumbent.actualReps ?: 0)
        return candidateEstimate > incumbentValue ||
            (candidateEstimate == incumbentValue &&
                beatsForMaxWeight(candidate, incumbent))
    }
}

/**
 * The highest completed working-set weight within one target-range bucket (plan §9.2).
 * [startedAt] is the record-setting session's start instant, for the date shown with the record.
 */
data class BucketRecord(
    val bucket: RepRangeBucket,
    val weightKg: Double,
    val actualReps: Int?,
    val startedAt: Long,
    /** The set the record was taken from — deterministic tie identity, made observable. */
    val sourceSetId: String,
)

/** The highest completed working-set weight at one actual-repetition count (plan §9.2). */
data class RepCountRecord(
    val actualReps: Int,
    val weightKg: Double,
    val startedAt: Long,
    val sourceSetId: String,
)

/**
 * The **estimated** one-repetition maximum for one bucket (Epley estimate — ARCHITECTURE.md
 * §8.2). [sourceWeightKg]/[sourceReps] are the actual logged set the estimate is derived from,
 * so the UI can always show the estimate alongside its real basis and label it as an estimate.
 */
data class EstimatedOneRepMax(
    val bucket: RepRangeBucket,
    val estimateKg: Double,
    val sourceWeightKg: Double,
    val sourceReps: Int,
    val startedAt: Long,
    /** The logged set the estimate derives from — deterministic tie identity. */
    val sourceSetId: String,
)
