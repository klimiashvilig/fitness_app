package com.liftlog.app.data.repo

import com.liftlog.app.data.db.dao.BodyweightDao
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.newRecordId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Bodyweight measurement boundary (ARCHITECTURE.md §6). CRUD + latest lookup; the period/
 * rolling-average/chart analytics are Task 6 on top of these primitives.
 *
 * Stored values use the canonical unit (kilograms, unrounded — ARCHITECTURE.md §5.1);
 * Task 5 keeps the app kg-only (plan KI-8 deferred — no preference or conversion is added
 * here), and any future conversion must never rewrite stored values.
 *
 * Task 5 adds reactive listings: newest-first by `measured_at` with a deterministic
 * `measurement_id` tie-break (the DAO's ordering — mirrored purely by
 * [com.liftlog.app.domain.analytics.BodyweightAnalytics]), and a two-row query feeding the
 * latest/previous summary without loading the whole table.
 */
interface BodyweightRepository {

    /** All measurements, newest measurement time first (plan §8.3). */
    suspend fun getMeasurements(): List<BodyweightMeasurement>

    suspend fun getMeasurement(measurementId: String): BodyweightMeasurement?

    suspend fun getLatestMeasurement(): BodyweightMeasurement?

    /** Reactive newest-first listing for the Progress screen's measurement list. */
    fun observeMeasurements(): Flow<List<BodyweightMeasurement>>

    /**
     * Reactive (latest, previous?) pair by measurement timestamp — never insertion order.
     * The pair itself is null when there are **no** measurements at all (empty state);
     * previous is null with exactly one measurement — the UI shows "first measurement"
     * instead of a zero difference (plan §8.3, Task 5).
     */
    fun observeLatestAndPrevious(): Flow<Pair<BodyweightMeasurement, BodyweightMeasurement?>?>

    /**
     * Insert-or-update; validates a positive, finite weight and a positive measured_at,
     * assigns ID when blank, owns timestamps.
     */
    suspend fun saveMeasurement(measurement: BodyweightMeasurement): BodyweightMeasurement

    suspend fun deleteMeasurement(measurementId: String)
}

class RoomBodyweightRepository(private val bodyweightDao: BodyweightDao) : BodyweightRepository {

    override suspend fun getMeasurements(): List<BodyweightMeasurement> =
        bodyweightDao.getAll().map(BodyweightMeasurementEntity::toDomain)

    override suspend fun getMeasurement(measurementId: String): BodyweightMeasurement? =
        bodyweightDao.getById(measurementId)?.toDomain()

    override suspend fun getLatestMeasurement(): BodyweightMeasurement? =
        bodyweightDao.getLatest()?.toDomain()

    override fun observeMeasurements(): Flow<List<BodyweightMeasurement>> =
        bodyweightDao.observeAll().map { rows -> rows.map(BodyweightMeasurementEntity::toDomain) }

    override fun observeLatestAndPrevious(): Flow<Pair<BodyweightMeasurement, BodyweightMeasurement?>?> =
        bodyweightDao.observeLatestTwo().map { rows ->
            val latest = rows.firstOrNull()?.toDomain()
            if (latest == null) null else latest to rows.getOrNull(1)?.toDomain()
        }

    override suspend fun saveMeasurement(measurement: BodyweightMeasurement): BodyweightMeasurement {
        Validation.requireBodyweight(measurement)
        val now = System.currentTimeMillis()
        val existing = bodyweightDao.getById(measurement.measurementId)
        val saved = measurement.toEntity(
            measurementId = measurement.measurementId.ifBlank { newRecordId() },
            createdAt = existing?.createdAt ?: measurement.createdAt.takeIf { it > 0 } ?: now,
            updatedAt = now,
        )
        bodyweightDao.upsert(saved)
        return saved.toDomain()
    }

    override suspend fun deleteMeasurement(measurementId: String) {
        bodyweightDao.delete(measurementId)
    }
}

internal fun BodyweightMeasurementEntity.toDomain(): BodyweightMeasurement = BodyweightMeasurement(
    measurementId = measurementId,
    measuredAt = measuredAt,
    weightKg = weightKg,
    weightUnit = weightUnit,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun BodyweightMeasurement.toEntity(
    measurementId: String = this.measurementId,
    createdAt: Long = this.createdAt,
    updatedAt: Long = this.updatedAt,
): BodyweightMeasurementEntity = BodyweightMeasurementEntity(
    measurementId = measurementId,
    measuredAt = measuredAt,
    weightKg = weightKg,
    weightUnit = weightUnit,
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)