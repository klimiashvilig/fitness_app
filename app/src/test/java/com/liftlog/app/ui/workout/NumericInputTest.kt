package com.liftlog.app.ui.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Task 4 input-parsing and display rules (plan §5.4/§7.3): a partially typed or malformed value
 * must never replace the last valid stored value, and durations/weights render legibly.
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
    fun stepperPrefersTheStoredValueAndFallsBackToTheTypedOne() {
        assertEquals(70.0, stepperBase(70.0, "99")!!, 0.0)
        assertEquals(65.5, stepperBase(null, "65.5")!!, 0.0)
        // Neither stored nor parseable -> the caller applies its own zero fallback.
        assertNull(stepperBase(null, "nonsense"))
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
}