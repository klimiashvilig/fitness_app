package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import kotlinx.coroutines.flow.Flow

/**
 * Data access for `bodyweight_measurements` (ARCHITECTURE.md §5/§6).
 *
 * Measurements preserve the actual measurement time-of-day ([BodyweightMeasurementEntity.measuredAt]);
 * no same-time assumption anywhere (plan §8.3). Weight is the canonical unit (kilograms,
 * unrounded — ARCHITECTURE.md §5.1).
 *
 * Task 5: every listing is ordered newest-first by `measured_at` with a **deterministic
 * tie-break** on `measurement_id` ascending, so equal timestamps render in a stable order in
 * the list, the latest value, and the previous-value difference (plan §8.3). Irregular
 * timestamps are stored and returned at millisecond precision — never normalized.
 */
@Dao
interface BodyweightDao {

    @Upsert
    suspend fun upsert(measurement: BodyweightMeasurementEntity)

    @Query("SELECT * FROM bodyweight_measurements WHERE measurement_id = :measurementId")
    suspend fun getById(measurementId: String): BodyweightMeasurementEntity?

    @Query(
        "SELECT * FROM bodyweight_measurements " +
            "ORDER BY measured_at DESC, measurement_id ASC"
    )
    suspend fun getAll(): List<BodyweightMeasurementEntity>

    @Query(
        "SELECT * FROM bodyweight_measurements " +
            "ORDER BY measured_at DESC, measurement_id ASC LIMIT 1"
    )
    suspend fun getLatest(): BodyweightMeasurementEntity?

    /** Reactive full listing (newest first, deterministic tie-break) for the Progress screen. */
    @Query(
        "SELECT * FROM bodyweight_measurements " +
            "ORDER BY measured_at DESC, measurement_id ASC"
    )
    fun observeAll(): Flow<List<BodyweightMeasurementEntity>>

    /**
     * The newest two measurements (latest first) — everything the latest/previous summary
     * needs, without loading the whole table for the Home card. Same deterministic tie-break.
     */
    @Query(
        "SELECT * FROM bodyweight_measurements " +
            "ORDER BY measured_at DESC, measurement_id ASC LIMIT 2"
    )
    fun observeLatestTwo(): Flow<List<BodyweightMeasurementEntity>>

    @Query("DELETE FROM bodyweight_measurements WHERE measurement_id = :measurementId")
    suspend fun delete(measurementId: String)

    @Query("SELECT COUNT(*) FROM bodyweight_measurements")
    suspend fun count(): Int
}