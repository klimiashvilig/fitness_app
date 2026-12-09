package com.liftlog.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liftlog.app.BuildConfig
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/**
 * Settings screen (plan §5.5). Task 1 implements the two preference controls that are in
 * scope now — Appearance (System/Light/Dark) and Visual style (Modern/Retro) — persisted
 * via DataStore (ARCHITECTURE.md §4.3). Retro is shown but not selectable until Task 8;
 * Task 3 makes the exercise-library row real; Task 6 makes the weight-units control real
 * (resolves KI-8); remaining rows are marked with the task that delivers them.
 */
@Composable
fun SettingsScreen(
    onOpenExerciseLibrary: () -> Unit,
    viewModel: SettingsViewModel = viewModel(),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.state.collectAsStateWithLifecycle(lifecycleOwner)
    val colors = LocalLiftLogColors.current

    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("settings_list"),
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
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = colors.textPrimary,
                )
            }

            item {
                SectionCard(title = "Appearance") {
                    Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                        AppearanceChoice(
                            label = "System",
                            selected = state.appearance == AppearancePreference.SYSTEM,
                            onClick = { viewModel.setAppearance(AppearancePreference.SYSTEM) },
                        )
                        AppearanceChoice(
                            label = "Light",
                            selected = state.appearance == AppearancePreference.LIGHT,
                            onClick = { viewModel.setAppearance(AppearancePreference.LIGHT) },
                        )
                        AppearanceChoice(
                            label = "Dark",
                            selected = state.appearance == AppearancePreference.DARK,
                            onClick = { viewModel.setAppearance(AppearancePreference.DARK) },
                        )
                    }
                    Caption("System follows your device theme. Your choice is saved on this device.")
                }
            }

            item {
                SectionCard(title = "Visual style") {
                    Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                        StyleChoice(
                            label = "Modern Utility",
                            selected = state.visualStyle == VisualStyle.MODERN,
                            enabled = true,
                            onClick = { viewModel.setVisualStyle(VisualStyle.MODERN) },
                        )
                        StyleChoice(
                            label = "Retro Gym Logbook",
                            selected = state.visualStyle == VisualStyle.RETRO,
                            enabled = false, // selectable from Task 8 (tokens/architecture ready)
                            onClick = { viewModel.setVisualStyle(VisualStyle.RETRO) },
                        )
                    }
                    Caption(
                        "Retro Gym Logbook arrives in Task 8 on the same screens and design tokens — " +
                            "no separate app."
                    )
                }
            }

            item {
                SectionCard(title = "Weight units") {
                    Row(horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs)) {
                        AppearanceChoice(
                            label = "Kilograms (kg)",
                            selected = state.weightUnit == WeightUnit.KG,
                            onClick = { viewModel.setWeightUnit(WeightUnit.KG) },
                        )
                        AppearanceChoice(
                            label = "Pounds (lb)",
                            selected = state.weightUnit == WeightUnit.LB,
                            onClick = { viewModel.setWeightUnit(WeightUnit.LB) },
                        )
                    }
                    Caption(
                        "Weights are always stored in kilograms; pounds are converted for display " +
                            "and entry only. Switching units never changes a logged value."
                    )
                }
            }

            item {
                SectionCard(title = "More settings") {
                    NavigationRow("Exercise library", onClick = onOpenExerciseLibrary)
                    FutureRow("App lock & biometrics", "Task 7")
                    FutureRow("Backup & restore (.fitlog)", "Task 7")
                    FutureRow("Data export (JSON / CSV)", "Task 7")
                    FutureRow("Data deletion controls", "Task 7")
                }
            }

            item {
                SectionCard(title = "About") {
                    Text(
                        text = "LiftLog v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                        color = colors.textPrimary,
                    )
                    Caption(
                        "Local-first strength training log. Offline by design — no account, no cloud, " +
                            "no analytics."
                    )
                }
            }
        }
    }
}

@Composable
private fun AppearanceChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        // ≥48dp touch target (plan §3.5)
        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
    )
}

@Composable
private fun StyleChoice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label) },
        modifier = Modifier.heightIn(min = LiftLogSpacing.touchTargetMin),
    )
}

@Composable
private fun Caption(text: String) {
    val colors = LocalLiftLogColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = colors.textSecondary,
        modifier = Modifier.padding(top = LiftLogSpacing.xs),
    )
}

/** Real, navigable settings row (Task 3: exercise library management). */
@Composable
private fun NavigationRow(label: String, onClick: () -> Unit) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .padding(vertical = LiftLogSpacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = "Open $label",
            tint = colors.textSecondary,
        )
    }
}

@Composable
private fun FutureRow(label: String, deliversIn: String) {
    val colors = LocalLiftLogColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
        Text(
            text = deliversIn,
            style = MaterialTheme.typography.labelSmall.tabular(),
            color = colors.textSecondary,
        )
    }
}