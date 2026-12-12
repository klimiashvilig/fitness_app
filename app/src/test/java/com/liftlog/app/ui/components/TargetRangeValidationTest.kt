package com.liftlog.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The shared target-range validators behind the slot sheet and the setup sheet. */
class TargetRangeValidationTest {

    @Test
    fun setCountRules() {
        assertEquals("Enter a set count", validateSetCountText(""))
        assertEquals("Enter a set count", validateSetCountText("   "))
        assertEquals("Numbers only", validateSetCountText("abc"))
        assertEquals("At least 1 set", validateSetCountText("0"))
        assertNull(validateSetCountText("1"))
        assertNull(validateSetCountText("10"))
    }

    @Test
    fun repRangeAllOrNothing() {
        assertNull(validateRepRangeText("", ""))
        assertEquals("Enter both bounds or leave both empty", validateRepRangeText("5", ""))
        assertEquals("Enter both bounds or leave both empty", validateRepRangeText("", "8"))
        assertEquals("Numbers only", validateRepRangeText("5", "x"))
        assertEquals("Reps must be 0 or more", validateRepRangeText("-1", "8"))
        assertEquals("Minimum must not exceed maximum", validateRepRangeText("9", "8"))
        assertNull(validateRepRangeText("8", "8"))
        assertNull(validateRepRangeText("0", "100"))
    }

    @Test
    fun durationRangeRules() {
        assertNull(validateDurationRangeText("", ""))
        assertEquals("Enter both bounds or leave both empty", validateDurationRangeText("30", ""))
        assertEquals("Whole seconds only", validateDurationRangeText("30", "x"))
        assertEquals(
            "Duration must be within 1..86400 seconds",
            validateDurationRangeText("0", "60"),
        )
        assertEquals(
            "Duration must be within 1..86400 seconds",
            validateDurationRangeText("30", "86401"),
        )
        assertEquals("Minimum must not exceed maximum", validateDurationRangeText("90", "60"))
        assertNull(validateDurationRangeText("60", "60"))
        assertNull(validateDurationRangeText("1", "86400"))
    }
}