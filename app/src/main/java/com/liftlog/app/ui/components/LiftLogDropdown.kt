package com.liftlog.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import com.liftlog.app.ui.theme.LocalLiftLogColors

/** One choice in a [LiftLogDropdown]: [key] identifies it (test tags, selection callbacks). */
data class LiftLogDropdownOption(
    val key: String,
    val label: String,
)

/**
 * Read-only dropdown field: the user picks from a fixed list instead of typing free text.
 * The field never accepts typed input — selection happens only through the menu, which
 * scrolls when the option list is taller than the menu (rep counts, calendar years).
 *
 * Implemented as a read-only outlined field plus a plain dropdown menu: the menu scrolls on
 * small screens (API 24 included) and every item is a normal, directly clickable node.
 *
 * Test tags: the field carries [testTag]; the menu is tagged `"${testTag}_menu"`; every menu
 * item carries `"${testTag}_option_${key}"`. [focusRequester] optionally lets a caller focus
 * the field programmatically (the field stays read-only — focus never opens the menu).
 */
@Composable
fun LiftLogDropdown(
    label: String,
    selectedLabel: String,
    options: List<LiftLogDropdownOption>,
    onSelect: (String) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = LocalLiftLogColors.current
    Box(modifier = modifier) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = { },
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            singleLine = true,
            trailingIcon = {
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = colors.textSecondary,
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                // The field mirrors the theme's field styling without inviting typed input.
                disabledBorderColor = colors.divider,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
                .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier),
        )
        if (enabled) {
            // Transparent tap layer: any tap on the field opens the menu (the field itself
            // is read-only and must not receive text input).
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable { expanded = true },
            )
        }
    }
    DropdownMenu(
        expanded = expanded && enabled,
        onDismissRequest = { expanded = false },
        modifier = Modifier.testTag("${testTag}_menu"),
    ) {
        options.forEach { option ->
            DropdownMenuItem(
                text = { Text(option.label) },
                onClick = {
                    expanded = false
                    onSelect(option.key)
                },
                modifier = Modifier.testTag("${testTag}_option_${option.key}"),
            )
        }
    }
}