package com.liftlog.app.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.domain.model.weightUnitLabel
import com.liftlog.app.ui.theme.LiftLogSpacing

/**
 * Compact kg/lb selector: shows the current unit ("kg ▾" / "lb ▾") and opens a two-item
 * menu. Designed to sit as trailing content INSIDE a weight [androidx.compose.material3.
 OutlinedTextField], so it costs no extra row width. Selecting a unit writes the app-wide
 weight-unit preference — it is the same setting Settings uses; there is no per-entry unit.
 *
 * Test tags: the trigger carries [testTag]; the menu items carry
 * `"${testTag}_option_kg"` / `"${testTag}_option_lb"`.
 */
@Composable
fun WeightUnitSelector(
    unit: WeightUnit,
    onSelect: (WeightUnit) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(
        onClick = { if (enabled) expanded = true },
        enabled = enabled,
        modifier = modifier
            .heightIn(min = LiftLogSpacing.touchTargetMin)
            .defaultMinSize(minWidth = LiftLogSpacing.touchTargetMin)
            .testTag(testTag),
        contentPadding = PaddingValues(horizontal = LiftLogSpacing.xs),
    ) {
        Text(
            text = "${weightUnitLabel(unit)} ▾",
            style = MaterialTheme.typography.labelLarge,
        )
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
    ) {
        WeightUnit.entries.forEach { option ->
            DropdownMenuItem(
                text = { Text(weightUnitLabel(option)) },
                onClick = {
                    expanded = false
                    onSelect(option)
                },
                modifier = Modifier.testTag("${testTag}_option_${weightUnitLabel(option)}"),
            )
        }
    }
}