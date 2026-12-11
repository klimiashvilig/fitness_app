package com.liftlog.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.liftlog.app.domain.model.WeightUnit

/**
 * Room entity for the `bodyweight_measurements` table (ARCHITECTURE.md §5.2).
 *
 * `measured_at` preserves the actual measurement time-of-day — no same-time assumption
 * anywhere (plan §8.3). `weight_kg` uses the canonical unit (kilograms, unrounded —
 * ARCHITECTURE.md §5.1); the value must be >= 0 (enforced at the repository validation
 * layer, ARCHITECTURE.md §5.3).
 */
@Entity(
    tableName = "bodyweight_measurements",
    indices = [
        Index(value = ["measured_at"], name = "index_bodyweight_measurements_measured_at"),
    ],
)
data class BodyweightMeasurementEntity(
    @PrimaryKey
    @ColumnInfo(name = "measurement_id")
    val measurementId: String,

    @ColumnInfo(name = "measured_at")
    val measuredAt: Long,

    @ColumnInfo(name = "weight_kg")
    val weightKg: Double,

    /**
     * The unit the measurement was entered in — the canonical kilograms stay untouched.
     * Null on legacy rows: they display in the global unit preference.
     */
    @ColumnInfo(name = "weight_unit")
    val weightUnit: WeightUnit? = null,

    @ColumnInfo(name = "notes")
    val notes: String?,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)