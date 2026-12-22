package com.liftlog.app.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * Top app bar for sub-destinations with a back affordance (Task 3 screens). The bar is
 * themed through the Material 3 ColorScheme derived from LiftLog tokens (ARCHITECTURE.md
 * §4.3); the back icon is the maintained AutoMirrored set (plan §3.2: no emoji). [actions]
 * is an optional trailing slot (overflow menus, …); callers without actions are unaffected.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackTopBar(
    title: String,
    onBack: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
) {
    val colors = LocalLiftLogColors.current
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.textPrimary,
                )
            }
        },
        actions = { actions?.invoke() },
    )
}