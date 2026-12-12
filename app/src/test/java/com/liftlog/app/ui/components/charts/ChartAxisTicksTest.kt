package com.liftlog.app.ui.components.charts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The y-axis tick machinery: the step exposed from the pure fit, the tick values generated
 * from it (bounds land on ticks), and the short numeric tick labels.
 */
class ChartAxisTicksTest {

    @Test
    fun chartYBoundsStaysConsistentWithChartYAxis() {
        val values = listOf(100.0, 105.0, 110.0)
        val axis = chartYAxis(values)!!
        val bounds = chartYBounds(values)!!
        assertEquals(bounds.first, axis.min, 1e-9)
        assertEquals(bounds.second, axis.max, 1e-9)
        assertNull(chartYAxis(emptyList()))
    }

    @Test
    fun stepOneForTypicalWeightSpread() {
        // 80–83 kg data: bounds 80–85... verify the exposed step and tick alignment.
        val axis = chartYAxis(listOf(80.65, 81.0, 81.7, 82.1, 82.4))!!
        val ticks = chartTickValues(axis)
        assertEquals(axis.min, ticks.first(), 1e-9)
        assertEquals(axis.max, ticks.last(), 1e-9)
        assertTrue(ticks.size in 3..8)
        ticks.forEachIndexed { i, tick ->
            if (i > 0) assertEquals(axis.step, tick - ticks[i - 1], 1e-9)
        }
    }

    @Test
    fun halfStepTicks() {
        val axis = chartYAxis(listOf(1.0, 2.2))!!
        assertEquals(0.5, axis.step, 1e-9)
        val ticks = chartTickValues(axis)
        assertEquals(0.5, ticks.first(), 1e-9)
        assertEquals(2.5, ticks.last(), 1e-9)
        assertTrue(ticks.any { it == 1.5 })
    }

    @Test
    fun twoPointFiveStepTicks() {
        val axis = chartYAxis(listOf(100.0, 108.0))!!
        assertEquals(2.5, axis.step, 1e-9)
        val ticks = chartTickValues(axis)
        assertEquals(97.5, ticks.first(), 1e-9)
        assertEquals(110.0, ticks.last(), 1e-9)
        assertTrue(ticks.size in 4..6)
    }

    @Test
    fun fiveAndTenSteps() {
        val five = chartYAxis(listOf(100.0, 105.0, 110.0))!!
        assertEquals(5.0, five.step, 1e-9)
        val ten = chartYAxis(listOf(100.0, 120.0))!!
        assertEquals(10.0, ten.step, 1e-9)
        val ticks = chartTickValues(ten)
        assertEquals(90.0, ticks.first(), 1e-9)
        assertEquals(130.0, ticks.last(), 1e-9)
    }

    @Test
    fun valuesBelowOneGetReadableTicks() {
        val axis = chartYAxis(listOf(0.2, 0.6))!!
        val ticks = chartTickValues(axis)
        assertTrue(ticks.all { it < 1.0 })
        assertEquals(axis.min, ticks.first(), 1e-9)
        assertEquals(axis.max, ticks.last(), 1e-9)
    }

    @Test
    fun largeValuesKeepACleanStep() {
        val axis = chartYAxis(listOf(1000.0, 2000.0))!!
        val ticks = chartTickValues(axis)
        assertEquals(500.0, axis.step, 1e-9)
        assertEquals(500.0, ticks.first(), 1e-9)
        assertEquals(2500.0, ticks.last(), 1e-9)
        assertEquals(5, ticks.size)
    }

    @Test
    fun singleValueAxisLandsBoundsOnTicks() {
        // One logged value: a symmetric band with one step per half — 3 ticks, bounds included.
        val axis = chartYAxis(listOf(100.0))!!
        val ticks = chartTickValues(axis)
        assertEquals(3, ticks.size)
        assertEquals(95.0, ticks.first(), 1e-9)
        assertEquals(100.0, ticks[1], 1e-9)
        assertEquals(105.0, ticks.last(), 1e-9)
    }

    @Test
    fun tickCountIsCappedForPathologicalInputs() {
        val axis = ChartYAxis(0.0, 1e9, 1.0)
        assertEquals(1, chartTickValues(axis).size)
    }

    @Test
    fun tickLabelsAreShortNumerics() {
        assertEquals("100", formatChartTickLabel(100.0))
        assertEquals("102.5", formatChartTickLabel(102.5))
        assertEquals("0.5", formatChartTickLabel(0.5))
        assertEquals("0.75", formatChartTickLabel(0.75))
        assertEquals("1200", formatChartTickLabel(1200.0))
        assertEquals("97.5", formatChartTickLabel(97.50000000000001))
        assertEquals("-2.5", formatChartTickLabel(-2.5))
    }
}