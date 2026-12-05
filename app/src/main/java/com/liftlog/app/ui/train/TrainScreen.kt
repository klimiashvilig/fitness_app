package com.liftlog.app.ui.train

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/**
 * Task 1 placeholder: workout-start flows and routine management layout per plan §5.2.
 * Demo routines use the plan §6.3 "Push Day" example. Routines/CRUD arrive in Task 3;
 * active workout and set logging in Task 4.
 */
@Composable
fun TrainScreen() {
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
                Text(
                    text = "Train",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                    Button(
                        onClick = { demoAction("Active workout arrives in Task 4 (project plan §7).") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(LiftLogSpacing.touchTargetMin),
                    ) {
                        Text("Start empty workout")
                    }
                    OutlinedButton(
                        onClick = { demoAction("No unfinished workout — resume arrives with Task 4.") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(LiftLogSpacing.touchTargetMin),
                    ) {
                        Text("Continue unfinished workout")
                    }
                    TextButton(
                        onClick = { demoAction("Routine management arrives in Task 3 (project plan §6.3).") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Create or manage routines")
                    }
                }
            }

            item {
                SectionCard(
                    title = "Push Day",
                    demo = true,
                ) {
                    RoutineRow("Bench Press", "3 × 6–8")
                    RoutineRow("Incline Dumbbell Press", "3 × 8–10")
                    RoutineRow("Shoulder Press", "3 × 8–10")
                    RoutineRow("Lateral Raises", "3 × 12–15")
                    RoutineRow("Triceps Pushdown", "3 × 10–12")
                }
            }

            item {
                SectionCard(title = "Pull Day", demo = true) {
                    RoutineRow("Pull-ups", "4 × 5–8")
                    RoutineRow("Lat Pulldown", "3 × 8–10")
                    RoutineRow("Seated Row", "3 × 8–12")
                    RoutineRow("Barbell Curl", "3 × 10–12")
                }
            }
        }
    }
}

@Composable
private fun RoutineRow(exercise: String, setsAndTarget: String) {
    val colors = LocalLiftLogColors.current
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = exercise,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
        )
        Text(
            text = setsAndTarget,
            style = MaterialTheme.typography.bodyMedium.tabular(),
            color = colors.textSecondary,
        )
    }
}