package com.liftlog.app.data.db.dao

import androidx.room.ColumnInfo
import androidx.room.Query
import com.liftlog.app.data.db.entity.ExerciseEntity

/**
 * One eligible historical set projected for chart/record aggregation (ARCHITECTURE.md §8/§9):
 * only the fields the aggregators and the tooltip identity need — never the full Room entity,
 * never every set of every session (plan §13). Row shape mirrors
 * [com.liftlog.app.domain.analytics.ChartSetRow]; the repository maps it to the domain
 * projection so entities never leak past the data layer (ARCHITECTURE.md §3).
 */
data class ChartSetRowPojo(
    @ColumnInfo(name = "set_id") val setId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "weight_kg") val weightKg: Double,
    @ColumnInfo(name = "actual_reps") val actualReps: Int?,
    @ColumnInfo(name = "target_rep_min") val targetRepMin: Int?,
    @ColumnInfo(name = "target_rep_max") val targetRepMax: Int?,
    @ColumnInfo(name = "is_warmup") val isWarmup: Boolean,
    @ColumnInfo(name = "is_completed") val isCompleted: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/**
 * One eligible historical DURATION set projected for the duration chart/records (Task 7,
 * ARCHITECTURE.md §20.5). Structurally separate from [ChartSetRowPojo] so the two channels
 * can never mix in one projection.
 */
data class DurationChartRowPojo(
    @ColumnInfo(name = "set_id") val setId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "actual_duration_seconds") val actualDurationSeconds: Int,
    @ColumnInfo(name = "target_duration_min_seconds") val targetDurationMinSeconds: Int?,
    @ColumnInfo(name = "target_duration_max_seconds") val targetDurationMaxSeconds: Int?,
    @ColumnInfo(name = "is_warmup") val isWarmup: Boolean,
    @ColumnInfo(name = "is_completed") val isCompleted: Boolean,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/**
 * Read-only analytics data access (ARCHITECTURE.md §6 `AnalyticsRepository` / §8).
 *
 * Query-efficiency rules (plan §13, ARCHITECTURE.md §8/§9):
 * - Restrict to ONE exercise and completed sessions in SQL; eligibility (`is_completed = 1`,
 *   `is_warmup = 0`, non-null weight) is applied at the database boundary.
 * - The time window (`started_at >= :fromMillis`) is applied in SQL where a window exists.
 * - Only aggregation + tooltip-identity fields are fetched.
 * - The joins use the existing v1 indexes: `session_exercises(exercise_id)`,
 *   `workout_sessions(started_at)`/`completed_at`, `set_entries(session_exercise_id)`. No new
 *   index or schema change is required — the schema stays version 1.
 *
 * This DAO never writes: source set rows remain authoritative and analytics are recalculated
 * on demand (ARCHITECTURE.md §8.2).
 */
@androidx.room.Dao
interface AnalyticsDao {

    /**
     * Every exercise that appears in at least one COMPLETED session — including archived and
     * custom exercises with history — for the exercise-progression picker. Ordered by name so
     * the picker is stable; archived rows carry their `is_archived` flag for labelling.
     */
    @Query(
        """
        SELECT e.* FROM exercises e
        WHERE EXISTS (
            SELECT 1 FROM session_exercises se
            JOIN workout_sessions s ON s.session_id = se.session_id
            WHERE se.exercise_id = e.exercise_id AND s.completed_at IS NOT NULL
        )
        ORDER BY e.name COLLATE NOCASE
        """
    )
    suspend fun getTrainedExercises(): List<ExerciseEntity>

    /**
     * Eligible historical sets of one exercise within an optional time window: completed
     * sessions only, completed working sets only, weight not null. [fromMillis] null = all
     * time. The pure aggregators ([com.liftlog.app.domain.analytics.ChartAggregator] /
     * [com.liftlog.app.domain.analytics.RecordsAnalyzer]) group/bucket these rows.
     */
    @Query(
        """
        SELECT st.set_id AS set_id,
               s.started_at AS started_at,
               st.weight_kg AS weight_kg,
               st.actual_reps AS actual_reps,
               st.target_rep_min AS target_rep_min,
               st.target_rep_max AS target_rep_max,
               st.is_warmup AS is_warmup,
               st.is_completed AS is_completed,
               st.updated_at AS updated_at
        FROM set_entries st
        JOIN session_exercises se ON se.session_exercise_id = st.session_exercise_id
        JOIN workout_sessions s ON s.session_id = se.session_id
        WHERE se.exercise_id = :exerciseId
          AND s.completed_at IS NOT NULL
          AND st.is_completed = 1
          AND st.is_warmup = 0
          AND st.weight_kg IS NOT NULL
          AND (:fromMillis IS NULL OR s.started_at >= :fromMillis)
        ORDER BY s.started_at ASC, st.set_id ASC
        """
    )
    suspend fun getChartRows(
        exerciseId: String,
        fromMillis: Long?,
    ): List<ChartSetRowPojo>

    /**
     * Eligible historical DURATION sets of one exercise within an optional time window
     * (Task 7, ARCHITECTURE.md §20.5): completed sessions only, completed working sets only,
     * `actual_duration_seconds IS NOT NULL` — the DURATION-channel eligibility. NO weight
     * requirement (the weight chart's `weight_kg IS NOT NULL` filter belongs to the weight
     * channel only), and rep values never appear in this projection — channels never mix.
     */
    @Query(
        """
        SELECT st.set_id AS set_id,
               s.started_at AS started_at,
               st.actual_duration_seconds AS actual_duration_seconds,
               st.target_duration_min_seconds AS target_duration_min_seconds,
               st.target_duration_max_seconds AS target_duration_max_seconds,
               st.is_warmup AS is_warmup,
               st.is_completed AS is_completed,
               st.updated_at AS updated_at
        FROM set_entries st
        JOIN session_exercises se ON se.session_exercise_id = st.session_exercise_id
        JOIN workout_sessions s ON s.session_id = se.session_id
        WHERE se.exercise_id = :exerciseId
          AND s.completed_at IS NOT NULL
          AND st.is_completed = 1
          AND st.is_warmup = 0
          AND st.actual_duration_seconds IS NOT NULL
          AND (:fromMillis IS NULL OR s.started_at >= :fromMillis)
        ORDER BY s.started_at ASC, st.set_id ASC
        """
    )
    suspend fun getDurationChartRows(
        exerciseId: String,
        fromMillis: Long?,
    ): List<DurationChartRowPojo>
}
