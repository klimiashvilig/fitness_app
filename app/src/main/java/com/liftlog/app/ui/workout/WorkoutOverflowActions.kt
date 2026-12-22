package com.liftlog.app.ui.workout

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * The live workout's overflow actions — the top bar's trailing slot (button tagged
 * `workout_options`). Two actions: "Rename workout" (item tag `workout_rename`) opens the
 * shared name dialog, and "Abort workout" (item tag `workout_abort`) opens the destructive
 * confirmation. The menu is only offered while a workout is live: a completed session is
 * edited through the history route, which has no menu at all. Menu visibility is transient UI
 * — a rotation may dismiss it, nothing else.
 */
@Composable
fun WorkoutOverflowActions(
    onRename: () -> Unit,
    onAbort: () -> Unit,
) {
    val colors = LocalLiftLogColors.current
    var expanded by remember { mutableStateOf(false) }
    IconButton(
        onClick = { expanded = true },
        modifier = Modifier.testTag("workout_options"),
    ) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = "Workout options",
            tint = colors.textPrimary,
        )
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
    ) {
        DropdownMenuItem(
            text = { Text("Rename workout") },
            modifier = Modifier.testTag("workout_rename"),
            onClick = {
                expanded = false
                onRename()
            },
        )
        DropdownMenuItem(
            text = { Text("Abort workout") },
            modifier = Modifier.testTag("workout_abort"),
            onClick = {
                expanded = false
                onAbort()
            },
        )
    }
}