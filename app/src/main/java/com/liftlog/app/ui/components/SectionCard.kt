package com.liftlog.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.liftlog.app.ui.theme.LiftLogSpacing
import com.liftlog.app.ui.theme.LocalLiftLogColors

/**
 * Restrained surface card with a title row and optional demo badge (plan §3.4: avoid a
 * dashboard made entirely of floating cards — no elevation, subtle divider border,
 * flat surface token).
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    demo: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalLiftLogColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(colors.surface)
            .border(1.dp, colors.divider, MaterialTheme.shapes.medium)
            .padding(LiftLogSpacing.md),
        verticalArrangement = Arrangement.spacedBy(LiftLogSpacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
            )
            Spacer(Modifier.width(LiftLogSpacing.xs))
            if (demo) DemoBadge()
        }
        content()
    }
}