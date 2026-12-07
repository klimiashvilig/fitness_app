package com.liftlog.app.domain.analytics

import com.liftlog.app.domain.model.BodyweightMeasurement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM coverage for the pure bodyweight summary rules (Task 5, plan §8.3): deterministic
 * newest-first ordering, latest/previous chosen by timestamp (never insertion order),
 * latest-minus-previous difference, and "unavailable — not zero" with a single measurement.
 */
class BodyweightAnalyticsTest {

    @Test
    fun sortedNewestFirstUsesTimestampWithIdTieBreak() {
        val sorted = BodyweightAnalytics.sortedNewestFirst(
            listOf(
                measurement("b", measuredAt = 2_000L, weightKg = 82.0),
                measurement("a", measuredAt = 3_000L, weightKg = 83.0),
                measurement("c", measuredAt = 1_000L, weightKg = 81.0),
                // Equal timestamps: deterministic tie-break is measurement_id ascending.
                measurement("z", measuredAt = 3_000L, weightKg = 84.0),
            ),
        )
        assertEquals(listOf("a", "z", "b", "c"), sorted.map { it.measurementId })
    }

    @Test
    fun latestAndPreviousFollowTimestampNotInsertionOrder() {
        // The newest measurement was inserted FIRST in this list; ordering must still pick
        // it as latest by measured_at.
        val newest = measurement("new", measuredAt = 5_000L, weightKg = 80.0)
        val middle = measurement("mid", measuredAt = 3_000L, weightKg = 81.0)
        val oldest = measurement("old", measuredAt = 1_000L, weightKg = 82.0)
        val (latest, previous) = BodyweightAnalytics.latestAndPrevious(
            BodyweightAnalytics.sortedNewestFirst(listOf(middle, oldest, newest)),
        )
        assertEquals("new", latest.measurementId)
        assertEquals("mid", previous?.measurementId)
    }

    @Test
    fun singleMeasurementHasNoPrevious() {
        val only = measurement("only", measuredAt = 1_000L, weightKg = 80.0)
        val (latest, previous) = BodyweightAnalytics.latestAndPrevious(listOf(only))
        assertEquals("only", latest.measurementId)
        assertNull(previous)
    }

    @Test
    fun differenceIsLatestMinusPreviousAndUnavailableWithoutPrevious() {
        val latest = measurement("new", measuredAt = 2_000L, weightKg = 80.4)
        val previous = measurement("old", measuredAt = 1_000L, weightKg = 80.0)
        assertEquals(0.4, BodyweightAnalytics.differenceKg(latest, previous)!!, 1e-9)
        // Negative means decreased; positive means increased.
        assertEquals(
            -0.4,
            BodyweightAnalytics.differenceKg(previous, latest)!!,
            1e-9,
        )
        // One measurement: the difference is unavailable — never reported as zero.
        assertNull(BodyweightAnalytics.differenceKg(latest, null))
    }

    private fun measurement(id: String, measuredAt: Long, weightKg: Double) = BodyweightMeasurement(
        measurementId = id,
        measuredAt = measuredAt,
        weightKg = weightKg,
        notes = null,
        createdAt = 0L,
        updatedAt = 0L,
    )
}