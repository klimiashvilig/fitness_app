package com.liftlog.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * Small inline metadata chip ("Built-in" / "Custom" / "Archived"). Restrained surface-alt
 * fill, no elevation — consistent with the Modern Utility treatment (plan §3.2/§3.4).
 */
@Composable
fun MiniTag(text: String, modifier: Modifier = Modifier) {
    val colors = LocalLiftLogColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSecondary,
        modifier = modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(colors.surfaceAlt)
            .padding(
                horizontal = LiftLogSpacing.xs,
                vertical = LiftLogSpacing.xxs,
            ),
    )
}