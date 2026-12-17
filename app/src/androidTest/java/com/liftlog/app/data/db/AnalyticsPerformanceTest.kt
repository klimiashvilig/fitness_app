package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomAnalyticsRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.domain.analytics.ChartAggregator
import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.domain.analytics.DateRangeFilter
import com.liftlog.app.domain.analytics.RecordsAnalyzer
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.data.db.entity.SessionExerciseEntity
import com.liftlog.app.data.db.entity.SetEntryEntity
import com.liftlog.app.data.db.entity.WorkoutSessionEntity
import kotlinx.coroutines.runBlocking
import androidx.room.withTransaction
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.TimeZone
import java.util.UUID

/**
 * Task 6 performance behavior on a meaningfully large synthetic history (plan §13/§24:
 * "Charts remain performant on larger test data"; authorization §9).
 *
 * Methodology: seed SESSION_COUNT completed sessions × SETS_PER_SESSION eligible sets for
 * one exercise, spread across SPAN_DAYS of history, straight through the DAO bulk-insert
 * primitives (no repository validation overhead — this measures the QUERY + AGGREGATION
 * path, not fixture construction). Then measure the real production path — the SQL-windowed
 * projection query plus the pure aggregation and record recalculation — for a 1-year window
 * and for ALL time.
 *
 * Threshold policy: the assertions use deliberately generous ceilings (10 s per phase on the
 * SLOWEST supported emulator) so the test proves asymptotic sanity — windowed SQL + pure
 * aggregation — without brittle wall-clock fragility. The measured numbers are printed to
 * the test output so every run records the dataset size and behavior (the recorded results
 * belong in the task's verification report).
 */
@RunWith(AndroidJUnit4::class)
class AnalyticsPerformanceTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var analyticsRepository: RoomAnalyticsRepository
    private lateinit var exerciseRepository: RoomExerciseRepository

    private val timeZone: TimeZone get() = TimeZone.getDefault()

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("perf6")
        database = harness.factory().create()
        analyticsRepository = RoomAnalyticsRepository(database.analyticsDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun windowedQueryAndAggregationStayFastOnALargeSyntheticHistory() = runBlocking {
        val sessionCount = 1_200
        val setsPerSession = 4
        val spanDays = 3 * 365
        val now = System.currentTimeMillis()
        val dayMillis = 86_400_000L

        val exercise = exerciseRepository.saveExercise(
            Exercise(
                exerciseId = "",
                name = "Perf Bench",
                category = ExerciseCategory.CHEST,
                equipment = null,
                exerciseType = ExerciseType.WEIGHTED,
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.REPS,
                weightConvention = WeightConvention.COMBINED_TOTAL,
                defaultRepMin = null,
                defaultRepMax = null,
                isCustom = true,
                isArchived = false,
                createdAt = 0L,
                updatedAt = 0L,
            ),
        )

        // Bulk seeding straight through the DAOs inside ONE transaction (fixture construction
        // is not measured; the transaction keeps the slow API 24 emulator fast).
        val seedStart = System.currentTimeMillis()
        val sessionExercises = ArrayList<SessionExerciseEntity>(sessionCount)
        val sessions = ArrayList<WorkoutSessionEntity>(sessionCount)
        val sets = ArrayList<SetEntryEntity>(sessionCount * setsPerSession)
        repeat(sessionCount) { index ->
            val sessionId = UUID.randomUUID().toString()
            // Sessions spread across the span, pseudo-randomly ordered weights.
            val startedAt = now - (index * spanDays.toLong() * dayMillis / sessionCount) -
                (index % 20) * 3_600_000L
            sessions.add(
                WorkoutSessionEntity(
                    sessionId = sessionId,
                    routineId = null,
                    routineNameSnapshot = null,
                    sessionName = "Perf session $index",
                    startedAt = startedAt,
                    completedAt = startedAt + 3_600_000,
                    notes = null,
                    createdAt = startedAt,
                    updatedAt = startedAt,
                ),
            )
            val sessionExerciseId = UUID.randomUUID().toString()
            sessionExercises.add(
                SessionExerciseEntity(
                    sessionExerciseId = sessionExerciseId,
                    sessionId = sessionId,
                    exerciseId = exercise.exerciseId,
                    exerciseOrder = 1,
                    notes = null,
                    measurementMode = MeasurementMode.REPS,
                    loadMode = LoadMode.EXTERNAL_WEIGHT,
                    weightConvention = WeightConvention.COMBINED_TOTAL,
                    restSeconds = null,
                ),
            )
            repeat(setsPerSession) { setIndex ->
                val bucket = when (setIndex % 3) {
                    0 -> 4 to 6
                    1 -> 6 to 8
                    else -> null to null
                }
                sets.add(
                    SetEntryEntity(
                        setId = UUID.randomUUID().toString(),
                        sessionExerciseId = sessionExerciseId,
                        setNumber = setIndex + 1,
                        weightKg = 60.0 + ((index * 7 + setIndex * 13) % 80),
                        actualReps = 3 + (index + setIndex) % 8,
                        targetRepMin = bucket.first,
                        targetRepMax = bucket.second,
                        isWarmup = false,
                        isCompleted = true,
                        rir = null,
                        createdAt = startedAt,
                        updatedAt = startedAt + setIndex,
                    ),
                )
            }
        }
        database.withTransaction {
            sessions.forEach { database.sessionDao().upsertSession(it) }
            database.sessionDao().insertSessionExercises(sessionExercises)
            database.sessionDao().insertSets(sets)
        }
        val seedMillis = System.currentTimeMillis() - seedStart
        assertEquals(sessionCount * setsPerSession, database.sessionDao().countSets())

        // Phase 1: SQL-windowed projection query (1-year window) + pure aggregation.
        val reference = now
        val windowStart = DateRangeFilter.windowStartMillis(
            ChartDateRange.ONE_YEAR, reference, timeZone,
        )!!
        val queryMillis1y = measure {
            ChartAggregator.aggregate(
                analyticsRepository.getChartRows(exercise.exerciseId, windowStart),
                timeZone,
            )
        }
        // Phase 2: all-time query + aggregation + full records/estimates recalculation.
        val (allRowsMillis, allRows) = measureWithResult {
            analyticsRepository.getChartRows(exercise.exerciseId, null)
        }
        val aggregateMillis = measure {
            val chart = ChartAggregator.aggregate(allRows, timeZone)
            assertTrue(chart.hasData)
            RecordsAnalyzer.bestPerBucket(allRows)
            RecordsAnalyzer.bestPerRepCount(allRows)
            RecordsAnalyzer.estimatedOneRepMaxPerBucket(allRows)
        }

        println(
            "AnalyticsPerformanceTest: dataset=${sessionCount} sessions / " +
                "${sessionCount * setsPerSession} sets over ${spanDays} days; " +
                "seed=${seedMillis}ms; query+aggregate(1Y)=${queryMillis1y}ms; " +
                "query(all)=${allRowsMillis}ms for ${allRows.size} rows; " +
                "aggregate+records(all)=${aggregateMillis}ms",
        )

        // Generous ceilings — these catch pathological regressions (e.g. accidentally
        // loading every set of every session per recomposition), not millisecond drift.
        assertTrue("1Y windowed query+aggregation too slow: ${queryMillis1y}ms", queryMillis1y < 10_000)
        assertTrue("All-time query+records too slow: ${allRowsMillis + aggregateMillis}ms",
            allRowsMillis + aggregateMillis < 10_000)
        // Correctness sanity on the large set: every returned row is eligible.
        assertTrue(allRows.all { it.isCompleted && !it.isWarmup })
    }

    private inline fun measure(block: () -> Unit): Long {
        val start = System.currentTimeMillis()
        block()
        return System.currentTimeMillis() - start
    }

    private inline fun <T> measureWithResult(block: () -> T): Pair<Long, T> {
        val start = System.currentTimeMillis()
        val result = block()
        return System.currentTimeMillis() - start to result
    }
}
