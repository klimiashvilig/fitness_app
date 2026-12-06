package com.liftlog.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/**
 * Task 1 placeholder: overview layout per plan §5.1 with believable, clearly-labeled demo
 * content. Real data (last workout, bodyweight, records, weekly summary) arrives in
 * Tasks 4–6; workout start arrives in Task 4.
 */
@Composable
fun HomeScreen() {
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val demoAction: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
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
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs)) {
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "Your training overview will live here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }
            }

            item {
                Button(
                    // Workout execution exists since Task 4 and is launched from the Train tab
                    // (plan §5.2). This badged placeholder screen keeps its own demo action until
                    // the real Home overview lands with the later Home/analytics work.
                    onClick = { demoAction("Start workouts from the Train tab — this overview arrives later.") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(LiftLogSpacing.touchTargetMin),
                ) {
                    Text("Start workout")
                }
            }

            item {
                SectionCard(title = "Last workout", demo = true) {
                    DemoLine(primary = "Push Day", secondary = "5 exercises · 18 sets · 42 min")
                    DemoLine(primary = "Yesterday · 18:05", secondary = "Completed")
                }
            }

            item {
                SectionCard(title = "Bodyweight", demo = true) {
                    DemoLine(primary = "82.4 kg", secondary = "Measured Dec 1 · −0.3 kg vs previous")
                    DemoLine(primary = "Trend preview", secondary = "Date-based chart arrives in Task 6")
                }
            }

            item {
                SectionCard(title = "This week", demo = true) {
                    DemoLine(primary = "3 sessions logged", secondary = "Mon · Wed · Fri (demo)")
                    DemoLine(primary = "Weekly activity summary", secondary = "Real summary arrives in Task 5")
                }
            }

            item {
                SectionCard(title = "Recent records", demo = true) {
                    DemoLine(primary = "Bench Press — 100 kg × 5", secondary = "Target range 4–6 (demo)")
                    DemoLine(primary = "Squat — 140 kg × 3", secondary = "Target range 3–5 (demo)")
                }
            }
        }
    }
}

@Composable
private fun DemoLine(primary: String, secondary: String) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = primary,
                style = MaterialTheme.typography.bodyLarge.tabular(),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = secondary,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}