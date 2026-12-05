package com.liftlog.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors
import com.liftlog.app.ui.theme.tabular

/**
 * Small chip marking placeholder/demo content (Task 1 requirement: placeholder screens are
 * "clearly identified as placeholder/demo content"). Removed or repurposed behind an
 * explicit demo-data mechanism in Task 8 (plan §26).
 */
@Composable
fun DemoBadge(modifier: Modifier = Modifier) {
    val colors = LocalLiftLogColors.current
    Text(
        text = "DEMO DATA",
        style = MaterialTheme.typography.labelSmall.tabular(),
        color = colors.textSecondary,
        modifier = modifier
            .clip(RoundedCornerShape(LiftLogSpacing.xxs))
            .background(colors.divider.copy(alpha = 0.55f))
            .padding(
                horizontal = LiftLogSpacing.xs,
                vertical = LiftLogSpacing.xxs,
            )
            .semantics { contentDescription = "Demo data placeholder" },
    )
}