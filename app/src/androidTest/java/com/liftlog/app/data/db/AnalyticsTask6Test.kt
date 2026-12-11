package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.prefs.SettingsRepository
import com.liftlog.app.data.repo.RoomAnalyticsRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.analytics.ChartAggregator
import com.liftlog.app.domain.analytics.RecordsAnalyzer
import com.liftlog.app.domain.analytics.RepRangeBucket
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.weightUnitOrDefault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.stringPreferencesKey
import com.liftlog.app.data.repo.RoomBodyweightRepository
import com.liftlog.app.domain.model.BodyweightMeasurement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.TimeZone

/**
 * Task 6 analytics data-access behaviors against isolated encrypted version-1 databases
 * (ARCHITECTURE.md §8/§9): the SQL-level eligibility and completed-session join, the SQL
 * time-window boundary, chronological ordering, the trained-exercise listing (archived and
 * custom with history included), convention separation, historical preservation across
 * analytics reads, and the kg/lb preference default/persistence WITHOUT any database change.
 */
@RunWith(AndroidJUnit4::class)
class AnalyticsTask6Test {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var analyticsRepository: RoomAnalyticsRepository
    private lateinit var bodyweightRepository: RoomBodyweightRepository

    private val tz: TimeZone get() = TimeZone.getDefault()

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("analytics6")
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
        analyticsRepository = RoomAnalyticsRepository(database.analyticsDao())
        bodyweightRepository = RoomBodyweightRepository(database.bodyweightDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun chartRowsReturnCompletedWorkingSetsWithWeightOnlyForTheSelectedExercise() = runBlocking {
        val bench = saveExercise("A6 Bench ${System.nanoTime()}")
        val squat = saveExercise("A6 Squat ${System.nanoTime()}")

        val session = sessionRepository.startEmptyWorkout("Analytics", System.currentTimeMillis() - 86_400_000)
        val benchRow = sessionRepository.addExercise(session.sessionId, bench.exerciseId)
        val squatRow = sessionRepository.addExercise(session.sessionId, squat.exerciseId)

        // Eligible working set.
        logSet(benchRow.sessionExerciseId, number = 1, weightKg = 70.0, reps = 5, min = 4, max = 6)
        // Warm-up heavier than everything — excluded.
        logSet(benchRow.sessionExerciseId, number = 2, weightKg = 200.0, reps = 5, min = 4, max = 6, warmup = true)
        // Incomplete — excluded.
        logSet(benchRow.sessionExerciseId, number = 3, weightKg = 500.0, reps = 5, min = 4, max = 6, completed = false)
        // Null weight — excluded.
        logSet(benchRow.sessionExerciseId, number = 4, weightKg = null, reps = 5, min = 4, max = 6)
        // Other exercise — excluded from this exercise's rows.
        logSet(squatRow.sessionExerciseId, number = 1, weightKg = 120.0, reps = 5, min = 4, max = 6)

        sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())

        // An UNFINISHED session's heavy set must never leak into analytics.
        val unfinished = sessionRepository.startEmptyWorkout("Unfinished", System.currentTimeMillis())
        val unfinishedRow = sessionRepository.addExercise(unfinished.sessionId, bench.exerciseId)
        logSet(unfinishedRow.sessionExerciseId, number = 1, weightKg = 999.0, reps = 5, min = 4, max = 6)

        val rows = analyticsRepository.getChartRows(bench.exerciseId, null)
        assertEquals(1, rows.size)
        assertEquals(70.0, rows.single().weightKg, 0.0)
        assertFalse(rows.any { it.isWarmup || !it.isCompleted })
    }

    @Test
    fun timeWindowIsAppliedInSqlInclusively() = runBlocking {
        val exercise = saveExercise("A6 Window ${System.nanoTime()}")
        val boundary = System.currentTimeMillis() - 86_400_000 // 1 day ago

        val old = sessionRepository.startEmptyWorkout("Old", boundary - 86_400_000)
        val oldRow = sessionRepository.addExercise(old.sessionId, exercise.exerciseId)
        logSet(oldRow.sessionExerciseId, 1, 60.0)
        sessionRepository.completeSession(old.sessionId, boundary - 43_200_000)

        val recent = sessionRepository.startEmptyWorkout("Recent", boundary + 3_600_000)
        val recentRow = sessionRepository.addExercise(recent.sessionId, exercise.exerciseId)
        logSet(recentRow.sessionExerciseId, 1, 80.0)
        sessionRepository.completeSession(recent.sessionId, boundary + 7_200_000)

        val all = analyticsRepository.getChartRows(exercise.exerciseId, null)
        assertEquals(2, all.size)

        val windowed = analyticsRepository.getChartRows(exercise.exerciseId, boundary)
        assertEquals(1, windowed.size)
        assertEquals(80.0, windowed.single().weightKg, 0.0)
        // Rows arrive in chronological order.
        assertTrue(all.first().startedAt <= all.last().startedAt)
    }

    @Test
    fun trainedExercisesIncludeArchivedAndCustomWithHistoryButNotUnfinishedOnly() = runBlocking {
        val archived = saveExercise("A6 Archived ${System.nanoTime()}").let {
            exerciseRepository.saveExercise(it.copy(isArchived = true))
        }
        val unfinishedOnly = saveExercise("A6 UnfinishedOnly ${System.nanoTime()}")
        val neverTrained = saveExercise("A6 Never ${System.nanoTime()}")

        val withHistory = sessionRepository.startEmptyWorkout("History", System.currentTimeMillis() - 1000)
        val row = sessionRepository.addExercise(withHistory.sessionId, archived.exerciseId)
        logSet(row.sessionExerciseId, 1, 70.0)
        sessionRepository.completeSession(withHistory.sessionId, System.currentTimeMillis())

        val unfinished = sessionRepository.startEmptyWorkout("Unfinished", System.currentTimeMillis())
        sessionRepository.addExercise(unfinished.sessionId, unfinishedOnly.exerciseId)

        val trained = analyticsRepository.getTrainedExercises()
        val trainedIds = trained.map { it.exerciseId }
        assertTrue("Archived exercises with history stay visible", archived.exerciseId in trainedIds)
        assertFalse("Unfinished-only exercises are not history", unfinishedOnly.exerciseId in trainedIds)
        assertFalse(neverTrained.exerciseId in trainedIds)
    }

    @Test
    fun weightConventionsStaySeparateAcrossExercises() = runBlocking {
        val perItem = exerciseRepository.saveExercise(
            saveExercise("A6 Dumbbell ${System.nanoTime()}")
                .copy(weightConvention = WeightConvention.PER_ITEM),
        )
        val combined = exerciseRepository.saveExercise(
            saveExercise("A6 Barbell ${System.nanoTime()}")
                .copy(weightConvention = WeightConvention.COMBINED_TOTAL),
        )
        for ((exercise, weight) in listOf(perItem to 30.0, combined to 100.0)) {
            val session = sessionRepository.startEmptyWorkout("Convention", System.currentTimeMillis() - 1000)
            val row = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
            logSet(row.sessionExerciseId, 1, weight)
            sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())
        }
        // Each exercise's records are computed from ITS OWN rows — conventions never mix.
        val perItemRecords = RecordsAnalyzer.bestPerBucket(
            analyticsRepository.getChartRows(perItem.exerciseId, null),
        )
        val combinedRecords = RecordsAnalyzer.bestPerBucket(
            analyticsRepository.getChartRows(combined.exerciseId, null),
        )
        assertEquals(30.0, perItemRecords.single().weightKg, 0.0)
        assertEquals(100.0, combinedRecords.single().weightKg, 0.0)
        assertEquals(perItem.weightConvention, WeightConvention.PER_ITEM)
        assertEquals(combined.weightConvention, WeightConvention.COMBINED_TOTAL)
    }

    @Test
    fun analyticsReadsAndAggregationNeverMutateHistoricalRows() = runBlocking {
        val exercise = saveExercise("A6 Preserve ${System.nanoTime()}")
        val session = sessionRepository.startEmptyWorkout("Preserve", System.currentTimeMillis() - 1000)
        val row = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
        logSet(row.sessionExerciseId, 1, 70.0, reps = 6)
        logSet(row.sessionExerciseId, 2, 72.5, reps = 5, min = 6, max = 8)
        sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())

        val before = sessionRepository.getSets(row.sessionExerciseId)
        val chart = ChartAggregator.aggregate(analyticsRepository.getChartRows(exercise.exerciseId, null), tz)
        RecordsAnalyzer.bestPerBucket(analyticsRepository.getChartRows(exercise.exerciseId, null))
        RecordsAnalyzer.estimatedOneRepMaxPerBucket(analyticsRepository.getChartRows(exercise.exerciseId, null))
        val after = sessionRepository.getSets(row.sessionExerciseId)

        assertEquals(before, after)
        assertTrue(chart.hasData)
    }

    @Test
    fun endToEndPipelineAggregatesSqlRowsIntoBucketedSeries() = runBlocking {
        val exercise = saveExercise("A6 Pipeline ${System.nanoTime()}")
        val day = 86_400_000
        val now = System.currentTimeMillis()
        // Session 1 (2 days ago): 70 and 75 kg in (4,6) — max 75 wins the day.
        val s1 = sessionRepository.startEmptyWorkout("S1", now - 2 * day)
        val r1 = sessionRepository.addExercise(s1.sessionId, exercise.exerciseId)
        logSet(r1.sessionExerciseId, 1, 70.0, min = 4, max = 6)
        logSet(r1.sessionExerciseId, 2, 75.0, min = 4, max = 6)
        sessionRepository.completeSession(s1.sessionId, now - 2 * day + 3_600_000)
        // Session 2 (yesterday): 65 kg in (6,8) + 60 kg unspecified.
        val s2 = sessionRepository.startEmptyWorkout("S2", now - day)
        val r2 = sessionRepository.addExercise(s2.sessionId, exercise.exerciseId)
        logSet(r2.sessionExerciseId, 1, 65.0, min = 6, max = 8)
        logSet(r2.sessionExerciseId, 2, 60.0, min = null, max = null)
        sessionRepository.completeSession(s2.sessionId, now - day + 3_600_000)

        val chart = ChartAggregator.aggregate(
            analyticsRepository.getChartRows(exercise.exerciseId, null),
            tz,
        )
        assertEquals(listOf(RepRangeBucket(4, 6), RepRangeBucket(6, 8), RepRangeBucket(null, null)),
            chart.series.map { it.bucket })
        assertEquals(75.0, chart.series[0].points.single().weightKg, 0.0)
        assertEquals(65.0, chart.series[1].points.single().weightKg, 0.0)
        assertEquals(60.0, chart.series[2].points.single().weightKg, 0.0)
    }

    // ---- kg/lb preference (Task 6, KI-8) — DataStore only, no schema impact ----

    @Test
    fun weightUnitDefaultsToKilogramsWhenNoKeyIsStored() = runBlocking {
        // Simulates an existing installation whose DataStore predates the unit key: the
        // stored preferences contain appearance but NO weight-unit key.
        val file = File(
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                .targetContext.cacheDir,
            "a6_settings_legacy_${System.nanoTime()}.preferences_pb",
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { file },
            )
            // Legacy installation: an appearance key exists, the unit key does not.
            store.updateData { prefs ->
                val mutable = prefs.toMutablePreferences()
                mutable[stringPreferencesKey("appearance")] = "SYSTEM"
                mutable
            }
            val repository = SettingsRepository(store)
            val unit = repository.weightUnit.first()
            assertEquals(WeightUnit.KG, unit)
            // And the pure default rule agrees.
            assertEquals(WeightUnit.KG, weightUnitOrDefault(null))

            // kg → lb → kg never touches the database.
            val exercise = saveExercise("A6 Units ${System.nanoTime()}")
            val session = sessionRepository.startEmptyWorkout("Units", System.currentTimeMillis() - 1000)
            val row = sessionRepository.addExercise(session.sessionId, exercise.exerciseId)
            logSet(row.sessionExerciseId, 1, 72.5)
            sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())
            val measurement = bodyweightRepository.saveMeasurement(
                BodyweightMeasurement("", System.currentTimeMillis(), 82.5, null, null, 0L, 0L),
            )
            val setBefore = sessionRepository.getSets(row.sessionExerciseId).single().weightKg

            repository.setWeightUnit(WeightUnit.LB)
            assertEquals(WeightUnit.LB, repository.weightUnit.first())
            repository.setWeightUnit(WeightUnit.KG)
            assertEquals(WeightUnit.KG, repository.weightUnit.first())

            // Canonical storage is unchanged by the unit round-trip (§5.1).
            assertEquals(72.5, sessionRepository.getSets(row.sessionExerciseId).single().weightKg!!, 0.0)
            assertEquals(82.5, bodyweightRepository.getMeasurement(measurement.measurementId)!!.weightKg, 0.0)
            assertEquals(setBefore, 72.5)
        } finally {
            scope.cancel()
            file.delete()
        }
    }

    // ---- fixture helpers ----

    private suspend fun saveExercise(name: String): Exercise = exerciseRepository.saveExercise(
        Exercise(
            exerciseId = "",
            name = name,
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

    private suspend fun logSet(
        sessionExerciseId: String,
        number: Int,
        weightKg: Double?,
        reps: Int = 5,
        min: Int? = 4,
        max: Int? = 6,
        warmup: Boolean = false,
        completed: Boolean = true,
    ) {
        val set = sessionRepository.appendSet(sessionExerciseId)
        sessionRepository.saveSet(
            set.copy(
                setNumber = number,
                weightKg = weightKg,
                actualReps = reps,
                targetRepMin = min,
                targetRepMax = max,
                isWarmup = warmup,
                isCompleted = completed,
            ),
        )
    }
}
