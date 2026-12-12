package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The add-exercise setup plan: target resolution must follow the routine-start precedence
 * (plan value wins, then the exercise default), stay per channel under the frozen measurement
 * mode, and allow empty targets (an empty target can never mark a set failed).
 */
class ExerciseSetupPlanTest {

    @Test
    fun planValueWinsOverExerciseDefault() {
        val plan = ExerciseSetupPlan(4, 8, 12, null, null)
        val targets = plan.resolveTargets(
            exercise = exercise(
                measurementMode = MeasurementMode.REPS,
                repMin = 5,
                repMax = 8,
                durationMin = 30,
                durationMax = 60,
            ),
            measurementMode = MeasurementMode.REPS,
        )
        assertEquals(8, targets.targetRepMin)
        assertEquals(12, targets.targetRepMax)
    }

    @Test
    fun emptyPlanFallsBackToExerciseDefaults() {
        val targets = ExerciseSetupPlan(3, null, null, null, null).resolveTargets(
            exercise = exercise(
                measurementMode = MeasurementMode.REPS,
                repMin = 5,
                repMax = 8,
                durationMin = 30,
                durationMax = 60,
            ),
            measurementMode = MeasurementMode.REPS,
        )
        assertEquals(5, targets.targetRepMin)
        assertEquals(8, targets.targetRepMax)
    }

    @Test
    fun exerciseWithoutDefaultsYieldsEmptyTargets() {
        val targets = ExerciseSetupPlan(3, null, null, null, null).resolveTargets(
            exercise = exercise(MeasurementMode.REPS, null, null, null, null),
            measurementMode = MeasurementMode.REPS,
        )
        assertNull(targets.targetRepMin)
        assertNull(targets.targetRepMax)
    }

    @Test
    fun durationChannelsResolveIndependently() {
        val targets = ExerciseSetupPlan(2, null, null, 45, 90).resolveTargets(
            exercise = exercise(
                measurementMode = MeasurementMode.DURATION,
                repMin = 5,
                repMax = 8,
                durationMin = 30,
                durationMax = 60,
            ),
            measurementMode = MeasurementMode.DURATION,
        )
        assertNull(targets.targetRepMin)
        assertNull(targets.targetRepMax)
        assertEquals(45, targets.targetDurationMinSeconds)
        assertEquals(90, targets.targetDurationMaxSeconds)
    }

    @Test
    fun repsAndDurationCopiesBothResolvedChannels() {
        val targets = ExerciseSetupPlan(3, 6, 10, 20, 40).resolveTargets(
            exercise = exercise(
                measurementMode = MeasurementMode.REPS_AND_DURATION,
                repMin = null,
                repMax = null,
                durationMin = null,
                durationMax = null,
            ),
            measurementMode = MeasurementMode.REPS_AND_DURATION,
        )
        assertEquals(6, targets.targetRepMin)
        assertEquals(10, targets.targetRepMax)
        assertEquals(20, targets.targetDurationMinSeconds)
        assertEquals(40, targets.targetDurationMaxSeconds)
    }

    @Test
    fun durationModeNeverCarriesRepTargets() {
        val targets = ExerciseSetupPlan(3, 6, 10, null, null).resolveTargets(
            exercise = exercise(MeasurementMode.DURATION, 5, 8, null, null),
            measurementMode = MeasurementMode.DURATION,
        )
        assertNull(targets.targetRepMin)
        assertNull(targets.targetRepMax)
    }

    @Test
    fun setCountMustBeAtLeastOne() {
        assertThrows(IllegalArgumentException::class.java) {
            ExerciseSetupPlan(0, null, null, null, null)
        }
    }

    private fun exercise(
        measurementMode: MeasurementMode,
        repMin: Int?,
        repMax: Int?,
        durationMin: Int?,
        durationMax: Int?,
    ) = Exercise(
        exerciseId = "e",
        name = "Test",
        category = ExerciseCategory.CHEST,
        equipment = null,
        exerciseType = ExerciseType.WEIGHTED,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        measurementMode = measurementMode,
        weightConvention = WeightConvention.COMBINED_TOTAL,
        defaultRepMin = repMin,
        defaultRepMax = repMax,
        defaultDurationMinSeconds = durationMin,
        defaultDurationMaxSeconds = durationMax,
        isCustom = false,
        isArchived = false,
        createdAt = 0L,
        updatedAt = 0L,
    )
}