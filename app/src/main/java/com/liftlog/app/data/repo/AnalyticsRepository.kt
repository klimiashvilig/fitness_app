package com.liftlog.app.data.repo

import com.liftlog.app.data.db.dao.AnalyticsDao
import com.liftlog.app.data.db.entity.ExerciseEntity
import com.liftlog.app.domain.analytics.ChartSetRow
import com.liftlog.app.domain.analytics.DurationSetRow
import com.liftlog.app.domain.model.Exercise

/**
 * Read-only analytics boundary (ARCHITECTURE.md §6 `AnalyticsRepository`, §8). Returns domain
 * projections only — Room entities never leak past the repositories (§3). Aggregation math
 * lives in the pure `domain/analytics` objects; this boundary supplies efficiently filtered
 * row projections (SQL-level eligibility + optional time window, §9 of the Task 6 plan).
 *
 * All queries are reads: source set rows remain authoritative and analytics are recalculated
 * on demand — there is no persisted PR/chart table (ARCHITECTURE.md §8.2).
 */
interface AnalyticsRepository {

    /**
     * Exercises with at least one completed session (including archived/custom with history)
     * for the exercise-progression picker, ordered by name.
     */
    suspend fun getTrainedExercises(): List<Exercise>

    /**
     * Eligible historical sets of one exercise — completed sessions, completed working sets,
     * non-null weight — within the optional `started_at >= fromMillis` window, as domain
     * projections ordered by session start.
     */
    suspend fun getChartRows(exerciseId: String, fromMillis: Long?): List<ChartSetRow>

    /**
     * Eligible historical DURATION sets of one exercise (Task 7, ARCHITECTURE.md §20.5) —
     * completed sessions, completed working sets, non-null `actual_duration_seconds` — within
     * the optional `started_at >= fromMillis` window. Duration rows are a SEPARATE projection
     * from [getChartRows]: the two channels are never mixed in one row or one chart.
     */
    suspend fun getDurationChartRows(exerciseId: String, fromMillis: Long?): List<DurationSetRow>
}

class RoomAnalyticsRepository(private val analyticsDao: AnalyticsDao) : AnalyticsRepository {

    override suspend fun getTrainedExercises(): List<Exercise> =
        analyticsDao.getTrainedExercises().map(ExerciseEntity::toDomain)

    override suspend fun getChartRows(exerciseId: String, fromMillis: Long?): List<ChartSetRow> =
        analyticsDao.getChartRows(exerciseId, fromMillis).map { row ->
            ChartSetRow(
                setId = row.setId,
                startedAt = row.startedAt,
                weightKg = row.weightKg,
                actualReps = row.actualReps,
                targetRepMin = row.targetRepMin,
                targetRepMax = row.targetRepMax,
                isWarmup = row.isWarmup,
                isCompleted = row.isCompleted,
                updatedAt = row.updatedAt,
            )
        }

    override suspend fun getDurationChartRows(
        exerciseId: String,
        fromMillis: Long?,
    ): List<DurationSetRow> =
        analyticsDao.getDurationChartRows(exerciseId, fromMillis).map { row ->
            DurationSetRow(
                setId = row.setId,
                startedAt = row.startedAt,
                actualDurationSeconds = row.actualDurationSeconds,
                targetDurationMinSeconds = row.targetDurationMinSeconds,
                targetDurationMaxSeconds = row.targetDurationMaxSeconds,
                isWarmup = row.isWarmup,
                isCompleted = row.isCompleted,
                updatedAt = row.updatedAt,
            )
        }
}
