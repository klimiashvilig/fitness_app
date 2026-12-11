package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Input-parsing and display rules: a partially typed or malformed value must never replace the
 * last valid stored value, and durations/weights render legibly.
 */
class NumericInputTest {

    @Test
    fun weightParsesValidEmptyAndInvalidDistinctly() {
        assertEquals(WeightParse.Valid(70.0), parseWeightText("70"))
        assertEquals(WeightParse.Valid(72.5), parseWeightText(" 72.5 "))
        assertEquals(WeightParse.Valid(0.0), parseWeightText("0"))
        // Cleared on purpose -> the stored weight becomes null.
        assertEquals(WeightParse.Empty, parseWeightText(""))
        assertEquals(WeightParse.Empty, parseWeightText("   "))
        // Half-typed / malformed -> never persisted.
        assertTrue(parseWeightText("7-") is WeightParse.Invalid)
        assertTrue(parseWeightText("abc") is WeightParse.Invalid)
        assertTrue(parseWeightText("-5") is WeightParse.Invalid)
    }

    @Test
    fun intParsesWholeNumbersOnly() {
        assertEquals(IntParse.Valid(8), parseIntText("8", "Reps"))
        assertEquals(IntParse.Valid(0), parseIntText("0", "Reps"))
        assertEquals(IntParse.Empty, parseIntText("", "Reps"))
        assertTrue(parseIntText("8.5", "Reps") is IntParse.Invalid)
        assertTrue(parseIntText("-1", "Reps") is IntParse.Invalid)
    }

    @Test
    fun durationRendersFromStoredTimestampsOnly() {
        assertEquals("—", formatDuration(null))
        assertEquals("45 s", formatDuration(45_000))
        assertEquals("42 min", formatDuration(42 * 60_000))
        assertEquals("1 h 05 min", formatDuration(3_900_000))
        // A negative duration (invalid timestamps) must never be displayed.
        assertEquals("—", formatDuration(-1_000))
    }

    @Test
    fun weightInputTextDropsTrailingZeroesWithoutRoundingStoredValues() {
        assertEquals("", formatWeightForInput(null))
        assertEquals("70", formatWeightForInput(70.0))
        assertEquals("72.5", formatWeightForInput(72.5))
        // Display rounding only: 1/3 kg renders as 0.33 and the stored double is untouched.
        assertEquals("0.33", formatWeightForInput(1.0 / 3))
    }

    // ---- kg/lb display-unit entry ----

    @Test
    fun poundEntryParsesInDisplayUnitsAndMessagesCarryTheUnit() {
        // The parse result is the DISPLAY value; persistence converts with canonicalWeightValue.
        assertEquals(WeightParse.Valid(155.0), parseWeightText("155", WeightUnit.LB))
        val invalid = parseWeightText("abc", WeightUnit.LB)
        assertTrue(invalid is WeightParse.Invalid)
        assertTrue((invalid as WeightParse.Invalid).message.contains("155"))
        val negative = parseWeightText("-1", WeightUnit.LB)
        assertTrue((negative as WeightParse.Invalid).message.contains("lb"))
        // Kilograms keep the pre-Task-6 messages/behaviour.
        assertEquals(WeightParse.Valid(70.0), parseWeightText("70", WeightUnit.KG))
        assertTrue(
            (parseWeightText("-1", WeightUnit.KG) as WeightParse.Invalid).message.contains("kg"),
        )
    }

    @Test
    fun poundDisplayOfStoredKilogramsUsesTheSharedTwoDecimalPolicy() {
        // 70 kg = 154.32358... lb → "154.32" at the established input precision.
        assertEquals("154.32", formatWeightForInput(70.0, WeightUnit.LB))
    }
}