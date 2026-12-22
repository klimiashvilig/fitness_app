package com.liftlog.app.ui.workout

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Hard cap on a workout name — the dialog refuses to accept more characters. */
const val MAX_WORKOUT_NAME_LENGTH = 60

/**
 * The shared workout-name dialog: the Train screen's "Start empty workout" step and the live
 * workout's "Rename workout" action both use it. The field is capped at
 * [MAX_WORKOUT_NAME_LENGTH] characters (typing or pasting beyond the cap is truncated); the
 * placeholder names the default ("Empty workout") a blank confirm falls back to. The TRIMMED
 * text goes to [onConfirm] — the caller decides what an empty name means (start: the default;
 * rename: keep the old one).
 */
@Composable
fun WorkoutNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_WORKOUT_NAME_LENGTH) },
                label = { Text("Workout name") },
                placeholder = { Text("Empty workout") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("workout_name_input"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                modifier = Modifier.testTag("workout_name_confirm"),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}