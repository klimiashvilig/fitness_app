package com.liftlog.app.ui.nav

import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes (ARCHITECTURE.md §4.2; navigation-compose type-safe routes,
 * kotlinx-serialization-based). Task 1 defines the five primary destinations (plan §5);
 * Task 3 adds the exercise-library and routine-editor sub-destinations. Later tasks add
 * their own (active workout, session detail, backup/restore, ...).
 *
 * Create-vs-edit uses separate route objects with a non-null id argument instead of nullable
 * route parameters — unambiguous generated routes and simple back-stack behavior.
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

// ---- Task 3 sub-destinations (plan §6; ARCHITECTURE.md §4.2) ----

/** Exercise library browser (Settings → Exercise library; plan §5.5/§6.1). */
@Serializable
object ExerciseLibraryDestination

/** Custom-exercise creation flow (no id yet). */
@Serializable
object NewExerciseDestination

/** Exercise editor for an existing exercise (built-in: rename/archive; custom: full edit). */
@Serializable
data class ExerciseEditorDestination(val exerciseId: String)

/** Routine creation flow (no id yet). */
@Serializable
object NewRoutineDestination

/** Routine editor for an existing routine (plan §6.3). */
@Serializable
data class RoutineEditorDestination(val routineId: String)

// ---- Task 4 sub-destination (plan §7; ARCHITECTURE.md §4.2/§7) ----

/**
 * The active workout screen for one session (plan §7). The session id — never in-memory state —
 * is the route argument, so the screen is reconstructed from the database after process death
 * (ARCHITECTURE.md §7.3). The same destination also renders the finished-workout summary and the
 * post-completion edit view.
 */
@Serializable
data class WorkoutDestination(val sessionId: String)