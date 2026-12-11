package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * convertWeightInputText: the in-field unit selector re-renders TYPED text through the same
 * shared conversion helpers — a parseable number comes back converted, an empty or unparseable
 * buffer comes back verbatim (never silently discarded or reinterpreted).
 */
class WeightInputConvertTest {

    @Test
    fun poundTextConvertsToKilogramsAndBackWithinInputPrecision() {
        // One conversion goes through canonicalWeightValue + formatWeightInputValue. A
        // DOUBLE text round-trip passes through the 2-decimal display precision in between,
        // so it lands within a cent of the original — exactness is guaranteed by the
        // canonical-kilogram pending-edit path, not by re-formatting rounded display text.
        val inKg = convertWeightInputText("135", WeightUnit.LB, WeightUnit.KG)
        assertEquals("61.23", inKg)
        val backInLb = convertWeightInputText(inKg, WeightUnit.KG, WeightUnit.LB)
        assertEquals("134.99", backInLb)
        // 100 lb happens to round-trip cleanly at input precision.
        assertEquals("45.36", convertWeightInputText("100", WeightUnit.LB, WeightUnit.KG))
        assertEquals("100", convertWeightInputText("45.36", WeightUnit.KG, WeightUnit.LB))
    }

    @Test
    fun kilogramTextConvertsToPoundsAtTheTwoDecimalInputPolicy() {
        assertEquals("132.28", convertWeightInputText("60", WeightUnit.KG, WeightUnit.LB))
    }

    @Test
    fun unparseableAndEmptyTextSurviveAUnitSwitchVerbatim() {
        assertEquals("abc", convertWeightInputText("abc", WeightUnit.KG, WeightUnit.LB))
        assertEquals("", convertWeightInputText("", WeightUnit.KG, WeightUnit.LB))
        assertEquals("  ", convertWeightInputText("  ", WeightUnit.LB, WeightUnit.KG))
        assertEquals("7-", convertWeightInputText("7-", WeightUnit.KG, WeightUnit.LB))
    }

    @Test
    fun zeroConvertsAndSameUnitIsIdentity() {
        assertEquals("0", convertWeightInputText("0", WeightUnit.KG, WeightUnit.LB))
        assertEquals("0", convertWeightInputText("0", WeightUnit.LB, WeightUnit.KG))
        assertEquals("60.5", convertWeightInputText("60.5", WeightUnit.KG, WeightUnit.KG))
    }

    @Test
    fun convertedTextMatchesTheCanonicalKilogramValue() {
        // The conversion goes through canonicalWeightValue + formatWeightInputValue exactly.
        val expected = formatWeightInputValue(canonicalWeightValue(180.0, WeightUnit.LB), WeightUnit.KG)
        assertEquals("81.65", expected)
        assertEquals(expected, convertWeightInputText("180", WeightUnit.LB, WeightUnit.KG))
    }
}