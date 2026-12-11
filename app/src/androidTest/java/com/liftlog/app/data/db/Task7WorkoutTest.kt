package com.liftlog.app.data.db

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomAnalyticsRepository
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.data.repo.RoomRoutineRepository
import com.liftlog.app.data.repo.RoomSessionRepository
import com.liftlog.app.domain.analytics.DurationChartAggregator
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.RoutineExercise
import com.liftlog.app.domain.model.SetEntry
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WorkoutRoutine
import kotlinx.coroutines.runBlocking
import org.junit.After
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.TimeZone

/**
 * Task 7 repository-level behaviors against isolated encrypted databases (plan §24A.5,
 * ARCHITECTURE.md §20.4): snapshot creation on every session-exercise path, snapshot
 * immutability under later exercise-library edits, snapshot-keyed set validation at the
 * repository boundary (channel exclusivity, external-weight permission, the 1..86 400 s band,
 * all-or-nothing duration targets), per-set duration logging (the Spanish-squat example),
 * plan-vs-results copy rules extended to durations, and the channel-separated analytics
 * projections.
 */
@RunWith(AndroidJUnit4::class)
class Task7WorkoutTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var sessionRepository: RoomSessionRepository
    private lateinit var routineRepository: RoomRoutineRepository
    private lateinit var exerciseRepository: RoomExerciseRepository
    private lateinit var analyticsRepository: RoomAnalyticsRepository

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("task7")
        database = harness.factory().create()
        sessionRepository = RoomSessionRepository(database, database.sessionDao())
        routineRepository = RoomRoutineRepository(database, database.routineDao())
        exerciseRepository = RoomExerciseRepository(database.exerciseDao())
        analyticsRepository = RoomAnalyticsRepository(database.analyticsDao())
    }

    @After
    fun tearDown() {
        database.close()
        harness.cleanup()
    }

    @Test
    fun routineStartSnapshotsConfigurationAndCopiesDurationTargetsPerChannel() = runBlocking {
        // Spanish squat: DURATION with an optional external load (weighted, custom).
        val spanishSquat = saveExercise(
            "Spanish Squat",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            convention = WeightConvention.COMBINED_TOTAL,
            durationMin = 30,
            durationMax = 45,
        )
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Rehab Day", null, 0L, 0L),
            listOf(
                RoutineExercise(
                    "", "", spanishSquat.exerciseId, 1, 3, false,
                    null, null, null, null, null,
                ),
            ),
        )

        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis())
        val sessionExercises = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(1, sessionExercises.size)
        val snapshot = sessionExercises[0]
        // The session exercise froze the CURRENT exercise configuration.
        assertEquals(MeasurementMode.DURATION, snapshot.measurementMode)
        assertEquals(LoadMode.EXTERNAL_WEIGHT, snapshot.loadMode)
        assertEquals(WeightConvention.COMBINED_TOTAL, snapshot.weightConvention)

        val sets = sessionRepository.getSets(snapshot.sessionExerciseId)
        assertEquals(3, sets.size)
        sets.forEach { set ->
            // The resolved exercise duration defaults were COPIED into every set row;
            // no rep channel data exists in a DURATION session (§24A.5 exclusivity).
            assertEquals(30, set.targetDurationMinSeconds)
            assertEquals(45, set.targetDurationMaxSeconds)
            assertNull(set.targetRepMin)
            assertNull(set.targetRepMax)
            assertNull(set.actualReps)
            assertNull(set.actualDurationSeconds)
            assertNull(set.weightKg)
        }

        // LiftLog allows one in-progress workout: finish the first session before starting
        // the second in this test (the conflict policy itself is covered by Task 4 tests).
        sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())

        // A slot-level duration default overrides the exercise default (same precedence as
        // reps). The exercise must be duration-capable — channel gating (§24A.5).
        val slotOverride = saveExercise(
            "Slot Overridden",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.NO_EXTERNAL_LOAD,
            convention = WeightConvention.NONE,
            durationMin = 10,
            durationMax = 20,
        )
        val routine2 = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Slot Day", null, 0L, 0L),
            listOf(
                RoutineExercise("", "", slotOverride.exerciseId, 1, 1, false, null, null, 25, 35, null),
            ),
        )
        val session2 = sessionRepository.startWorkoutFromRoutine(routine2.routineId, System.currentTimeMillis())
        val set2 = sessionRepository.getSets(
            sessionRepository.getSessionExercises(session2.sessionId)[0].sessionExerciseId,
        ).single()
        assertEquals(25, set2.targetDurationMinSeconds)
        assertEquals(35, set2.targetDurationMaxSeconds)
    }

    @Test
    fun repsAndDurationSessionsCopyBothResolvedRanges() = runBlocking {
        val mixed = saveExercise(
            "Mixed Channel",
            measurementMode = MeasurementMode.REPS_AND_DURATION,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            convention = WeightConvention.PER_ITEM,
            repMin = 6,
            repMax = 8,
            durationMin = 30,
            durationMax = 45,
        )
        val routine = routineRepository.createRoutineWithExercises(
            WorkoutRoutine("", "Mixed Day", null, 0L, 0L),
            listOf(RoutineExercise("", "", mixed.exerciseId, 1, 1, false, null, null, null, null, null)),
        )
        val session = sessionRepository.startWorkoutFromRoutine(routine.routineId, System.currentTimeMillis())
        val set = sessionRepository.getSets(
            sessionRepository.getSessionExercises(session.sessionId)[0].sessionExerciseId,
        ).single()
        assertEquals(6, set.targetRepMin)
        assertEquals(8, set.targetRepMax)
        assertEquals(30, set.targetDurationMinSeconds)
        assertEquals(45, set.targetDurationMaxSeconds)
    }

    @Test
    fun addExerciseAndResumeFreezeTheSnapshotAtCreation() = runBlocking {
        val timed = saveExercise(
            "Plank Custom",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
            convention = WeightConvention.COMBINED_TOTAL,
        )
        val session = sessionRepository.startEmptyWorkout("Empty", System.currentTimeMillis())
        val sessionExercise = sessionRepository.addExercise(session.sessionId, timed.exerciseId)
        assertEquals(MeasurementMode.DURATION, sessionExercise.measurementMode)
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, sessionExercise.loadMode)
        assertEquals(WeightConvention.COMBINED_TOTAL, sessionExercise.weightConvention)

        // The exercise's configuration changes MID-SESSION: the existing row keeps its frozen
        // snapshot, and sets added afterwards are still governed by it (§24A.5 resume case).
        exerciseRepository.saveExercise(
            timed.copy(
                measurementMode = MeasurementMode.REPS,
                loadMode = LoadMode.NO_EXTERNAL_LOAD,
                weightConvention = WeightConvention.NONE,
                exerciseType = ExerciseType.REP_ONLY,
            ),
        )
        val refreshed = sessionRepository.getSessionExercises(session.sessionId).single()
        assertEquals(MeasurementMode.DURATION, refreshed.measurementMode)
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, refreshed.loadMode)
        assertEquals(WeightConvention.COMBINED_TOTAL, refreshed.weightConvention)

        val appended = sessionRepository.appendSet(refreshed.sessionExerciseId)
        assertNull(appended.actualReps)
        // The duration channel is still the session's channel after the library edit.
        val saved = sessionRepository.saveSet(appended.copy(actualDurationSeconds = 60))
        assertEquals(60, saved.actualDurationSeconds)
    }

    @Test
    fun exerciseConfigurationChangesNeverReinterpretHistoricalSessions() = runBlocking {
        val pullUps = saveExercise(
            "Pull-ups Legacy",
            loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
            convention = WeightConvention.PER_ITEM,
        )
        val session = sessionRepository.startEmptyWorkout("History", System.currentTimeMillis())
        val sessionExercise = sessionRepository.addExercise(session.sessionId, pullUps.exerciseId)
        val logged = sessionRepository.saveSet(
            sessionRepository.appendSet(sessionExercise.sessionExerciseId)
                .copy(weightKg = 10.0, actualReps = 8),
        )
        sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())

        // Library edit: BODYWEIGHT_PLUS_LOAD → BODYWEIGHT_ONLY and PER_ITEM → COMBINED_TOTAL.
        exerciseRepository.saveExercise(
            pullUps.copy(
                loadMode = LoadMode.BODYWEIGHT_ONLY,
                weightConvention = WeightConvention.NONE,
                exerciseType = ExerciseType.BODYWEIGHT_ONLY,
            ),
        )

        // The session keeps its frozen configuration — external weight stays permitted under
        // the ORIGINAL load snapshot, and the historical set is never rejected or reinterpreted.
        val frozen = sessionRepository.getSessionExercises(session.sessionId).single()
        assertEquals(LoadMode.BODYWEIGHT_PLUS_LOAD, frozen.loadMode)
        assertEquals(WeightConvention.PER_ITEM, frozen.weightConvention)
        val edited = requireNotNull(sessionRepository.getSet(logged.setId))
        val updated = sessionRepository.saveSet(edited.copy(actualReps = 9))
        assertEquals(10.0, updated.weightKg!!, 0.0) // weight interpretation unchanged
        // A newly recorded set in the OLD session may still carry external weight (frozen rule).
        val extraSet = sessionRepository.saveSet(
            sessionRepository.appendSet(frozen.sessionExerciseId).copy(weightKg = 12.5, actualReps = 5),
        )
        assertEquals(12.5, extraSet.weightKg!!, 0.0)
        // ...while a NEW session created today gets the NEW configuration.
        val fresh = sessionRepository.startEmptyWorkout("Fresh", System.currentTimeMillis())
        val freshExercise = sessionRepository.addExercise(fresh.sessionId, pullUps.exerciseId)
        assertEquals(LoadMode.BODYWEIGHT_ONLY, freshExercise.loadMode)
        assertRejected {
                sessionRepository.saveSet(
                    sessionRepository.appendSet(freshExercise.sessionExerciseId)
                        .copy(weightKg = 5.0),
                )
            }
    }

    @Test
    fun reorderPreservesSnapshotsInPlace() = runBlocking {
        val first = saveExercise("A", loadMode = LoadMode.BODYWEIGHT_ONLY, convention = WeightConvention.NONE)
        val second = saveExercise("B", loadMode = LoadMode.EXTERNAL_WEIGHT, convention = WeightConvention.PER_ITEM)
        val session = sessionRepository.startEmptyWorkout("Reorder", System.currentTimeMillis())
        val exerciseA = sessionRepository.addExercise(session.sessionId, first.exerciseId)
        val exerciseB = sessionRepository.addExercise(session.sessionId, second.exerciseId)

        // Swap the order with the snapshots as the UI submits them (defaults must not win).
        sessionRepository.replaceSessionExercises(
            session.sessionId,
            listOf(
                exerciseB.copy(sessionExerciseId = exerciseB.sessionExerciseId, exerciseOrder = 1),
                exerciseA.copy(sessionExerciseId = exerciseA.sessionExerciseId, exerciseOrder = 2),
            ),
        )
        val ordered = sessionRepository.getSessionExercises(session.sessionId)
        assertEquals(exerciseB.sessionExerciseId, ordered[0].sessionExerciseId)
        assertEquals(LoadMode.EXTERNAL_WEIGHT, ordered[0].loadMode)
        assertEquals(WeightConvention.PER_ITEM, ordered[0].weightConvention)
        assertEquals(LoadMode.BODYWEIGHT_ONLY, ordered[1].loadMode)
        assertEquals(WeightConvention.NONE, ordered[1].weightConvention)
    }

    @Test
    fun repositoryBoundaryEnforcesSnapshotKeyedSetRules() = runBlocking {
        val reps = saveExercise("Reps Ex")
        val timed = saveExercise(
            "Timed Ex",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.NO_EXTERNAL_LOAD,
            convention = WeightConvention.NONE,
        )
        val mixed = saveExercise(
            "Mixed Ex",
            measurementMode = MeasurementMode.REPS_AND_DURATION,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            convention = WeightConvention.COMBINED_TOTAL,
        )
        val session = sessionRepository.startEmptyWorkout("Rules", System.currentTimeMillis())
        val repsRow = sessionRepository.addExercise(session.sessionId, reps.exerciseId)
        val timedRow = sessionRepository.addExercise(session.sessionId, timed.exerciseId)
        val mixedRow = sessionRepository.addExercise(session.sessionId, mixed.exerciseId)

        val setFor: suspend (String) -> SetEntry = { rowId ->
            sessionRepository.appendSet(rowId)
        }

        // REPS session: duration values are rejected (channel exclusivity per snapshot).
        assertRejected { sessionRepository.saveSet(setFor(repsRow.sessionExerciseId).copy(actualDurationSeconds = 30)) }
        assertRejected {
                sessionRepository.saveSet(
                    setFor(repsRow.sessionExerciseId)
                        .copy(targetDurationMinSeconds = 30, targetDurationMaxSeconds = 45),
                )
            }
        // DURATION session: rep values are rejected; weight is rejected (NO_EXTERNAL_LOAD).
        assertRejected { sessionRepository.saveSet(setFor(timedRow.sessionExerciseId).copy(actualReps = 10)) }
        assertRejected { sessionRepository.saveSet(setFor(timedRow.sessionExerciseId).copy(weightKg = 5.0)) }
        // Duration sanity band and all-or-nothing duration targets.
        assertRejected { sessionRepository.saveSet(setFor(timedRow.sessionExerciseId).copy(actualDurationSeconds = 0)) }
        assertRejected {
                sessionRepository.saveSet(setFor(timedRow.sessionExerciseId).copy(actualDurationSeconds = 86_401))
            }
        assertRejected {
                sessionRepository.saveSet(
                    setFor(timedRow.sessionExerciseId).copy(targetDurationMinSeconds = 30),
                )
            }
        assertRejected {
                sessionRepository.saveSet(
                    setFor(timedRow.sessionExerciseId)
                        .copy(targetDurationMinSeconds = 45, targetDurationMaxSeconds = 30),
                )
            }
        // REPS_AND_DURATION: completion is DERIVED, so a set that records neither channel can
        // never be "completed" — such a write is stored NOT logged regardless of the flag the
        // caller passes.
        val channelless = sessionRepository.saveSet(
            setFor(mixedRow.sessionExerciseId).copy(isCompleted = true),
        )
        assertFalse(channelless.isCompleted)
        // Either/both channels valid; any recorded channel logs the set (the weight channel
        // is filled too — this exercise's load mode requires it).
        sessionRepository.saveSet(
            setFor(mixedRow.sessionExerciseId).copy(weightKg = 80.0, actualReps = 8),
        )
        val bothChannels = sessionRepository.saveSet(
            setFor(mixedRow.sessionExerciseId).copy(weightKg = 80.0, actualDurationSeconds = 40),
        )
        assertEquals(40, bothChannels.actualDurationSeconds)
        assertTrue(bothChannels.isCompleted)
    }

    @Test
    fun timedExerciseLogsPerSetDurationsWithFlagsAndOptionalWeight() = runBlocking {
        // The product owner's worked example: Spanish squat target 30–45 s; sets 38/42/35 s,
        // with warm-up states and an OPTIONAL weighted vest on the first set (DURATION +
        // BODYWEIGHT_PLUS_LOAD — load optional under the derived logging rule, so the vest is
        // recorded on one set only).
        val spanishSquat = saveExercise(
            "Spanish Squat",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
            convention = WeightConvention.COMBINED_TOTAL,
            durationMin = 30,
            durationMax = 45,
        )
        val session = sessionRepository.startEmptyWorkout("Rehab", System.currentTimeMillis())
        val row = sessionRepository.addExercise(session.sessionId, spanishSquat.exerciseId)
        val durations = intArrayOf(38, 42, 35)
        durations.forEachIndexed { index, seconds ->
            val set = sessionRepository.appendSet(row.sessionExerciseId)
            sessionRepository.saveSet(
                set.copy(
                    actualDurationSeconds = seconds,
                    weightKg = if (index == 0) 10.0 else null,
                    isWarmup = index == 0,
                ),
            )
        }
        val logged = sessionRepository.getSets(row.sessionExerciseId).sortedBy { it.setNumber }
        assertEquals(listOf(38, 42, 35), logged.map { it.actualDurationSeconds })
        // Runtime-appended sets follow the Task 4 append semantics: the target plan inherits
        // from the PRECEDING set; exercise defaults resolve on routine start (§24A.5).
        logged.forEach { assertNull(it.targetDurationMinSeconds) }
        assertTrue(logged[0].isWarmup)
        assertEquals(10.0, logged[0].weightKg!!, 0.0)
        logged.forEach { assertTrue(it.isCompleted); assertNull(it.actualReps) }
    }

    @Test
    fun appendSetInheritsDurationTargetsOnlyInDurationCapableSessions() = runBlocking {
        val timed = saveExercise(
            "Hold",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.NO_EXTERNAL_LOAD,
            convention = WeightConvention.NONE,
        )
        val session = sessionRepository.startEmptyWorkout("Append", System.currentTimeMillis())
        val row = sessionRepository.addExercise(session.sessionId, timed.exerciseId)
        sessionRepository.saveSet(
            sessionRepository.appendSet(row.sessionExerciseId)
                .copy(targetDurationMinSeconds = 30, targetDurationMaxSeconds = 45, actualDurationSeconds = 40),
        )
        val appended = sessionRepository.appendSet(row.sessionExerciseId)
        assertEquals(30, appended.targetDurationMinSeconds)
        assertEquals(45, appended.targetDurationMaxSeconds)
        assertNull(appended.actualDurationSeconds) // plan carries over, the result does not
    }

    @Test
    fun prefillCopiesDurationPlanDataAndNeverActuals() = runBlocking {
        val timed = saveExercise(
            "Hold P",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            convention = WeightConvention.COMBINED_TOTAL,
        )
        val source = sessionRepository.startEmptyWorkout("Source", System.currentTimeMillis())
        val sourceRow = sessionRepository.addExercise(source.sessionId, timed.exerciseId)
        val sourceSet = sessionRepository.saveSet(
            sessionRepository.appendSet(sourceRow.sessionExerciseId)
                .copy(
                    weightKg = 10.0,
                    actualDurationSeconds = 50,
                    targetDurationMinSeconds = 30,
                    targetDurationMaxSeconds = 45,
                    isCompleted = true,
                ),
        )
        sessionRepository.completeSession(source.sessionId, System.currentTimeMillis())

        val target = sessionRepository.startEmptyWorkout("Target", System.currentTimeMillis())
        val targetRow = sessionRepository.addExercise(target.sessionId, timed.exerciseId)
        sessionRepository.appendSet(targetRow.sessionExerciseId)
        sessionRepository.prefillFromPrevious(targetRow.sessionExerciseId, listOf(sourceSet))

        val prefilled = sessionRepository.getSets(targetRow.sessionExerciseId).single()
        assertEquals(10.0, prefilled.weightKg!!, 0.0) // plan data
        assertEquals(30, prefilled.targetDurationMinSeconds) // plan data
        assertEquals(45, prefilled.targetDurationMaxSeconds)
        assertNull(prefilled.actualDurationSeconds) // the result is never copied
        assertTrue(!prefilled.isCompleted)
        assertNotEquals(sourceSet.setId, prefilled.setId) // fresh identity
    }

    @Test
    fun copyFromPreviousSessionFiltersSuggestionsThroughTheFreshSnapshot() = runBlocking {
        val timed = saveExercise(
            "Hold C",
            measurementMode = MeasurementMode.DURATION,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            convention = WeightConvention.COMBINED_TOTAL,
            durationMin = 30,
            durationMax = 45,
        )
        val source = sessionRepository.startEmptyWorkout("Source", System.currentTimeMillis())
        val sourceRow = sessionRepository.addExercise(source.sessionId, timed.exerciseId)
        sessionRepository.saveSet(
            sessionRepository.appendSet(sourceRow.sessionExerciseId)
                .copy(
                    actualDurationSeconds = 50,
                    targetDurationMinSeconds = 30,
                    targetDurationMaxSeconds = 45,
                    isCompleted = true,
                ),
        )
        sessionRepository.completeSession(source.sessionId, System.currentTimeMillis())

        val copied = sessionRepository.startWorkoutFromPreviousSession(source.sessionId, System.currentTimeMillis())
        val row = sessionRepository.getSessionExercises(copied.sessionId).single()
        assertEquals(MeasurementMode.DURATION, row.measurementMode)
        val set = sessionRepository.getSets(row.sessionExerciseId).single()
        // The duration TARGET plan carries over; the actual 50 s never does.
        assertEquals(30, set.targetDurationMinSeconds)
        assertEquals(45, set.targetDurationMaxSeconds)
        assertNull(set.actualDurationSeconds)
    }

    @Test
    fun durationAnalyticsProjectionIsChannelSeparated() = runBlocking {
        val mixed = saveExercise(
            "Mixed Analytics",
            measurementMode = MeasurementMode.REPS_AND_DURATION,
            loadMode = LoadMode.BODYWEIGHT_PLUS_LOAD,
            convention = WeightConvention.COMBINED_TOTAL,
        )
        val session = sessionRepository.startEmptyWorkout("Analytics", System.currentTimeMillis())
        val row = sessionRepository.addExercise(session.sessionId, mixed.exerciseId)
        // Duration set (eligible), rep set (weight channel), warm-up duration set (excluded),
        // not-logged set — no channels recorded (excluded).
        sessionRepository.saveSet(
            sessionRepository.appendSet(row.sessionExerciseId)
                .copy(actualDurationSeconds = 38, targetDurationMinSeconds = 30, targetDurationMaxSeconds = 45),
        )
        sessionRepository.saveSet(
            sessionRepository.appendSet(row.sessionExerciseId)
                .copy(weightKg = 80.0, actualReps = 5),
        )
        sessionRepository.saveSet(
            sessionRepository.appendSet(row.sessionExerciseId)
                .copy(actualDurationSeconds = 90, isWarmup = true),
        )
        sessionRepository.saveSet(
            sessionRepository.appendSet(row.sessionExerciseId),
        )
        sessionRepository.completeSession(session.sessionId, System.currentTimeMillis())

        val durationRows = analyticsRepository.getDurationChartRows(mixed.exerciseId, null)
        assertEquals(1, durationRows.size)
        assertEquals(38, durationRows[0].actualDurationSeconds)
        val weightRows = analyticsRepository.getChartRows(mixed.exerciseId, null)
        assertEquals(1, weightRows.size)
        assertEquals(80.0, weightRows[0].weightKg, 0.0)
        // The pure aggregation over the projected rows plots the max eligible duration.
        val chart = DurationChartAggregator.aggregate(durationRows, TimeZone.getTimeZone("UTC"))
        assertEquals(38, chart.series.single().points.single().durationSeconds)
    }

    /** Asserts the repository boundary rejects the block with an IllegalArgumentException. */
    private suspend fun assertRejected(block: suspend () -> Unit) {
        val error = try {
            block()
            null
        } catch (error: IllegalArgumentException) {
            error
        }
        assertNotNull("Expected the repository validation boundary to reject this write", error)
    }

    private suspend fun saveExercise(
        name: String,
        measurementMode: MeasurementMode = MeasurementMode.REPS,
        loadMode: LoadMode = LoadMode.EXTERNAL_WEIGHT,
        convention: WeightConvention = WeightConvention.COMBINED_TOTAL,
        repMin: Int? = null,
        repMax: Int? = null,
        durationMin: Int? = null,
        durationMax: Int? = null,
    ): Exercise = exerciseRepository.saveExercise(
        Exercise(
            exerciseId = "",
            name = name,
            category = ExerciseCategory.OTHER,
            equipment = null,
            // The frozen legacy alias keeps the deprecated column populated (plan §24A.3).
            exerciseType = loadMode.legacyExerciseTypeAlias,
            loadMode = loadMode,
            measurementMode = measurementMode,
            weightConvention = convention,
            defaultRepMin = repMin,
            defaultRepMax = repMax,
            defaultDurationMinSeconds = durationMin,
            defaultDurationMaxSeconds = durationMax,
            isCustom = true,
            isArchived = false,
            createdAt = 0L,
            updatedAt = 0L,
        ),
    )
}