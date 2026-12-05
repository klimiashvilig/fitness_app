package com.liftlog.app.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
import com.liftlog.app.ui.components.DemoBadge
import com.liftlog.app.ui.components.SectionCard
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/**
 * Task 1 placeholder: history list layout per plan §5.4 (date, name, exercise count, set
 * count, duration; reverse-chronological demo entries). Session detail/edit/delete arrive
 * in Task 5.
 */
@Composable
fun HistoryScreen() {
    val colors = LocalLiftLogColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val onSessionClick: () -> Unit = {
        scope.launch {
            snackbarHostState.showSnackbar("Session detail arrives in Task 5 (project plan §9.1).")
        }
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
            verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
        ) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
                ) {
                    Text(
                        text = "History",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.textPrimary,
                    )
                    DemoBadge()
                }
            }

            item { SessionCard("Friday · Push Day", "5 exercises · 18 sets · 42 min", onSessionClick) }
            item { SessionCard("Wednesday · Pull Day", "4 exercises · 16 sets · 38 min", onSessionClick) }
            item { SessionCard("Monday · Legs", "5 exercises · 15 sets · 45 min", onSessionClick) }
            item { SessionCard("Friday · Push Day", "5 exercises · 17 sets · 40 min", onSessionClick) }
            item { SessionCard("Wednesday · Full body", "6 exercises · 18 sets · 51 min", onSessionClick) }
        }
    }
}

@Composable
private fun SessionCard(dateName: String, stats: String, onClick: () -> Unit) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xxs),
    ) {
        SectionCard(title = dateName) {
            Text(
                text = stats,
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}