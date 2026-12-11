package com.liftlog.app.ui.workout

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The reps dropdown's option list: the full 0..100 range, never hiding a stored value that
 * lies outside the range, and no duplicates.
 */
class RepsOptionsTest {

    @Test
    fun optionsAreZeroToHundredAscendingWhenNoCurrent() {
        val options = repsOptions(null)
        assertEquals((0..100).toList(), options)
    }

    @Test
    fun inRangeCurrentAddsNothingAndKeepsOrder() {
        assertEquals(repsOptions(null), repsOptions(0))
        assertEquals(repsOptions(null), repsOptions(8))
        assertEquals(repsOptions(null), repsOptions(100))
    }

    @Test
    fun storedValueAboveRangeIsAlwaysOffered() {
        val options = repsOptions(120)
        assertEquals(120, options.last())
        assertEquals(102, options.size)
        // Ascending order is kept — the stored value is appended, never duplicates a range entry.
        assertEquals(options.sorted(), options)
        assertEquals(options.size, options.toSet().size)
    }

    @Test
    fun storedValueBelowRangeIsAlwaysOffered() {
        val options = repsOptions(-3)
        // The stored value is appended (outside the ascending 0..100 block) — no duplicates.
        assertEquals(-3, options.last())
        assertEquals(102, options.size)
        assertEquals(options.size, options.toSet().size)
    }
}