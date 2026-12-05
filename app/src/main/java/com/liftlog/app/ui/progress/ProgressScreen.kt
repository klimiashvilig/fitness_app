package com.liftlog.app.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/**
 * Task 1 placeholder: Progress layout per plan §5.3 (exercise + bodyweight sections).
 * The canvas below draws a static demo sketch only — the real charts (rep-range series
 * bucketing, tooltips, time filters, aggregation rules) arrive in Task 6 per
 * ARCHITECTURE.md §8. Series identity is always labeled, never color-alone (plan §3.5).
 */
@Composable
fun ProgressScreen() {
    val colors = LocalLiftLogColors.current

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(
                start = LiftLogSpacing.md,
                end = LiftLogSpacing.md,
                top = LiftLogSpacing.md,
                bottom = LiftLogSpacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.md),
        ) {
            item {
                Text(
                    text = "Progress",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }

            item {
                SectionCard(title = "Exercise progression", demo = true) {
                    Text(
                        text = "Bench Press",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                    )
                    DemoSparkline(
                        data = listOf(80f, 82.5f, 85f, 85f, 87.5f, 90f, 92.5f, 95f),
                        color = colors.seriesPalette[0],
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .padding(top = LiftLogSpacing.xs),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = LiftLogSpacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.md),
                    ) {
                        LegendChip("4–6 reps", colors.seriesPalette[0])
                        LegendChip("6–8 reps", colors.seriesPalette[1])
                        LegendChip("Unspecified", colors.textSecondary)
                    }
                    Text(
                        text = "Real charts with per-rep-range series, tooltips and 1M–ALL filters arrive in Task 6.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = LiftLogSpacing.xs),
                    )
                }
            }

            item {
                SectionCard(title = "Bodyweight progression", demo = true) {
                    DemoSparkline(
                        data = listOf(84f, 83.6f, 83.2f, 83f, 82.8f, 82.7f, 82.4f),
                        color = colors.seriesPalette[2],
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .padding(top = LiftLogSpacing.xs),
                    )
                    LegendChip("Bodyweight (kg)", colors.seriesPalette[2])
                    Text(
                        text = "Date-based chart, latest value, deltas and optional 7-day rolling average arrive in Tasks 5–6.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = LiftLogSpacing.xs),
                    )
                }
            }
        }
    }
}

/** Static demo polyline — placeholder geometry only, not backed by any data. */
@Composable
private fun DemoSparkline(data: List<Float>, color: Color, modifier: Modifier = Modifier) {
    val colors = LocalLiftLogColors.current
    Canvas(modifier = modifier) {
        if (data.size < 2) return@Canvas
        val minValue = data.min()
        val maxValue = data.max()
        val range = (maxValue - minValue).coerceAtLeast(1f)
        val stepX = size.width / (data.size - 1)
        val path = Path()
        data.forEachIndexed { index, value ->
            val x = index * stepX
            val y = size.height * 0.9f - ((value - minValue) / range) * size.height * 0.8f
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // Muted baseline grid (one line) — muted chart grid treatment per plan §3.3/§8
        drawLine(
            color = colors.divider,
            start = androidx.compose.ui.geometry.Offset(0f, size.height),
            end = androidx.compose.ui.geometry.Offset(size.width, size.height),
            strokeWidth = 1.dp.toPx(),
        )
        drawPath(path = path, color = color, style = Stroke(width = 2.dp.toPx()))
    }
}

@Composable
private fun LegendChip(label: String, color: Color) {
    val colors = LocalLiftLogColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
        Canvas(Modifier.size(10.dp)) { drawRect(color = color) }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = colors.textSecondary,
        )
    }
}