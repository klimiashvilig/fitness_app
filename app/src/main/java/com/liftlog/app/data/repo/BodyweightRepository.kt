package com.liftlog.app.data.repo

import com.liftlog.app.data.db.dao.BodyweightDao
import com.liftlog.app.data.db.entity.BodyweightMeasurementEntity
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.newRecordId

/**
 * Bodyweight measurement boundary (ARCHITECTURE.md §6). CRUD + latest lookup; the
 * display/period/rolling-average analytics are Task 5/6 on top of these primitives.
 *
 * Stored values use the canonical unit (kilograms, unrounded — ARCHITECTURE.md §5.1);
 * kg/lb conversion belongs to later UI tasks and must never rewrite stored values.
 */
interface BodyweightRepository {

    /** All measurements, newest measurement time first (plan §8.3). */
    suspend fun getMeasurements(): List<BodyweightMeasurement>

    suspend fun getMeasurement(measurementId: String): BodyweightMeasurement?

    suspend fun getLatestMeasurement(): BodyweightMeasurement?

    /** Insert-or-update; validates weight >= 0, assigns ID when blank, owns timestamps. */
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
    notes = notes,
    createdAt = createdAt,
    updatedAt = updatedAt,
)