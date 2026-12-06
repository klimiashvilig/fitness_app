package com.liftlog.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * Shared loading / error / empty states for data-backed screens (Task 3 requirement:
 * "clear empty states, loading/error states"). All text uses theme tokens; error messages
 * come from the ViewModel and never contain keys, passphrases, or user data (plan §12.6).
 */

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
    ) {
        CircularProgressIndicator(color = colors.accent)
        Text(
            text = "Loading…",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
        )
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.sm),
    ) {
        Text(
            text = "Something went wrong",
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onRetry) {
            Text("Retry")
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = LiftLogSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}