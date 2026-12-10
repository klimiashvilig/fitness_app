package com.liftlog.app.ui.progress

import com.liftlog.app.domain.analytics.ChartPoint
import com.liftlog.app.domain.analytics.ChartSeries
import com.liftlog.app.domain.analytics.ExerciseChart
import com.liftlog.app.domain.analytics.RepRangeBucket
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.legacyExerciseTypeAlias
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Task 6 presentation-layer rules that are pure and therefore JVM-tested: the chart tooltip
 * text (plan §8.1 — date, weight + current unit, target range or Unspecified, actual reps of
 * the representative set, tied-set count) and the honest "what is plotted" note per exercise
 * type/convention (§3.4 of the Task 6 authorization).
 */
class ExerciseProgressTooltipTest {

    private fun dayStart(): Long = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(2026, Calendar.MARCH, 3, 0, 0, 0)
    }.timeInMillis

    private val chart = ExerciseChart(
        series = listOf(
            ChartSeries(
                bucket = RepRangeBucket(4, 6),
                points = listOf(
                    ChartPoint(
                        dayStartMillis = dayStart(),
                        weightKg = 85.0,
                        actualReps = 6,
                        setId = "s1",
                        tiedSetCount = 1,
                    ),
                    ChartPoint(
                        dayStartMillis = dayStart() + 86_400_000,
                        weightKg = 85.0,
                        actualReps = 5,
                        setId = "s2",
                        tiedSetCount = 3,
                    ),
                ),
            ),
            ChartSeries(
                bucket = RepRangeBucket(null, null),
                points = listOf(
                    ChartPoint(
                        dayStartMillis = dayStart(),
                        weightKg = 60.0,
                        actualReps = null,
                        setId = "s3",
                        tiedSetCount = 1,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun tooltipShowsDateWeightRangeAndRepsInKilograms() {
        val text = tooltipForPoint(chart, RepRangeBucket(4, 6), dayStart(), WeightUnit.KG)!!
        assertTrue(text.contains("85 kg"))
        assertTrue(text.contains("4–6 reps"))
        assertTrue(text.contains("6 reps"))
        // No tie note when only one set holds the max.
        assertTrue(!text.contains("tied"))
    }

    @Test
    fun tooltipNotesAdditionalTiedSets() {
        val text = tooltipForPoint(chart, RepRangeBucket(4, 6), dayStart() + 86_400_000, WeightUnit.KG)!!
        assertTrue(text.contains("(+2 tied sets)"))
    }

    @Test
    fun tooltipConvertsTheStoredKilogramsToTheSelectedDisplayUnit() {
        val text = tooltipForPoint(chart, RepRangeBucket(4, 6), dayStart(), WeightUnit.LB)!!
        // 85 kg = 187.39... lb → "187.4 lb" (display conversion only).
        assertTrue(text.contains("187.4 lb"))
        assertTrue(!text.contains("85 kg"))
    }

    @Test
    fun unspecifiedBucketTooltipSaysUnspecifiedAndHandlesMissingReps() {
        val text = tooltipForPoint(chart, RepRangeBucket(null, null), dayStart(), WeightUnit.KG)!!
        assertTrue(text.contains("Unspecified"))
        assertTrue(text.contains("60 kg"))
        assertTrue(text.contains("– reps"))
    }

    @Test
    fun unknownPointOrBucketResolvesToNull() {
        assertNull(tooltipForPoint(chart, RepRangeBucket(8, 10), dayStart(), WeightUnit.KG))
        assertNull(tooltipForPoint(chart, RepRangeBucket(4, 6), dayStart() + 999_999, WeightUnit.KG))
    }

    @Test
    fun plottedValueNoteIsHonestPerLoadModeAndConvention() {
        // Task 7: the note keys on the authoritative loadMode — the deprecated legacy
        // exerciseType is never consulted.
        val bodyweightPlusLoad = exercise(LoadMode.BODYWEIGHT_PLUS_LOAD, WeightConvention.COMBINED_TOTAL)
        assertTrue(plottedValueNote(bodyweightPlusLoad).contains("ADDED external load"))
        val perItem = exercise(LoadMode.EXTERNAL_WEIGHT, WeightConvention.PER_ITEM)
        assertTrue(plottedValueNote(perItem).contains("per item"))
        val combined = exercise(LoadMode.EXTERNAL_WEIGHT, WeightConvention.COMBINED_TOTAL)
        assertTrue(plottedValueNote(combined).contains("total load"))
        val plain = exercise(LoadMode.BODYWEIGHT_ONLY, WeightConvention.NONE)
        assertTrue(plottedValueNote(plain).contains("recorded weight"))
    }

    private fun exercise(loadMode: LoadMode, convention: WeightConvention) = Exercise(
        exerciseId = "e",
        name = "Test",
        category = ExerciseCategory.CHEST,
        equipment = null,
        // The deprecated legacy classification stays populated via the frozen alias — the
        // plotted-value note must ignore it (plan §24A.3).
        exerciseType = loadMode.legacyExerciseTypeAlias,
        loadMode = loadMode,
        measurementMode = MeasurementMode.REPS,
        weightConvention = convention,
        defaultRepMin = null,
        defaultRepMax = null,
        isCustom = false,
        isArchived = false,
        createdAt = 0L,
        updatedAt = 0L,
    )
}
