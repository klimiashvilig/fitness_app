package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Task 6 kg/lb conversion fixtures (plan §5.5, resolves KI-8; required fixture list #15):
 * the exact architecture factor, kg→lb display, lb→kg input, round-trip within the defined
 * display precision, delta rendering, and the default preference for an installation with
 * no stored unit key.
 */
class WeightUnitsTest {

    @Test
    fun conversionUsesTheExactArchitectureFactor() {
        assertEquals(2.2046226218, POUNDS_PER_KILOGRAM, 0.0)
        assertEquals(2.2046226218, displayWeightValue(1.0, WeightUnit.LB), 1e-12)
        assertEquals(1.0, canonicalWeightValue(POUNDS_PER_KILOGRAM, WeightUnit.LB), 1e-12)
        // Kilograms are the identity in both directions (canonical storage unit).
        assertEquals(72.5, displayWeightValue(72.5, WeightUnit.KG), 0.0)
        assertEquals(72.5, canonicalWeightValue(72.5, WeightUnit.KG), 0.0)
    }

    @Test
    fun kilogramToPoundDisplayConversion() {
        // 70 kg = 154.32358... lb → one-decimal display "154.3 lb".
        assertEquals("154.3 lb", formatWeight(70.0, WeightUnit.LB))
        // Whole values drop the ".0".
        assertEquals("100 kg", formatWeight(100.0, WeightUnit.KG))
        assertEquals("72.5 kg", formatWeight(72.5, WeightUnit.KG))
    }

    @Test
    fun poundInputConvertsToCanonicalKilogramsBeforePersistence() {
        // 155 lb entered in pounds persists as ≈ 70.3067 kg — full precision, unrounded (§5.1).
        val kg = canonicalWeightValue(155.0, WeightUnit.LB)
        assertTrue(kg in 70.306..70.308)
        assertEquals(155.0 / POUNDS_PER_KILOGRAM, kg, 1e-12)
    }

    @Test
    fun roundTripStaysWithinTheDisplayPrecision() {
        // kg → lb display → back to kg: within half a display hundredth of a pound.
        val storedKg = 70.3067487279 // exactly what "155 lb" persists as
        val displayed = formatWeightInputValue(storedKg, WeightUnit.LB)
        assertEquals("155", displayed)
        val backToKg = canonicalWeightValue(displayed.toDouble(), WeightUnit.LB)
        assertTrue(Math.abs(backToKg - storedKg) < 0.005 / POUNDS_PER_KILOGRAM + 1e-9)
        // And the kg-side display of the same value round-trips identically.
        assertEquals("70.31", formatWeightInputValue(storedKg, WeightUnit.KG))
    }

    @Test
    fun displayRoundingNeverTouchesTheStoredValue() {
        val stored = 1.0 / 3 // 0.333... kg
        assertEquals("0.3 kg", formatWeight(stored, WeightUnit.KG))
        // lb display of the same stored value: 0.333... kg = 0.734... lb → "0.7 lb".
        assertEquals("0.7 lb", formatWeight(stored, WeightUnit.LB))
        assertEquals(1.0 / 3, stored, 0.0) // the double is untouched by formatting
    }

    @Test
    fun inputFormattingUsesTwoDecimalsAndNoUnitSuffix() {
        // Input fields never carry a unit suffix (policy unchanged from Task 5).
        assertEquals("70", formatWeightInputValue(70.0, WeightUnit.KG))
        assertEquals("72.5", formatWeightInputValue(72.5, WeightUnit.KG))
        assertEquals("0.33", formatWeightInputValue(1.0 / 3, WeightUnit.KG))
        // 70 kg in pounds at two-decimal input precision: 154.32.
        assertEquals("154.32", formatWeightInputValue(70.0, WeightUnit.LB))
    }

    @Test
    fun deltasRenderSignedInBothUnits() {
        assertEquals("+0.4 kg", formatWeightDelta(0.4, WeightUnit.KG))
        assertEquals("-0.3 kg", formatWeightDelta(-0.3, WeightUnit.KG))
        assertEquals("+0.0 kg", formatWeightDelta(0.0, WeightUnit.KG))
        // +1 kg = +2.2046... lb → "+2.2 lb".
        assertEquals("+2.2 lb", formatWeightDelta(1.0, WeightUnit.LB))
    }

    @Test
    fun aMissingOrCorruptStoredUnitDefaultsToKilograms() {
        // An existing installation with NO stored unit key keeps kilograms (Task 5 behavior).
        assertEquals(WeightUnit.KG, weightUnitOrDefault(null))
        assertEquals(WeightUnit.LB, weightUnitOrDefault("LB"))
        assertEquals(WeightUnit.KG, weightUnitOrDefault("KG"))
        assertEquals(WeightUnit.KG, weightUnitOrDefault("nonsense"))
        assertEquals(WeightUnit.KG, weightUnitOrDefault(""))
    }

    @Test
    fun unitLabels() {
        assertEquals("kg", weightUnitLabel(WeightUnit.KG))
        assertEquals("lb", weightUnitLabel(WeightUnit.LB))
    }

    @Test
    fun copyPreviousWeightLabelCarriesTheUnitExactlyOnce() {
        // Whole kilograms: no trailing ".0".
        assertEquals("Copy 40 kg", copyPreviousWeightLabel(40.0, WeightUnit.KG))
        // 40 kg in pounds: 88.18... → one decimal.
        assertEquals("Copy 88.2 lb", copyPreviousWeightLabel(40.0, WeightUnit.LB))
        // Fractional values keep one decimal in both units.
        assertEquals("Copy 62.5 kg", copyPreviousWeightLabel(62.5, WeightUnit.KG))
        assertEquals("Copy 137.8 lb", copyPreviousWeightLabel(62.5, WeightUnit.LB))
        // The unit token must never appear twice (the old "= 40 lb lb" bug).
        for (kg in listOf(0.0, 40.0, 62.5, 100.25)) {
            for (unit in WeightUnit.entries) {
                val label = copyPreviousWeightLabel(kg, unit)
                val unitToken = weightUnitLabel(unit)
                assertEquals(
                    1, Regex("\\b${unitToken}\\b").findAll(label).count(),
                )
            }
        }
    }

    @Test
    fun copyPreviousWeightDescriptionCarriesTheUnitExactlyOnce() {
        assertEquals(
            "Copy previous set's weight, 40 kg",
            copyPreviousWeightDescription(40.0, WeightUnit.KG),
        )
        assertEquals(
            "Copy previous set's weight, 88.2 lb",
            copyPreviousWeightDescription(40.0, WeightUnit.LB),
        )
        val description = copyPreviousWeightDescription(62.5, WeightUnit.LB)
        assertEquals(1, Regex("\\blb\\b").findAll(description).count())
        assertTrue(description.startsWith("Copy previous set's weight"))
    }
}
