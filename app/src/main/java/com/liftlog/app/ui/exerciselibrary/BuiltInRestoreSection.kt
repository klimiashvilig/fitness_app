package com.liftlog.app.ui.exerciselibrary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.liftlog.app.ui.components.MiniTag
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * The built-in exercise's identity row and its "Restore original values" action. Built-ins
 * open in the same full editing form as custom exercises; this row only carries the small
 * "Built-in" tag and — when the exercise's catalog-owned fields differ from the frozen catalog
 * definition — the reset action. The action is hidden while the exercise is unmodified.
 */
@Composable
fun BuiltInRestoreRow(
    canRestore: Boolean,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
    ) {
        MiniTag("Built-in")
        if (canRestore) {
            TextButton(
                onClick = onRestore,
                modifier = Modifier
                    .heightIn(min = LiftLogSpacing.touchTargetMin)
                    .testTag("restore_built_in_defaults"),
            ) {
                Text("Restore original values")
            }
        }
    }
}

/**
 * Confirmation before a built-in exercise is reset to its catalog definition. The reset changes
 * name, category, equipment, load handling, measurement mode, weight convention and default
 * targets; it does NOT change the archived state and does not touch workout history.
 */
@Composable
fun RestoreBuiltInConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore original values?") },
        text = {
            Text(
                "This resets the name, category, equipment, load handling, measurement mode, " +
                    "weight convention, and default targets to the catalog definition. Your " +
                    "archive state and workout history are not changed.",
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("restore_built_in_confirm"),
            ) {
                Text("Restore", color = colors.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
