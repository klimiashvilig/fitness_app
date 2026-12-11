package com.liftlog.app.domain.model

/**
 * A bodyweight measurement (plan §8.3, ARCHITECTURE.md §5.2).
 *
 * [measuredAt] preserves the actual measurement time-of-day — measurements are never
 * assumed to occur at the same time. [weightKg] uses the canonical unit (kilograms,
 * unrounded); [weightUnit] records the unit the number was entered in — a declaration,
 * never a conversion of the stored kilograms. Legacy rows have a null [weightUnit] and
 * display in the global unit preference.
 */
data class BodyweightMeasurement(
    val measurementId: String,
    val measuredAt: Long,
    val weightKg: Double,
    /** The unit the measurement was entered in; null on legacy rows (display: global preference). */
    val weightUnit: WeightUnit? = null,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
)