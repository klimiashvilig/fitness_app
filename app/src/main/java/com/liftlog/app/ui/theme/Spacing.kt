package com.liftlog.app.ui.theme

import androidx.compose.ui.unit.dp

/**
 * 4dp-based spacing scale (plan §3.2: "Consistent 4dp-based spacing scale, favoring 4dp
 * and 8dp increments"). Use these tokens instead of raw dp values in LiftLog UI code.
 */
object LiftLogSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp

    /** Minimum comfortable touch-target size (plan §3.5). */
    val touchTargetMin = 48.dp
}