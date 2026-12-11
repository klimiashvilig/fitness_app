package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomBodyweightRepository
import com.liftlog.app.domain.model.BodyweightMeasurement
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Task 5 bodyweight behaviors against isolated encrypted version-1 databases
 * (`LIFTLOG_TASK5_PROMPT.md` §4): CRUD through the validation boundary, irregular
 * timestamps preserved at millisecond precision, deterministic newest-first ordering
 * (timestamp first, id tie-break), latest/previous chosen by timestamp rather than
 * insertion order, correct latest-minus-previous difference, "unavailable — not zero"
 * with one measurement, summary recalculation after editing/deleting the latest record,
 * and rejection of zero/negative/NaN/infinity weights.
 */
@RunWith(AndroidJUnit4::class)
class BodyweightTask5Test {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var repository: RoomBodyweightRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("bodyweight5")
        database = harness.factory().create()
        repository = RoomBodyweightRepository(database.bodyweightDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun crudPreservesIrregularTimestampsAtPrecision() = runBlocking {
        // Irregular, non-midnight, millisecond-precision instants — never normalized (§4).
        val irregular = 1_733_123_456_789L
        val saved = repository.saveMeasurement(
            BodyweightMeasurement("", irregular, 82.35, null, "morning, fasted", 0L, 0L),
        )
        val reloaded = repository.getMeasurement(saved.measurementId)!!
        assertEquals(irregular, reloaded.measuredAt)
        assertEquals(82.35, reloaded.weightKg, 0.0)
        assertEquals("morning, fasted", reloaded.notes)

        // Edit keeps the same row identity; a fresh irregular instant replaces the old one.
        val editedInstant = 1_733_999_999_999L
        val edited = repository.saveMeasurement(
            reloaded.copy(measuredAt = editedInstant, weightKg = 81.9, notes = null),
        )
        assertEquals(saved.measurementId, edited.measurementId)
        assertEquals(editedInstant, repository.getMeasurement(saved.measurementId)!!.measuredAt)
        assertNull(repository.getMeasurement(saved.measurementId)!!.notes)

        repository.deleteMeasurement(saved.measurementId)
        assertNull(repository.getMeasurement(saved.measurementId))
        assertEquals(0, repository.getMeasurements().size)
    }

    @Test
    fun listingIsNewestFirstByTimestampWithIdTieBreak() = runBlocking {
        // Inserted out of chronological order on purpose.
        val oldest = repository.saveMeasurement(measurement(1_000L, 80.0, "a-oldest"))
        val middle = repository.saveMeasurement(measurement(2_000L, 81.0, "m-middle"))
        val newest = repository.saveMeasurement(measurement(3_000L, 82.0, "z-newest"))

        val all = repository.getMeasurements()
        assertEquals(
            listOf(newest.measurementId, middle.measurementId, oldest.measurementId),
            all.map { it.measurementId },
        )
        // Equal timestamps: deterministic measurement_id (UUID) ascending tie-break, stable
        // across reads — the two tied rows always render in the same order.
        repository.saveMeasurement(measurement(3_000L, 83.0, "tied extra"))
        val expectedTieOrder = repository.getMeasurements()
            .filter { it.measuredAt == 3_000L }
            .sortedBy { it.measurementId }
            .map { it.measurementId }
        repeat(3) {
            assertEquals(
                expectedTieOrder,
                repository.getMeasurements().filter { it.measuredAt == 3_000L }.map { it.measurementId },
            )
        }
    }

    @Test
    fun latestAndPreviousFollowTimestampNotInsertionOrder() = runBlocking {
        // The chronologically newest measurement is inserted FIRST.
        repository.saveMeasurement(measurement(5_000L, 79.5, "newest first inserted"))
        repository.saveMeasurement(measurement(1_000L, 81.0, "oldest"))
        repository.saveMeasurement(measurement(3_000L, 80.0, "middle"))

        val (latest, previous) = repository.observeLatestAndPrevious().first()!!
        assertEquals(5_000L, latest.measuredAt)
        assertEquals(3_000L, previous!!.measuredAt)
        // latest − previous: 79.5 − 80.0 = −0.5 (decreased).
        assertEquals(-0.5, latest.weightKg - previous.weightKg, 1e-9)
        assertEquals(latest.measurementId, repository.getLatestMeasurement()?.measurementId)
    }

    @Test
    fun singleMeasurementHasUnavailableDifferenceNotNullZero() = runBlocking {
        repository.saveMeasurement(measurement(1_000L, 80.0, "only"))
        val (latest, previous) = repository.observeLatestAndPrevious().first()!!
        assertEquals(1_000L, latest.measuredAt)
        assertNull("one measurement must not fabricate a previous value", previous)
    }

    @Test
    fun emptyDatabaseYieldsNoSummary() = runBlocking {
        assertNull(repository.observeLatestAndPrevious().first())
        assertNull(repository.getLatestMeasurement())
    }

    @Test
    fun editingOrDeletingTheLatestRecalculatesTheSummary() = runBlocking {
        val oldest = repository.saveMeasurement(measurement(1_000L, 82.0, "oldest"))
        val middle = repository.saveMeasurement(measurement(2_000L, 81.0, "middle"))
        val newest = repository.saveMeasurement(measurement(3_000L, 80.0, "newest"))

        // Edit the newest: the difference is recomputed from persisted data.
        repository.saveMeasurement(repository.getMeasurement(newest.measurementId)!!.copy(weightKg = 79.0))
        var (latest, previous) = repository.observeLatestAndPrevious().first()!!
        assertEquals(79.0, latest.weightKg, 0.0)
        assertEquals(2_000L, previous!!.measuredAt)
        assertEquals(-2.0, latest.weightKg - previous.weightKg, 1e-9)

        // Delete the newest: the previous record becomes the latest.
        repository.deleteMeasurement(newest.measurementId)
        val afterDelete = repository.observeLatestAndPrevious().first()!!
        latest = afterDelete.first
        assertEquals(middle.measurementId, latest.measurementId)
        assertEquals(oldest.measurementId, afterDelete.second!!.measurementId)

        // Deleting down to one record leaves the difference unavailable, not zero.
        repository.deleteMeasurement(middle.measurementId)
        val (onlyLatest, onlyPrevious) = repository.observeLatestAndPrevious().first()!!
        assertEquals(oldest.measurementId, onlyLatest.measurementId)
        assertNull(onlyPrevious)
    }

    @Test
    fun invalidWeightsAndTimestampsAreRejectedAtTheBoundary() = runBlocking {
        assertRejected(0.0)
        assertRejected(-0.1)
        assertRejected(Double.NaN)
        assertRejected(Double.POSITIVE_INFINITY)
        assertRejected(Double.NEGATIVE_INFINITY)
        // Non-positive measured_at is rejected like a negative session timestamp.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.saveMeasurement(
                    BodyweightMeasurement("", 0L, 80.0, null, null, 0L, 0L),
                )
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.saveMeasurement(
                    BodyweightMeasurement("", -1L, 80.0, null, null, 0L, 0L),
                )
            }
        }
        // Nothing was stored by any rejected write.
        assertEquals(0, repository.getMeasurements().size)
        // A valid positive weight still saves.
        repository.saveMeasurement(measurement(1_000L, 0.1, "valid"))
        assertEquals(1, repository.getMeasurements().size)
    }

    private suspend fun assertRejected(weightKg: Double) {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.saveMeasurement(
                    BodyweightMeasurement("", 1_000L, weightKg, null, null, 0L, 0L),
                )
            }
        }
    }

    private suspend fun measurement(measuredAt: Long, weightKg: Double, note: String) =
        repository.saveMeasurement(
            BodyweightMeasurement("", measuredAt, weightKg, null, note, 0L, 0L),
        )
}