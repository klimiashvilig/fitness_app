package com.liftlog.app.ui.workout

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * Destructive confirmation for throwing away an unfinished workout — the live workout's
 * "Abort workout" action and the Train resume card's "Discard" both route through it.
 * Deleting a session cascades to its exercises and sets, so the dialog says so plainly;
 * the confirm button is tagged by the caller so each entry point stays testable.
 */
@Composable
fun WorkoutAbortDialog(
    title: String,
    confirmLabel: String,
    confirmTag: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                "The workout and every set logged in it are permanently deleted. " +
                    "This cannot be undone.",
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag(confirmTag),
            ) {
                Text(confirmLabel, color = colors.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}