package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The derived set-tracking rules (pure): effective load mode under "No weights", the
 * logging rule, the completed/failed outcome classification, and the working-set counts.
 */
class SetRulesTest {

    // ---- effectiveLoadMode ----

    @Test
    fun noWeightsOffKeepsTheBaseLoadMode() {
        LoadMode.entries.forEach { base ->
            assertEquals(base, effectiveLoadMode(base, noWeights = false))
        }
    }

    @Test
    fun noWeightsOnDropsExternalWeightButKeepsBodyweightMovements() {
        assertEquals(
            LoadMode.NO_EXTERNAL_LOAD,
            effectiveLoadMode(LoadMode.EXTERNAL_WEIGHT, noWeights = true),
        )
        assertEquals(
            LoadMode.BODYWEIGHT_ONLY,
            effectiveLoadMode(LoadMode.BODYWEIGHT_PLUS_LOAD, noWeights = true),
        )
        assertEquals(
            LoadMode.BODYWEIGHT_ONLY,
            effectiveLoadMode(LoadMode.BODYWEIGHT_ONLY, noWeights = true),
        )
        assertEquals(
            LoadMode.NO_EXTERNAL_LOAD,
            effectiveLoadMode(LoadMode.NO_EXTERNAL_LOAD, noWeights = true),
        )
    }

    @Test
    fun weightConventionIsNoneWheneverTheEffectiveModeDisallowsExternalWeight() {
        assertEquals(
            WeightConvention.NONE,
            effectiveWeightConvention(LoadMode.BODYWEIGHT_ONLY, WeightConvention.PER_ITEM),
        )
        assertEquals(
            WeightConvention.NONE,
            effectiveWeightConvention(LoadMode.NO_EXTERNAL_LOAD, WeightConvention.COMBINED_TOTAL),
        )
        assertEquals(
            WeightConvention.PER_ITEM,
            effectiveWeightConvention(LoadMode.EXTERNAL_WEIGHT, WeightConvention.PER_ITEM),
        )
        assertEquals(
            WeightConvention.COMBINED_TOTAL,
            effectiveWeightConvention(LoadMode.BODYWEIGHT_PLUS_LOAD, WeightConvention.COMBINED_TOTAL),
        )
    }

    // ---- isSetLogged ----

    @Test
    fun externalWeightRequiresTheWeightChannel() {
        // Null weight never logs; 0 kg DOES count as specified.
        assertFalse(isSetLogged(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, null, 8, null))
        assertTrue(isSetLogged(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, 0.0, 8, null))
        assertTrue(isSetLogged(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, 70.25, 8, null))
    }

    @Test
    fun weightIsOptionalForBodyweightPlusLoadAndUnusedOtherwise() {
        // BODYWEIGHT_PLUS_LOAD: reps alone log the set.
        assertTrue(isSetLogged(LoadMode.BODYWEIGHT_PLUS_LOAD, MeasurementMode.REPS, null, 12, null))
        // BODYWEIGHT_ONLY / NO_EXTERNAL_LOAD never look at weight at all.
        assertTrue(isSetLogged(LoadMode.BODYWEIGHT_ONLY, MeasurementMode.REPS, null, 20, null))
        assertTrue(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS, null, 20, null))
    }

    @Test
    fun repsModeRequiresRepsAndDurationModeRequiresDuration() {
        assertFalse(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS, null, null, 90))
        assertFalse(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.DURATION, null, 10, null))
        assertTrue(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.DURATION, null, null, 90))
    }

    @Test
    fun repsAndDurationAcceptsEitherChannel() {
        assertTrue(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS_AND_DURATION, null, 5, null))
        assertTrue(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS_AND_DURATION, null, null, 60))
        assertFalse(isSetLogged(LoadMode.NO_EXTERNAL_LOAD, MeasurementMode.REPS_AND_DURATION, null, null, null))
        // Weight still gates the external-weight mode on top of the channel rule.
        assertFalse(
            isSetLogged(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS_AND_DURATION, null, 5, 60),
        )
    }

    @Test
    fun warmUpSetsUseTheSameLoggingRule() {
        // The rule takes no warm-up parameter: the same inputs judge warm-ups and working
        // sets identically — this test pins that contract.
        assertFalse(isSetLogged(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, null, 8, null))
        assertTrue(isSetLogged(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, 40.0, 8, null))
    }

    // ---- setOutcome ----

    @Test
    fun unloggedSetsAreNeverCompletedOrFailed() {
        assertEquals(
            SetOutcome.NOT_LOGGED,
            setOutcome(
                loadMode = LoadMode.EXTERNAL_WEIGHT,
                measurementMode = MeasurementMode.REPS,
                weightKg = null,
                actualReps = 2,
                actualDurationSeconds = null,
                targetRepMin = 5,
                targetDurationMinSeconds = null,
            ),
        )
    }

    @Test
    fun noTargetMinimumCannotFail() {
        assertEquals(
            SetOutcome.COMPLETED,
            setOutcome(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, 60.0, 3, null, null, null),
        )
    }

    @Test
    fun meetingTheMinimumExactlyIsCompletedAndBelowItFails() {
        assertEquals(
            SetOutcome.COMPLETED,
            setOutcome(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, 60.0, 5, null, 5, null),
        )
        assertEquals(
            SetOutcome.FAILED,
            setOutcome(LoadMode.EXTERNAL_WEIGHT, MeasurementMode.REPS, 60.0, 4, null, 5, null),
        )
    }

    @Test
    fun durationTargetAppliesToTheDurationChannelOnly() {
        // A reps-only set with a duration target minimum can never fail on that target.
        assertEquals(
            SetOutcome.COMPLETED,
            setOutcome(
                LoadMode.NO_EXTERNAL_LOAD,
                MeasurementMode.REPS,
                null, 3, null,
                targetRepMin = null,
                targetDurationMinSeconds = 60,
            ),
        )
        assertEquals(
            SetOutcome.FAILED,
            setOutcome(
                LoadMode.NO_EXTERNAL_LOAD,
                MeasurementMode.DURATION,
                null, null, 59,
                targetRepMin = null,
                targetDurationMinSeconds = 60,
            ),
        )
        assertEquals(
            SetOutcome.COMPLETED,
            setOutcome(
                LoadMode.NO_EXTERNAL_LOAD,
                MeasurementMode.DURATION,
                null, null, 60,
                targetRepMin = null,
                targetDurationMinSeconds = 60,
            ),
        )
    }

    @Test
    fun anyLoggedChannelBelowItsOwnMinimumFails() {
        // REPS_AND_DURATION: reps below target fails even when the duration is above.
        assertEquals(
            SetOutcome.FAILED,
            setOutcome(
                LoadMode.NO_EXTERNAL_LOAD,
                MeasurementMode.REPS_AND_DURATION,
                null, 4, 90,
                targetRepMin = 5,
                targetDurationMinSeconds = 60,
            ),
        )
        // The reverse: duration below target fails even with reps above.
        assertEquals(
            SetOutcome.FAILED,
            setOutcome(
                LoadMode.NO_EXTERNAL_LOAD,
                MeasurementMode.REPS_AND_DURATION,
                null, 8, 30,
                targetRepMin = 5,
                targetDurationMinSeconds = 60,
            ),
        )
    }

    @Test
    fun setEntryOverloadUsesTheSnapshot() {
        val snapshot = SessionExercise(
            sessionExerciseId = "sx-1",
            sessionId = "s-1",
            exerciseId = "ex-1",
            exerciseOrder = 1,
            notes = null,
            measurementMode = MeasurementMode.REPS,
            loadMode = LoadMode.EXTERNAL_WEIGHT,
            weightConvention = WeightConvention.COMBINED_TOTAL,
        )
        val set = setEntry(setId = "st-1", weightKg = 10.0, actualReps = 3, targetRepMin = 5)
        assertEquals(SetOutcome.FAILED, setOutcome(set, snapshot))
        assertEquals(
            SetOutcome.NOT_LOGGED,
            setOutcome(set.copy(weightKg = null), snapshot),
        )
    }

    // ---- SetCounts ----

    @Test
    fun countsCoverWorkingSetsOnlyWithWarmUpsSeparate() {
        val snapshot = snapshotFor("sx-1")
        val sets = listOf(
            setEntry("st-1", "sx-1", 1, weightKg = 60.0, actualReps = 8, targetRepMin = 5, targetRepMax = 8),
            setEntry("st-2", "sx-1", 2, weightKg = 60.0, actualReps = 3, targetRepMin = 5, targetRepMax = 8),
            setEntry("st-3", "sx-1", 3, weightKg = null, actualReps = null), // not logged
            setEntry("st-4", "sx-1", 4, weightKg = 40.0, actualReps = 9, isWarmup = true),
        )
        val counts = SetCounts.of(sets, mapOf(snapshot.sessionExerciseId to snapshot))
        assertEquals(3, counts.total)
        assertEquals(1, counts.completed)
        assertEquals(1, counts.failed)
        assertEquals(1, counts.notLogged)
        assertEquals(1, counts.warmUp)
    }

    @Test
    fun emptyAndWarmUpOnlySetsCountZeroWorkingSets() {
        val snapshot = snapshotFor("sx-1")
        assertEquals(
            SetCounts(0, 0, 0, 0, 0),
            SetCounts.of(emptyList(), mapOf(snapshot.sessionExerciseId to snapshot)),
        )
        val counts = SetCounts.of(
            listOf(setEntry("st-1", "sx-1", 1, weightKg = 40.0, actualReps = 9, isWarmup = true)),
            mapOf(snapshot.sessionExerciseId to snapshot),
        )
        assertEquals(SetCounts(0, 0, 0, 0, 1), counts)
    }

    @Test
    fun aSetWithAMissingSnapshotCountsAsNotLogged() {
        val counts = SetCounts.of(
            listOf(setEntry("st-1", "sx-missing", 1, weightKg = 60.0, actualReps = 8)),
            emptyMap(),
        )
        assertEquals(SetCounts(1, 0, 0, 1, 0), counts)
    }

    @Test
    fun workoutSummaryCarriesTheDerivedCounts() {
        val session = WorkoutSession(
            sessionId = "s-1",
            routineId = null,
            routineNameSnapshot = null,
            sessionName = "Test",
            startedAt = 1_000L,
            completedAt = 2_000L,
            notes = null,
            createdAt = 0L,
            updatedAt = 0L,
        )
        val snapshot = snapshotFor("sx-1")
        val summary = WorkoutSummary.of(
            session = session,
            exercises = listOf(snapshot),
            sets = listOf(
                setEntry("st-1", "sx-1", 1, weightKg = 60.0, actualReps = 8, targetRepMin = 5, targetRepMax = 8),
                setEntry("st-2", "sx-1", 2, weightKg = 60.0, actualReps = 2, targetRepMin = 5, targetRepMax = 8),
                setEntry("st-3", "sx-1", 3, isWarmup = true),
            ),
        )
        assertEquals(SetCounts(2, 1, 1, 0, 1), summary.setCounts)
        assertEquals(1_000L, summary.durationMillis)
    }

    // ---- unit helpers for the entered-unit model ----

    @Test
    fun typedTextIsParsedInTheDeclaredUnitAndConvertedToCanonicalKg() {
        // 110 lb typed under the lb selector stores ~49.8952 kg — the unit declares the
        // number's unit; nothing re-renders the digits.
        val canonical = typedWeightToCanonicalKg("110", WeightUnit.LB)!!
        assertEquals(110 / POUNDS_PER_KILOGRAM, canonical, 1e-9)
        assertEquals(110.0, typedWeightToCanonicalKg("110", WeightUnit.KG)!!, 0.0)
    }

    @Test
    fun typedWeightRejectsEmptyGarbageAndNegativeText() {
        assertNull(typedWeightToCanonicalKg("", WeightUnit.KG))
        assertNull(typedWeightToCanonicalKg("  ", WeightUnit.LB))
        assertNull(typedWeightToCanonicalKg("abc", WeightUnit.KG))
        assertNull(typedWeightToCanonicalKg("7-", WeightUnit.KG))
        assertNull(typedWeightToCanonicalKg("-5", WeightUnit.KG))
        assertNull(typedWeightToCanonicalKg("NaN", WeightUnit.KG))
        // 0 is a valid typed weight (0 counts as specified).
        assertEquals(0.0, typedWeightToCanonicalKg("0", WeightUnit.LB)!!, 0.0)
    }

    @Test
    fun canonicalKgRendersBackInItsOwnEnteredUnit() {
        // The core C-D1 promise: 110 entered as lb stays exactly "110" everywhere on its row.
        val canonicalLb = canonicalWeightValue(110.0, WeightUnit.LB)
        assertEquals("110 lb", formatEntryWeight(canonicalLb, WeightUnit.LB, WeightUnit.KG))
        assertEquals("110", formatEntryWeightForInput(canonicalLb, WeightUnit.LB, WeightUnit.KG))
        // The same value shown under the GLOBAL unit converts (comparison/reporting rule).
        assertEquals(
            "49.9 kg",
            formatWeight(displayWeightValue(canonicalLb, WeightUnit.KG), WeightUnit.KG),
        )
        // A kg-entered set renders in kg.
        assertEquals("82.5 kg", formatEntryWeight(82.5, WeightUnit.KG, WeightUnit.LB))
    }

    @Test
    fun legacyNullUnitRowsDisplayInTheGlobalUnit() {
        assertEquals(WeightUnit.LB, displayUnitFor(null, WeightUnit.LB))
        assertEquals(WeightUnit.KG, displayUnitFor(null, WeightUnit.KG))
        assertEquals(WeightUnit.LB, displayUnitFor(WeightUnit.LB, WeightUnit.KG))
        assertEquals("132.3 lb", formatEntryWeight(60.0, null, WeightUnit.LB))
        assertNull(formatEntryWeight(null, WeightUnit.LB, WeightUnit.KG))
        assertNull(formatEntryWeightForInput(null, null, WeightUnit.KG))
    }

    // ---- fixtures ----

    private fun snapshotFor(sessionExerciseId: String) = SessionExercise(
        sessionExerciseId = sessionExerciseId,
        sessionId = "s-1",
        exerciseId = "ex-1",
        exerciseOrder = 1,
        notes = null,
        measurementMode = MeasurementMode.REPS,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        weightConvention = WeightConvention.COMBINED_TOTAL,
    )

    private fun setEntry(
        setId: String,
        sessionExerciseId: String = "sx-1",
        setNumber: Int = 1,
        weightKg: Double? = null,
        actualReps: Int? = null,
        targetRepMin: Int? = null,
        targetRepMax: Int? = null,
        isWarmup: Boolean = false,
    ) = SetEntry(
        setId = setId,
        sessionExerciseId = sessionExerciseId,
        setNumber = setNumber,
        weightKg = weightKg,
        actualReps = actualReps,
        targetRepMin = targetRepMin,
        targetRepMax = targetRepMax,
        isWarmup = isWarmup,
        isCompleted = false,
        rir = null,
        createdAt = 0L,
        updatedAt = 0L,
    )
}