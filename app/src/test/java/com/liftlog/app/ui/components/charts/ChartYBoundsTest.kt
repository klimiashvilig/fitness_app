package com.liftlog.app.ui.components.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow

/**
 * JVM coverage for the chart y-axis fit: never anchored at 0, symmetric band for
 * single/equal values, padded + outward-rounded "nice" bounds for real spreads, and the
 * non-negative clamping rule.
 */
class ChartYBoundsTest {

    @Test
    fun emptyInputYieldsNull() {
        assertNull(chartYBounds(emptyList()))
    }

    @Test
    fun singleValueGetsASmallSymmetricBand() {
        // ±5% of the value.
        val bounds = chartYBounds(listOf(100.0))
        assertNotNull(bounds)
        assertEquals(95.0, bounds!!.first, 1e-9)
        assertEquals(105.0, bounds.second, 1e-9)
    }

    @Test
    fun singleSmallValueGetsAtLeastOneUnit() {
        val bounds = chartYBounds(listOf(3.0))
        assertNotNull(bounds)
        assertEquals(2.0, bounds!!.first, 1e-9) // ±1 unit minimum, not ±0.15
        assertEquals(4.0, bounds.second, 1e-9)
        assertTrue(bounds.second > bounds.first) // never a zero-height range
    }

    @Test
    fun allEqualValuesGetASymmetricBand() {
        val bounds = chartYBounds(listOf(80.0, 80.0, 80.0))
        assertNotNull(bounds)
        assertEquals(76.0, bounds!!.first, 1e-9)
        assertEquals(84.0, bounds.second, 1e-9)
    }

    @Test
    fun tightWeightClusterFitsAroundTheDataWithoutZero() {
        // The owner's example: 100/105/110 must NOT produce a 0–110 axis.
        val bounds = chartYBounds(listOf(100.0, 105.0, 110.0))
        assertNotNull(bounds)
        assertTrue("lower bound must sit near the data, got ${bounds!!.first}",
            bounds.first >= 95.0 && bounds.first <= 100.0)
        assertTrue("upper bound must sit near the data, got ${bounds.second}",
            bounds.second >= 110.0 && bounds.second <= 115.0)
        assertTrue("0 must never be forced into the range", bounds.first > 0.0)
    }

    @Test
    fun boundsAreNiceTickValues() {
        val bounds = chartYBounds(listOf(100.0, 105.0, 110.0))
        assertNotNull(bounds)
        // Both bounds must be exact multiples of ONE nice step ({1, 2, 2.5, 5, 10} × 10^k)
        // so axis labels land on clean values.
        val candidates = (-3..3).flatMap { k ->
            listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * 10.0.pow(k) }
        }
        val isNiceMultiple = candidates.any { step ->
            abs(bounds!!.first / step - Math.round(bounds.first / step)) < 1e-6 &&
                abs(bounds.second / step - Math.round(bounds.second / step)) < 1e-6
        }
        assertTrue("bounds ${bounds!!.first}/${bounds.second} are not nice tick multiples", isNiceMultiple)
    }

    @Test
    fun boundsNeverClipTheData() {
        val values = listOf(12.5, 30.0, 47.25, 61.0)
        val bounds = chartYBounds(values)
        assertNotNull(bounds)
        assertTrue(bounds!!.first <= values.min())
        assertTrue(bounds.second >= values.max())
    }

    @Test
    fun nonNegativeDataNeverGetsANegativeLowerBound() {
        // A spread that starts close to 0 must not pad below zero.
        val bounds = chartYBounds(listOf(0.5, 2.0, 4.0))
        assertNotNull(bounds)
        assertTrue("lower bound must be >= 0, got ${bounds!!.first}", bounds.first >= 0.0)
        assertTrue(bounds.second >= 4.0)
    }

    @Test
    fun wideSpreadPadsBothSides() {
        val bounds = chartYBounds(listOf(20.0, 50.0, 80.0))
        assertNotNull(bounds)
        assertTrue(bounds!!.first < 20.0) // padded below the minimum
        assertTrue(bounds.second > 80.0) // padded above the maximum
    }
}