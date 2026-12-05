package com.liftlog.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle

/**
 * Roboto-based Material 3 typography (plan §3.2: system sans-serif/Roboto unless a strong
 * technical reason supports a bundled font).
 */
val LiftLogTypography = Typography()

/**
 * Tabular-numeral variant for weights, reps, sets, dates and other numerical values
 * (plan §3.2). Applied at numeric display sites via e.g.
 * `MaterialTheme.typography.titleLarge.tabular()`; digits keep uniform advance width so
 * columns of numbers align.
 */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")