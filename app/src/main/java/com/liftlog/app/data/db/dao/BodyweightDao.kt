package com.liftlog.app.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity

/**
 * Data access for `bodyweight_measurements` (ARCHITECTURE.md §5/§6).
 *
 * Measurements preserve the actual measurement time-of-day ([BodyweightMeasurementEntity.measuredAt]);
 * no same-time assumption anywhere (plan §8.3). Weight is the canonical unit (kilograms,
 * unrounded — ARCHITECTURE.md §5.1).
 */
@Dao
interface BodyweightDao {

    @Upsert
    suspend fun upsert(measurement: BodyweightMeasurementEntity)

    @Query("SELECT * FROM bodyweight_measurements WHERE measurement_id = :measurementId")
    suspend fun getById(measurementId: String): BodyweightMeasurementEntity?

    @Query("SELECT * FROM bodyweight_measurements ORDER BY measured_at DESC")
    suspend fun getAll(): List<BodyweightMeasurementEntity>

    @Query("SELECT * FROM bodyweight_measurements ORDER BY measured_at DESC LIMIT 1")
    suspend fun getLatest(): BodyweightMeasurementEntity?

    @Query("DELETE FROM bodyweight_measurements WHERE measurement_id = :measurementId")
    suspend fun delete(measurementId: String)

    @Query("SELECT COUNT(*) FROM bodyweight_measurements")
    suspend fun count(): Int
}