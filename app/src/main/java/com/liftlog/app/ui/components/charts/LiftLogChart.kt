package com.liftlog.app.ui.components.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.LineCartesianLayerMarkerTarget
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.TextComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import kotlinx.coroutines.launch

/**
 * Thin adapter layer over the Vico chart library (ARCHITECTURE.md §8/§2.2): the domain
 * analytics models never see Vico types, and screens never call Vico APIs directly. Charts
 * are styled exclusively from LiftLog theme tokens supplied by the callers.
 *
 * Interaction model (verified against the Vico 3.4.0 API): tapping the chart shows the
 * library marker whose label text is resolved through [tooltipFor] — the caller maps the
 * tapped point (series key + x/y) back to its aggregated source data. The resolved text is
 * ALSO mirrored to [onSelection] so a Compose text card can present the same information:
 * the chart itself is canvas-drawn, so a mirrored text element is what makes point
 * inspection available to screen readers and to UI tests (plan §3.5: never color-only).
 */

/** One plotted point: [x] is the chart's numeric x-value (e.g. a local-day-start instant). */
data class LiftLogChartPoint(
    val x: Double,
    val y: Double,
)

/**
 * One drawable series. [key] identifies the series to Vico (mapped back in [tooltipFor]) and
 * [label] is its legend text. Series order defines both the draw order and the color
 * assignment, so callers pass series in their stable deterministic order.
 */
data class LiftLogChartSeries(
    val key: Any,
    val label: String,
    val color: Color,
    val points: List<LiftLogChartPoint>,
)

/**
 * Multi-series line chart with labeled axes and tap markers. Empty [series] renders an empty
 * chart — callers show their own honest empty state instead.
 */
@Composable
fun LiftLogLineChart(
    series: List<LiftLogChartSeries>,
    /** Formats an x-value (e.g. millis) into its axis label (e.g. "Mar 3"). */
    xAxisLabel: (Double) -> String,
    /** Formats a y-value (e.g. kilograms) into its axis label (e.g. "85 kg"). */
    yAxisLabel: (Double) -> String,
    /** Resolves the tooltip text for the tapped point, or null to show nothing. */
    tooltipFor: (seriesKey: Any, x: Double, y: Double) -> String?,
    /** Mirrors the tapped point's text into Compose state (accessibility + UI tests). */
    onSelection: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLiftLogColors.current
    // The producer must be STABLE for the chart host's lifetime — Vico refuses a new producer
    // after registration ("Run data updates via runTransaction"). Data changes re-run the
    // transaction below instead of replacing the producer.
    val modelProducer = remember { CartesianChartModelProducer() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(series, modelProducer) {
        modelProducer.runTransaction {
            lineModel {
                series.forEach { line ->
                    series(
                        line.points.map { it.x },
                        line.points.map { it.y },
                        line.key,
                    )
                }
            }
        }
    }

    // Selection mirror: the marker's label text is resolved during the draw pass; forwarding
    // it to Compose state is deferred through the coroutine scope (no state write inside the
    // draw pass) and identical text never re-triggers recomposition.
    val selectionMirror = remember { mutableStateOf<String?>(null) }

    val labelBackground = ShapeComponent(
        fill = Fill(colors.background),
        shape = CircleShape,
        strokeFill = Fill(colors.divider),
        strokeThickness = 1.dp,
    )
    val markerLabel = rememberTextComponent(
        style = TextStyle(
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            fontSize = 12.sp,
        ),
        padding = Insets(8.dp, 4.dp),
        background = labelBackground,
        minWidth = TextComponent.MinWidth.fixed(48.dp),
    )
    val valueFormatter = remember(series, colors) {
        DefaultCartesianMarker.ValueFormatter { _, targets ->
            val target = targets.firstOrNull() as? LineCartesianLayerMarkerTarget
            val entry = target?.points?.firstOrNull()?.entry
            val text = if (entry != null) {
                tooltipFor(entry.seriesKey, entry.x, entry.y)
            } else {
                null
            }
            if (text != null && text != selectionMirror.value) {
                selectionMirror.value = text
                scope.launch { onSelection(text) }
            }
            text ?: ""
        }
    }
    val marker = rememberDefaultCartesianMarker(
        label = markerLabel,
        valueFormatter = valueFormatter,
        guideline = null,
    )

    val chart = rememberCartesianChart(
        rememberLineCartesianLayer(
            lineProvider = LineCartesianLayer.LineProvider.series(
                series.map { line ->
                    LineCartesianLayer.rememberLine(
                        fill = LineCartesianLayer.LineFill.single(Fill(line.color)),
                    )
                },
            ),
        ),
        startAxis = VerticalAxis.rememberStart(
            valueFormatter = CartesianValueFormatter { _, value, _ -> yAxisLabel(value) },
        ),
        bottomAxis = HorizontalAxis.rememberBottom(
            valueFormatter = CartesianValueFormatter { _, value, _ -> xAxisLabel(value) },
        ),
        marker = marker,
    )

    CartesianChartHost(
        chart = chart,
        modelProducer = modelProducer,
        // Chart scrolling is disabled: chart interaction must not interfere with scrolling
        // the surrounding screen (plan §11 / Task 6 requirement); taps still reach the marker.
        scrollState = rememberVicoScrollState(scrollEnabled = false),
        modifier = modifier.testTag("liftlog_chart"),
    )
}

/**
 * Always-visible text legend (plan §3.5: series identity is never color-only). Tapping a chip
 * toggles that series' visibility — implemented by the caller filtering the series list, so
 * no fragile custom chart behavior is involved (Vico has no built-in legend toggle).
 */
@Composable
fun LiftLogChartLegend(
    series: List<LiftLogChartSeries>,
    hiddenKeys: Set<Any>,
    onToggle: (Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = modifier.testTag("chart_legend"),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
    ) {
        series.chunked(2).forEach { rowSeries ->
            Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                rowSeries.forEach { line ->
                    val hidden = line.key in hiddenKeys
                    FilterChip(
                        selected = !hidden,
                        onClick = { onToggle(line.key) },
                        label = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
                            ) {
                                Canvas(Modifier.size(10.dp)) {
                                    drawRect(
                                        color = line.color,
                                        alpha = if (hidden) 0.3f else 1f,
                                    )
                                }
                                Text(
                                    text = line.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (hidden) colors.textSecondary else colors.textPrimary,
                                )
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = LiftLogSpacing.touchTargetMin)
                            .testTag("legend_chip_${line.key}"),
                    )
                }
            }
        }
    }
}
