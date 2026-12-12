package com.liftlog.app.ui.components.charts

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Fits the chart's y axis to the plotted data instead of anchoring it at 0: values
 * 100/105/110 kg produce an axis around 95–115 kg, not 0–110 kg.
 *
 * Rules (pure, JVM-tested):
 * - empty input → null (the caller keeps its existing empty state);
 * - a single value (or all-equal values) → a small symmetric band of about ±5% of the
 *   value with at least ±1 unit — never a zero-height range;
 * - otherwise pad the span by 12.5% on each side and round the bounds OUTWARD to "nice"
 *   tick values (steps of {1, 2, 2.5, 5, 10} × 10^k) so axis labels stay clean;
 * - 0 is never forced into the range: for non-negative data the lower bound is clamped
 *   to ≥ 0 and stays below the minimum unless the data itself reaches 0.
 */
fun chartYBounds(values: List<Double>): Pair<Double, Double>? {
    val axis = chartYAxis(values) ?: return null
    return axis.min to axis.max
}

/**
 * The y-axis fit PLUS the "nice" tick step the bounds were rounded to — the axis tick placer
 * consumes the step directly instead of recomputing (or guessing) it, so ticks align with the
 * bounds and the label step stays clean.
 */
fun chartYAxis(values: List<Double>): ChartYAxis? {
    if (values.isEmpty()) return null
    val min = values.min()
    val max = values.max()
    if (min == max) {
        val half = maxOf(abs(min) * 0.05, 1.0)
        // A symmetric band around one value: one step per half makes the bounds land on ticks
        // (min, middle, max).
        return ChartYAxis(min - half, min + half, half)
    }
    val span = max - min
    val pad = span * 0.125
    val lowerTarget = min - pad
    val upperTarget = max + pad
    val step = niceStep((upperTarget - lowerTarget) / 4.0)
    var lower = floor(lowerTarget / step + TICK_EPSILON) * step
    val upper = ceil(upperTarget / step - TICK_EPSILON) * step
    // Never drag the axis below zero for non-negative data (weights/bodyweight never are).
    if (min >= 0.0 && lower < 0.0) lower = 0.0
    return ChartYAxis(lower, upper, step)
}

/** The fitted y-axis range with its "nice" tick step. */
data class ChartYAxis(
    val min: Double,
    val max: Double,
    val step: Double,
)

/**
 * Tick values from [axis]: every multiple of [ChartYAxis.step] starting at the lower bound,
 * through the upper bound (the bounds are step multiples by construction, so the last tick is
 * the upper bound). Bounded count as a safety net against pathological inputs.
 */
fun chartTickValues(axis: ChartYAxis): List<Double> {
    require(axis.step > 0.0)
    val count = ((axis.max - axis.min) / axis.step).toInt()
    if (count < 0 || count > MAX_TICKS) return listOf(axis.min)
    return (0..count).map { i -> axis.min + i * axis.step }
}

private const val MAX_TICKS = 50

/**
 * Short, numeric tick label: the value with at most 4 decimals and no trailing zeros
 * ("100", "102.5"). The unit is stated once per chart (the range-summary line), never
 * repeated on every tick.
 */
fun formatChartTickLabel(value: Double): String =
    BigDecimal(value)
        .setScale(4, RoundingMode.HALF_UP)
        .stripTrailingZeros()
        .toPlainString()

private const val TICK_EPSILON = 1e-9

/** Nice "nice" tick steps: {1, 2, 2.5, 5, 10} × 10^k covers 1, 2, 2.5, 5, 10, 20, 25, 50, … */
private val NICE_FRACTIONS = listOf(1.0, 2.0, 2.5, 5.0, 10.0)

private fun niceStep(rawStep: Double): Double {
    if (rawStep <= 0.0) return 1.0
    val magnitude = 10.0.pow(floor(log10(rawStep)))
    val fraction = rawStep / magnitude
    val nice = NICE_FRACTIONS.firstOrNull { fraction <= it + TICK_EPSILON } ?: 10.0
    return nice * magnitude
}