package com.liftlog.app.ui.components.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisGuidelineComponent
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisTickComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianLayerRangeProvider
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.CartesianMarkerController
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
import com.liftlog.app.domain.analytics.ChartDateRange
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import java.util.TimeZone
import kotlinx.coroutines.launch

/**
 * Thin adapter layer over the Vico chart library: the domain analytics models never see Vico
 * types, and screens never call Vico APIs directly. Charts are styled exclusively from LiftLog
 * theme tokens supplied by the callers.
 *
 * Chart model (verified against the Vico 3.4.0 API):
 * - The Y axis is fitted to the plotted data via [chartYBounds] and a fixed
 *   [CartesianLayerRangeProvider] — it is never anchored at 0, and it re-fits to the points
 *   inside the currently visible x window (so legend toggles and scrolling both re-fit).
 * - Every logged point is drawn with a filled circle marker in the series color
 *   ([LineCartesianLayer.PointProvider]); a one-point series stays visible.
 * - Tapping the chart shows the library marker whose label text is resolved through [tooltipFor]
 *   and is ALSO mirrored to [onSelection] so a Compose text card can present the same
 *   information: the chart is canvas-drawn, so the mirrored text element is what makes point
 *   inspection available to screen readers and to UI tests.
 * - History scrolling: the caller passes ALL points for the range. When the range chip is not
 *   ALL, the chart shows one window of that calendar length ([ChartWindowMath]) with the newest
 *   data at the right edge; a horizontal drag or the ◀ ▶ buttons move the window and the Y axis
 *   re-fits to the points inside it. Horizontal drags belong to the chart; vertical drags pass
 *   through to the surrounding screen scroller.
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

/** Minimum drawn height of the chart area (the summary line sits below it). */
private val ChartAreaMinHeight = 220.dp

/** Marker radius for logged data points (~6 dp diameter dots). */
private val PointMarkerSize = 6.dp

/** Small tick marks on the start axis. */
private val AxisTickLength = 4.dp

/**
 * Multi-series line chart with a data-fitted y axis, point markers, tap markers, and a
 * scrollable history window. [series] carries ALL points (the chart windows them itself
 * according to [dateRange]); an empty series list renders nothing — callers show their own
 * honest empty state instead. [dateRange] is the selected range chip; selecting a different
 * chip (or new data arriving) resets the window to the newest data.
 */
@Composable
fun LiftLogLineChart(
    series: List<LiftLogChartSeries>,
    dateRange: ChartDateRange,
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
    val timeZone = remember { TimeZone.getDefault() }
    // The producer must be STABLE for the chart host's lifetime — Vico refuses a new producer
    // after registration ("Run data updates via runTransaction"). Data changes re-run the
    // transaction below instead of replacing the producer.
    val modelProducer = remember { CartesianChartModelProducer() }
    val scope = rememberCoroutineScope()

    // Data bounds over every point of every series (the window clamps into these).
    val allX = series.flatMap { line -> line.points.map { it.x } }
    val dataStartX = allX.minOrNull()?.toLong()
    val dataEndX = allX.maxOrNull()?.toLong()

    // Window anchor: null = pinned to the newest data. Resetting the state whenever the series
    // or the selected range changes keeps "newest data at the right edge" true for both.
    var windowEnd by remember(series, dateRange) { mutableStateOf<Long?>(null) }
    val window = if (dataStartX != null && dataEndX != null) {
        ChartWindowMath.computeWindow(dateRange, windowEnd, dataStartX, dataEndX, timeZone)
    } else {
        null
    }
    val isWindowed = window != null && dateRange != ChartDateRange.ALL

    // The points inside the visible window drive BOTH the drawn model and the y-axis fit —
    // so scrolling (and legend toggles, which change the series list) re-fits the axis.
    val windowedSeries = if (window == null) {
        series
    } else {
        series.map { line ->
            line.copy(points = line.points.filter { it.x in window.startMillis.toDouble()..window.endMillis.toDouble() })
        }
    }
    val yBounds = chartYBounds(windowedSeries.flatMap { line -> line.points.map { it.y } })
    // The tick step comes from the SAME pure fit as the bounds (never recomputed here): a
    // fixed-step placer puts a label/tick/guideline at every step between the bounds, which
    // the bounds are exact multiples of by construction.
    val yAxis = chartYAxis(windowedSeries.flatMap { line -> line.points.map { it.y } })

    LaunchedEffect(windowedSeries, modelProducer) {
        modelProducer.runTransaction {
            lineModel {
                windowedSeries.filter { line -> line.points.isNotEmpty() }.forEach { line ->
                    series(
                        line.points.map { it.x },
                        line.points.map { it.y },
                        line.key,
                    )
                }
            }
        }
    }

    // The Y axis is fitted to the window's data via a FIXED range provider. The X range is
    // deliberately left INTRINSIC: the model only contains the points inside the visible
    // window, so the x axis fits the window content by itself. Pinning the x range explicitly
    // is a trap with epoch-millis values — Vico derives the x-axis label step from the GCD of
    // the data deltas and the offset to the pinned minX, which collapses to a hair-thin step
    // for arbitrary timestamps and makes the axis label placer iterate billions of labels.
    val rangeProvider = remember(yBounds) {
        CartesianLayerRangeProvider.fixed(
            minY = yBounds?.first,
            maxY = yBounds?.second,
        )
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

    // Axis components are styled EXCLUSIVELY from theme tokens: the library defaults are not
    // theme-aware (labels drawn in a fixed dark color vanish in dark appearance) and the
    // default item placer guesses a step from the axis magnitude instead of the fit's nice
    // step — which collapsed the whole axis to a single label for narrow, high-magnitude
    // ranges. Tick labels are short numerics; the unit is stated once in the summary line.
    val axisLabelComponent = rememberTextComponent(
        style = TextStyle(
            color = colors.textSecondary,
            fontSize = 12.sp,
        ),
    )
    val axisTickComponent = rememberAxisTickComponent(fill = Fill(colors.divider))
    val axisGuidelineComponent = rememberAxisGuidelineComponent(fill = Fill(colors.divider))

    val chart = rememberCartesianChart(
        rememberLineCartesianLayer(
            lineProvider = LineCartesianLayer.LineProvider.series(
                windowedSeries.map { line ->
                    LineCartesianLayer.rememberLine(
                        fill = LineCartesianLayer.LineFill.single(Fill(line.color)),
                        pointProvider = remember(line.color) {
                            // A visible dot at every logged point (single-point series included).
                            LineCartesianLayer.PointProvider.single(
                                LineCartesianLayer.Point(
                                    component = ShapeComponent(
                                        fill = Fill(line.color),
                                        shape = CircleShape,
                                    ),
                                    size = PointMarkerSize,
                                ),
                            )
                        },
                    )
                },
            ),
            rangeProvider = rangeProvider,
        ),
        startAxis = VerticalAxis.rememberStart(
            valueFormatter = CartesianValueFormatter { _, value, _ ->
                formatChartTickLabel(value)
            },
            label = axisLabelComponent,
            tick = axisTickComponent,
            tickLength = AxisTickLength,
            guideline = axisGuidelineComponent,
            itemPlacer = if (yAxis != null) {
                VerticalAxis.ItemPlacer.step(step = { yAxis.step })
            } else {
                VerticalAxis.ItemPlacer.step()
            },
        ),
        bottomAxis = HorizontalAxis.rememberBottom(
            valueFormatter = CartesianValueFormatter { _, value, _ -> xAxisLabel(value) },
            label = axisLabelComponent,
        ),
        marker = marker,
        // Toggle-on-tap keeps the marker (and its mirrored text) visible after the finger is
        // lifted — tap-to-inspect is a deliberate, inspectable interaction, not a press-only
        // flash. Tapping the same point again hides it.
        markerController = CartesianMarkerController.rememberToggleOnTap(),
    )

    // Chart scrolling is disabled (Vico-native scrolling stays off); the history window is
    // driven by our own window state so the y axis can re-fit to the visible window.
    var chartWidthPx by remember { mutableStateOf(0f) }
    val canStepBack = window != null && dataStartX != null &&
        ChartWindowMath.canStepBack(window, dataStartX)
    val canStepForward = window != null && dataEndX != null &&
        ChartWindowMath.canStepForward(window, dataEndX)

    Column(modifier) {
        CartesianChartHost(
            chart = chart,
            modelProducer = modelProducer,
            scrollState = rememberVicoScrollState(scrollEnabled = false),
            chartAreaHeight = ChartAreaMinHeight,
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { chartWidthPx = it.size.width.toFloat() }
                // Horizontal drags move the history window; anything with a vertical intent is
                // left unconsumed so the surrounding screen scroller keeps working. The Vico
                // marker controller does not consume move events while scrolling is disabled,
                // so tap-to-inspect is unaffected.
                .pointerInput(isWindowed, window?.startMillis, window?.endMillis) {
                    val active = window
                    if (!isWindowed || active == null) return@pointerInput
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val width = chartWidthPx
                        if (width > 0f) {
                            val millisPerPixel = active.spanMillis.toDouble() / width
                            windowEnd =
                                ((windowEnd ?: active.endMillis) - dragAmount * millisPerPixel)
                                    .toLong()
                        }
                    }
                }
                .testTag("liftlog_chart"),
        )
        val summaryText = buildString {
            if (window != null) {
                append(xAxisLabel(window.startMillis.toDouble()))
                append(" – ")
                append(xAxisLabel(window.endMillis.toDouble()))
                append(" · ")
            }
            if (yBounds != null) {
                append(yAxisLabel(yBounds.first))
                append(" – ")
                append(yAxisLabel(yBounds.second))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = LiftLogSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
        ) {
            Text(
                text = summaryText,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chart_range_summary"),
            )
            if (isWindowed) {
                IconButton(
                    onClick = { windowEnd = window?.startMillis },
                    enabled = canStepBack,
                    modifier = Modifier
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("chart_window_back"),
                ) {
                    Text("◀")
                }
                IconButton(
                    onClick = {
                        if (window != null && dataEndX != null) {
                            // Same snap rule as the step math: the last step re-lands on the
                            // newest data exactly.
                            val stepped = window.endMillis + window.spanMillis
                            windowEnd =
                                if (dataEndX - stepped < window.spanMillis) dataEndX else stepped
                        }
                    },
                    enabled = canStepForward,
                    modifier = Modifier
                        .heightIn(min = LiftLogSpacing.touchTargetMin)
                        .testTag("chart_window_forward"),
                ) {
                    Text("▶")
                }
            }
        }
    }
}

/**
 * Always-visible text legend (series identity is never color-only). Tapping a chip
 * toggles that series' visibility — implemented by the caller filtering the series list, so
 * no fragile custom chart behavior is involved (Vico has no built-in legend toggle). The
 * chart re-fits its y axis to the remaining visible series.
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