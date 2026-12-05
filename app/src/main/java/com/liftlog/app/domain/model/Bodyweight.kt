package com.liftlog.app.domain.model

/**
 * A bodyweight measurement (plan §8.3, ARCHITECTURE.md §5.2).
 *
 * [measuredAt] preserves the actual measurement time-of-day — measurements are never
 * assumed to occur at the same time (plan §8.3). [weightKg] uses the canonical unit
 * (kilograms, unrounded — ARCHITECTURE.md §5.1).
 */
data class BodyweightMeasurement(
    val measurementId: String,
    val measuredAt: Long,
    val weightKg: Double,
    val notes: String?,
    val createdAt: Long,
    val updatedAt: Long,
)