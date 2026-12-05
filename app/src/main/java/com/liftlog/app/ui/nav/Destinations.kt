package com.liftlog.app.ui.nav

import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes (ARCHITECTURE.md §4.2; navigation-compose type-safe routes,
 * kotlinx-serialization-based). Sub-destinations (routine editor, active workout, session
 * detail, exercise detail, backup/restore, ...) are added per feature in Tasks 2–7 as
 * nested graphs; Task 1 defines only the five primary destinations (plan §5).
 */

@Serializable
object HomeDestination

@Serializable
object TrainDestination

@Serializable
object ProgressDestination

@Serializable
object HistoryDestination

@Serializable
object SettingsDestination