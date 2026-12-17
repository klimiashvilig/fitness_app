package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.AdjustTarget
import com.liftlog.app.domain.model.ExerciseAdjustPlan
import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The adjust-sheet rules: plan building (only changed aspects), the set-count diff (rows to
 * add/remove, warm-ups untouched, never below 1), removal-data detection, mixed-target
 * detection and the dropdown option lists.
 */
class ExerciseAdjustRulesTest {

    private fun set(
        number: Int = 1,
        isWarmup: Boolean = false,
        weightKg: Double? = null,
        weightText: String = "",
        repsText: String = "",
        durationText: String = "",
        rirText: String = "",
        actualReps: Int? = null,
        actualDurationSeconds: Int? = null,
        rir: Int? = null,
        targetRepMin: Int? = null,
        targetRepMax: Int? = null,
        targetDurationMin: Int? = null,
        targetDurationMax: Int? = null,
        outcome: SetOutcome = SetOutcome.NOT_LOGGED,
    ) = WorkoutSetUi(
        setId = "s$number",
        setNumber = number,
        label = if (isWarmup) "Warm-up $number" else "Set $number",
        weightText = weightText,
        repsText = repsText,
        durationText = durationText,
        targetMinText = "",
        targetMaxText = "",
        targetDurationMinText = "",
        targetDurationMaxText = "",
        rirText = rirText,
        weightKg = weightKg,
        weightUnit = if (weightKg != null) WeightUnit.KG else null,
        displayUnit = WeightUnit.KG,
        actualReps = actualReps,
        targetRepMin = targetRepMin,
        targetRepMax = targetRepMax,
        actualDurationSeconds = actualDurationSeconds,
        targetDurationMinSeconds = targetDurationMin,
        targetDurationMaxSeconds = targetDurationMax,
        rir = rir,
        isWarmup = isWarmup,
        outcome = outcome,
        allowsWeight = true,
        showsReps = true,
        showsDuration = false,
        weightLabel = "Total",
        inputError = null,
    )

    private fun initial(
        count: Int = 3,
        rep: AdjustTarget = AdjustTarget(8, 12),
        duration: AdjustTarget = AdjustTarget(null, null),
        repMixed: Boolean = false,
        durationMixed: Boolean = false,
        noWeights: Boolean = false,
        restSeconds: Int? = null,
    ) = AdjustSheetInitial(
        workingSetCount = count,
        repTarget = rep,
        durationTarget = duration,
        repMixed = repMixed,
        durationMixed = durationMixed,
        noWeightsOn = noWeights,
        restSeconds = restSeconds,
    )

    private fun current(
        count: Int = 3,
        repMin: Int? = 8,
        repMax: Int? = 12,
        durationMin: String = "",
        durationMax: String = "",
        noWeights: Boolean = false,
        restText: String = "",
    ) = AdjustSheetCurrent(
        workingSetCount = count,
        repMin = repMin,
        repMax = repMax,
        durationMinText = durationMin,
        durationMaxText = durationMax,
        noWeights = noWeights,
        restText = restText,
    )

    // ---- buildAdjustPlan: only changed aspects are written ----

    @Test
    fun untouchedSheetProducesAnEmptyPlan() {
        val plan = buildAdjustPlan(initial(), current())
        assertNull(plan.workingSetCount)
        assertNull(plan.repTarget)
        assertNull(plan.durationTarget)
        assertNull(plan.noWeights)
    }

    @Test
    fun setCountChangeIsCarriedAlone() {
        val plan = buildAdjustPlan(initial(count = 3), current(count = 5))
        assertEquals(5, plan.workingSetCount)
        assertNull(plan.repTarget)
        assertNull(plan.durationTarget)
        assertNull(plan.noWeights)
    }

    @Test
    fun changedRepTargetIsCarriedAndUnchangedRepTargetIsNot() {
        val changed = buildAdjustPlan(initial(), current(repMin = 8, repMax = 15))
        assertEquals(AdjustTarget(8, 15), changed.repTarget)
        assertNull(changed.workingSetCount)

        val untouched = buildAdjustPlan(initial(), current(repMin = 8, repMax = 12))
        assertNull(untouched.repTarget)
    }

    @Test
    fun mixedTargetsStartEmptySoTouchingAFieldIsAChange() {
        val mixedInitial = initial(rep = AdjustTarget(null, null), repMixed = true)
        // Untouched: the values still equal the (empty) starting picture — nothing written.
        assertNull(buildAdjustPlan(mixedInitial, current(repMin = null, repMax = null)).repTarget)
        // Filling both dropdowns replaces the mixed targets.
        val filled = buildAdjustPlan(mixedInitial, current(repMin = 8, repMax = 12))
        assertEquals(AdjustTarget(8, 12), filled.repTarget)
    }

    @Test
    fun clearingAnExistingDurationTargetIsAChange() {
        val withDuration = initial(duration = AdjustTarget(60, 90))
        val cleared = buildAdjustPlan(withDuration, current(durationMin = "", durationMax = ""))
        assertEquals(AdjustTarget(null, null), cleared.durationTarget)

        val changed = buildAdjustPlan(withDuration, current(durationMin = "45", durationMax = "75"))
        assertEquals(AdjustTarget(45, 75), changed.durationTarget)
    }

    @Test
    fun emptyDurationWithoutAnExistingTargetIsNotAChange() {
        val plan = buildAdjustPlan(initial(), current(durationMin = "", durationMax = ""))
        assertNull(plan.durationTarget)
    }

    @Test
    fun noWeightsToggleIsCarriedOnlyWhenChanged() {
        val on = buildAdjustPlan(initial(noWeights = false), current(noWeights = true))
        assertEquals(true, on.noWeights)
        val off = buildAdjustPlan(initial(noWeights = true), current(noWeights = true))
        assertNull(off.noWeights)
    }

    // ---- set-count diff ----

    private val threeWorking = listOf(set(1), set(2), set(3))

    @Test
    fun increasingTheCountAddsWorkingSets() {
        val plan = ExerciseAdjustPlan(workingSetCount = 5)
        assertEquals(2, adjustSetsToAdd(threeWorking, plan))
        assertTrue(adjustSetsToRemove(threeWorking, plan).isEmpty())
    }

    @Test
    fun decreasingTheCountRemovesTheLastWorkingSets() {
        val sets = (1..5).map { set(it) }
        val plan = ExerciseAdjustPlan(workingSetCount = 2)
        assertEquals(0, adjustSetsToAdd(sets, plan))
        val removed = adjustSetsToRemove(sets, plan)
        assertEquals(listOf("s3", "s4", "s5"), removed.map { it.setId })
    }

    @Test
    fun removalNeverTouchesWarmUpsOrDropsBelowOneWorkingSet() {
        val sets = listOf(set(1, isWarmup = true), set(2), set(3))
        val toOne = adjustSetsToRemove(sets, ExerciseAdjustPlan(workingSetCount = 1))
        assertEquals(listOf("s3"), toOne.map { it.setId })
        // Even a (invalid) target below 1 removes down to ONE working set, never to zero.
        assertEquals(listOf("s3"), adjustSetsToRemove(sets, ExerciseAdjustPlan(workingSetCount = 0)).map { it.setId })
    }

    @Test
    fun untouchedCountAddsAndRemovesNothing() {
        val plan = ExerciseAdjustPlan(workingSetCount = null)
        assertEquals(0, adjustSetsToAdd(threeWorking, plan))
        assertTrue(adjustSetsToRemove(threeWorking, plan).isEmpty())
    }

    // ---- removal data detection ----

    @Test
    fun removalOfLoggedOrTypedDataIsDetected() {
        assertTrue(adjustRemovalTouchesData(listOf(set(1, weightKg = 40.0))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, weightText = "40"))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, actualReps = 10))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, repsText = "10"))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, actualDurationSeconds = 30))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, durationText = "30"))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, rir = 2))))
        assertTrue(adjustRemovalTouchesData(listOf(set(1, rirText = "2"))))
    }

    @Test
    fun removalOfEmptySetsIsNotData() {
        assertFalse(adjustRemovalTouchesData(listOf(set(1), set(2))))
        // Targets are the plan for a set, not logged work — they never count (same rule as
        // the single-set removal dialog).
        assertFalse(adjustRemovalTouchesData(listOf(set(1, targetRepMin = 8, targetRepMax = 12))))
        assertTrue(adjustRemovalTouchesData(emptyList()).not())
    }

    // ---- mixed detection and common targets ----

    @Test
    fun mixedDetectionFollowsTheDisagreementRule() {
        assertFalse(targetChannelMixed(listOf(8 to 12, 8 to 12)))
        // All-empty is uniform (the fields simply start empty), NOT mixed.
        assertFalse(targetChannelMixed(listOf(null to null, null to null)))
        assertTrue(targetChannelMixed(listOf(8 to 12, 8 to 15)))
        assertTrue(targetChannelMixed(listOf(null to null, 8 to 12)))
        assertFalse(targetChannelMixed(listOf(8 to 12)))
    }

    @Test
    fun commonTargetRequiresAgreementOnARealRange() {
        assertEquals(AdjustTarget(8, 12), commonAdjustTarget(listOf(8 to 12, 8 to 12)))
        assertNull(commonAdjustTarget(listOf(null to null, null to null)))
        assertNull(commonAdjustTarget(listOf(8 to 12, 8 to 15)))
        assertNull(commonAdjustTarget(emptyList()))
    }

    // ---- option lists and the starting picture ----

    @Test
    fun setCountOptionsCoverTenAndCarryALargerCurrentCount() {
        assertEquals((1..10).toList(), adjustSetCountOptions(3))
        assertEquals(((1..10) + 12), adjustSetCountOptions(12))
        assertEquals((1..10).toList(), adjustSetCountOptions(10))
    }

    @Test
    fun startingPictureSummarizesWorkingSetsOnly() {
        val sets = listOf(
            set(1, isWarmup = true, targetRepMin = 5, targetRepMax = 5),
            set(2, targetRepMin = 8, targetRepMax = 12),
            set(3, targetRepMin = 8, targetRepMax = 12),
        )
        val initial = adjustSheetInitial(sets, noWeightsOn = false, showsReps = true, showsDuration = false)
        assertEquals(2, initial.workingSetCount)
        assertEquals(AdjustTarget(8, 12), initial.repTarget)
        assertFalse(initial.repMixed)
        assertFalse(initial.durationMixed)
        assertFalse(initial.noWeightsOn)

        // A disagreeing working-set block is mixed even when one side carries a target.
        val mixed = adjustSheetInitial(
            listOf(set(1, targetRepMin = 8, targetRepMax = 12), set(2)),
            noWeightsOn = true,
            showsReps = true,
            showsDuration = true,
        )
        assertTrue(mixed.repMixed)
        assertEquals(AdjustTarget(null, null), mixed.repTarget)
        assertTrue(mixed.noWeightsOn)
    }

    @Test
    fun aHiddenChannelIsNeverMixedAndStaysEmpty() {
        val initial = adjustSheetInitial(
            listOf(set(1, targetRepMin = 8, targetRepMax = 12), set(2, targetRepMin = 5, targetRepMax = 5)),
            noWeightsOn = false,
            showsReps = false,
            showsDuration = false,
        )
        assertFalse(initial.repMixed)
        assertEquals(AdjustTarget(null, null), initial.repTarget)
    }

    // ---- rest between sets (stored only, no timer) ----

    @Test
    fun restFieldUntouchedChangesNothing() {
        val plan = buildAdjustPlan(initial(restSeconds = 45), current(restText = "45"))
        assertNull(plan.restSeconds)
        assertFalse(plan.restCleared)
    }

    @Test
    fun typedRestReplacesTheStoredRest() {
        val plan = buildAdjustPlan(initial(restSeconds = null), current(restText = "90"))
        assertEquals(90, plan.restSeconds)
        assertFalse(plan.restCleared)
    }

    @Test
    fun typedRestReplacesAStoredRestToo() {
        val plan = buildAdjustPlan(initial(restSeconds = 45), current(restText = "30"))
        assertEquals(30, plan.restSeconds)
        assertFalse(plan.restCleared)
    }

    @Test
    fun blankRestClearsAStoredRest() {
        val plan = buildAdjustPlan(initial(restSeconds = 45), current(restText = ""))
        assertNull(plan.restSeconds)
        assertTrue(plan.restCleared)
    }

    @Test
    fun blankRestWithNothingStoredChangesNothing() {
        val plan = buildAdjustPlan(initial(restSeconds = null), current(restText = ""))
        assertNull(plan.restSeconds)
        assertFalse(plan.restCleared)
    }

    @Test
    fun restValidatorAcceptsTheZeroTo3600Band() {
        assertNull(validateRestSecondsText(""))
        assertNull(validateRestSecondsText("0"))
        assertNull(validateRestSecondsText("3600"))
        assertNotNull(validateRestSecondsText("3601"))
        assertNotNull(validateRestSecondsText("-1"))
        assertNotNull(validateRestSecondsText("12.5"))
        assertNotNull(validateRestSecondsText("abc"))
    }

    @Test
    fun sheetInitialCarriesTheStoredRest() {
        val initial = adjustSheetInitial(
            sets = listOf(set()),
            noWeightsOn = false,
            showsReps = true,
            showsDuration = false,
            restSeconds = 75,
        )
        assertEquals(75, initial.restSeconds)
    }

}
