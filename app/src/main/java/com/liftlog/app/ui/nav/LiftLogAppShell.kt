package com.liftlog.app.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.liftlog.app.ui.common.UnsavedChangesDialog
import com.liftlog.app.ui.common.UnsavedEditorGuard
import com.liftlog.app.ui.common.LocalUnsavedEditorGuard
import com.liftlog.app.ui.exerciselibrary.ExerciseEditorScreen
import com.liftlog.app.ui.exerciselibrary.ExerciseLibraryScreen
import com.liftlog.app.ui.history.HistoryScreen
import com.liftlog.app.ui.history.SessionDetailScreen
import com.liftlog.app.ui.home.HomeScreen
import com.liftlog.app.ui.progress.ExerciseProgressScreen
import com.liftlog.app.ui.progress.ProgressScreen
import com.liftlog.app.ui.routines.RoutineEditorScreen
import com.liftlog.app.ui.settings.SettingsScreen
import com.liftlog.app.ui.train.TrainScreen
import com.liftlog.app.ui.workout.ActiveWorkoutScreen

/**
 * App shell: single NavHost with the five primary destinations (plan §5) in a Material 3
 * bottom navigation bar, plus the Task 3 sub-destinations (exercise library, exercise
 * editor, routine editor — ARCHITECTURE.md §4.2).
 *
 * Since Task 1 the selected tab is DERIVED from the current back-stack destination, so
 * sub-screens keep their parent tab highlighted and index/destination cannot drift.
 * Sub-screens provide their own back affordance (TopAppBar) and pop the stack.
 */
private const val TAB_HOME = 0
private const val TAB_TRAIN = 1
private const val TAB_PROGRESS = 2
private const val TAB_HISTORY = 3
private const val TAB_SETTINGS = 4

@Composable
fun LiftLogAppShell() {
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val selectedTab = rememberSelectedTab(currentEntry?.destination)

    // Editor confirmations ("Routine created", "Exercise saved", …) are delivered HERE, one
    // shot: the editor hands the message over BEFORE popping itself, so it survives the editor
    // leaving composition. The shell-level channel is not saved, so a recreation (rotation)
    // never repeats a message.
    val shellSnackbarHostState = remember { SnackbarHostState() }
    val editorConfirmations = remember { MutableSharedFlow<String>(extraBufferCapacity = 4) }
    LaunchedEffect(Unit) {
        editorConfirmations.collect { message -> shellSnackbarHostState.showSnackbar(message) }
    }
    val onEditorSaved: (String) -> Unit = { message -> editorConfirmations.tryEmit(message) }

    // Bottom-bar unsaved-changes gate: an editor registers its dirtiness while composed; a
    // tab tap on ANOTHER tab is confirmed first when the registered editor is dirty.
    val unsavedEditorGuard = remember { UnsavedEditorGuard() }
    var pendingTabSwitch by remember { mutableStateOf<Int?>(null) }

    val tabs = remember(navController) {
        listOf(
            TabEntry("Home", Icons.Filled.Home) { navController.navigate(HomeDestination) },
            TabEntry("Train", Icons.Filled.FitnessCenter) { navController.navigate(TrainDestination) },
            TabEntry("Progress", Icons.AutoMirrored.Filled.ShowChart) { navController.navigate(ProgressDestination) },
            TabEntry("History", Icons.Filled.History) { navController.navigate(HistoryDestination) },
            TabEntry("Settings", Icons.Filled.Settings) { navController.navigate(SettingsDestination) },
        )
    }

    CompositionLocalProvider(LocalUnsavedEditorGuard provides unsavedEditorGuard) {
        Scaffold(
            snackbarHost = { SnackbarHost(shellSnackbarHostState) },
            bottomBar = {
                NavigationBar {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = {
                                if (selectedTab != index) {
                                    if (unsavedEditorGuard.hasDirtyEditor) {
                                        pendingTabSwitch = index
                                    } else {
                                        tab.navigate()
                                    }
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = HomeDestination,
                modifier = Modifier.padding(innerPadding),
            ) {
                // Task 5 Home summaries: the last-workout card opens the session's History
                // detail; the bodyweight card opens the Progress tab's bodyweight section.
                composable<HomeDestination> {
                    HomeScreen(
                        onStartWorkout = { navController.navigate(TrainDestination) },
                        onOpenSession = { sessionId ->
                            navController.navigate(SessionDetailDestination(sessionId))
                        },
                        onOpenProgress = { navController.navigate(ProgressDestination) },
                    )
                }

                composable<TrainDestination> {
                    TrainScreen(
                        onOpenRoutine = { routineId ->
                            navController.navigate(RoutineEditorDestination(routineId))
                        },
                        onCreateRoutine = { navController.navigate(NewRoutineDestination) },
                        onOpenWorkout = { sessionId ->
                            navController.navigate(WorkoutDestination(sessionId))
                        },
                    )
                }
                // The active workout carries the session id, not in-memory state: reopening it after
                // process death is a plain database read (ARCHITECTURE.md §7.3).
                composable<WorkoutDestination> { entry ->
                    ActiveWorkoutScreen(
                        sessionId = entry.toRoute<WorkoutDestination>().sessionId,
                        onBack = { navController.navigateUp() },
                    )
                }
                // Create mode replaces itself with the edit entry after the first save
                // (replaceCurrent = true); duplicate pushes the copy's editor (replaceCurrent = false).
                val openRoutineEditor: (String, Boolean) -> Unit = { routineId, replaceCurrent ->
                    navController.navigate(RoutineEditorDestination(routineId)) {
                        if (replaceCurrent) {
                            popUpTo<NewRoutineDestination> { inclusive = true }
                        }
                    }
                }
                composable<NewRoutineDestination> {
                    RoutineEditorScreen(
                        routineId = null,
                        onBack = { navController.navigateUp() },
                        onOpenRoutine = openRoutineEditor,
                        onSaved = onEditorSaved,
                    )
                }
                composable<RoutineEditorDestination> { entry ->
                    RoutineEditorScreen(
                        routineId = entry.toRoute<RoutineEditorDestination>().routineId,
                        onBack = { navController.navigateUp() },
                        onOpenRoutine = openRoutineEditor,
                        onSaved = onEditorSaved,
                    )
                }

                composable<ProgressDestination> {
                    ProgressScreen(
                        onOpenExerciseProgress = { exerciseId, _ ->
                            navController.navigate(ExerciseProgressDestination(exerciseId))
                        },
                    )
                }
                // Task 6: the exercise-progression chart destination stays under the Progress tab.
                composable<ExerciseProgressDestination> { entry ->
                    ExerciseProgressScreen(
                        exerciseId = entry.toRoute<ExerciseProgressDestination>().exerciseId,
                        onBack = { navController.navigateUp() },
                    )
                }

                // Task 5 history: real completed-session list; the empty state routes to Train.
                composable<HistoryDestination> {
                    HistoryScreen(
                        onStartWorkout = { navController.navigate(TrainDestination) },
                        onOpenSession = { sessionId ->
                            navController.navigate(SessionDetailDestination(sessionId))
                        },
                    )
                }
                // Historical detail (read-only logbook) with the edit/delete actions; edit opens
                // the Task 4 editor over the completed session without touching the resume flow.
                composable<SessionDetailDestination> { entry ->
                    val sessionId = entry.toRoute<SessionDetailDestination>().sessionId
                    SessionDetailScreen(
                        sessionId = sessionId,
                        onBack = { navController.navigateUp() },
                        onEdit = { navController.navigate(EditCompletedWorkoutDestination(sessionId)) },
                    )
                }
                // History-tab editor entry for a completed session: same editor screen as the
                // active workout, but the route keeps the History tab highlighted and the
                // session is already completed — nothing here can create an active workout.
                composable<EditCompletedWorkoutDestination> { entry ->
                    ActiveWorkoutScreen(
                        sessionId = entry.toRoute<EditCompletedWorkoutDestination>().sessionId,
                        onBack = { navController.navigateUp() },
                    )
                }

                composable<SettingsDestination> {
                    SettingsScreen(
                        onOpenExerciseLibrary = { navController.navigate(ExerciseLibraryDestination) },
                    )
                }
                composable<ExerciseLibraryDestination> {
                    ExerciseLibraryScreen(
                        onBack = { navController.navigateUp() },
                        onOpenExercise = { exerciseId ->
                            navController.navigate(ExerciseEditorDestination(exerciseId))
                        },
                        onOpenNewExercise = { navController.navigate(NewExerciseDestination) },
                    )
                }
                composable<NewExerciseDestination> {
                    ExerciseEditorScreen(
                        exerciseId = null,
                        onBack = { navController.navigateUp() },
                        onSaved = onEditorSaved,
                    )
                }
                composable<ExerciseEditorDestination> { entry ->
                    ExerciseEditorScreen(
                        exerciseId = entry.toRoute<ExerciseEditorDestination>().exerciseId,
                        onBack = { navController.navigateUp() },
                        onSaved = onEditorSaved,
                    )
                }
            }

        // The shared confirmation for a dirty editor when another bottom-bar tab is tapped.
        // "Discard" pops the editor entry FIRST — no stale draft survives in the back stack
        // or a retained ViewModel — and only then navigates to the tapped tab.
        val pendingSwitch = pendingTabSwitch
        if (pendingSwitch != null) {
            UnsavedChangesDialog(
                onKeepEditing = { pendingTabSwitch = null },
                onDiscard = {
                    pendingTabSwitch = null
                    navController.popBackStack()
                    tabs[pendingSwitch].navigate()
                },
            )
        }
    }
    }
}

/**
 * Derives the highlighted bottom-nav tab from the current destination (Task 1 left this as
 * an index; sub-destinations make derivation necessary). Sub-screens highlight their parent
 * tab: routine editor → Train, exercise library/editor → Settings.
 *
 * [NavDestination.hasRoute] is a member extension on the destination's companion object,
 * so the companion ([NavDestination] in expression position) is the dispatch receiver.
 */
@Composable
private fun rememberSelectedTab(destination: NavDestination?): Int {
    if (destination == null) return TAB_HOME
    return with(NavDestination) {
        when {
            destination.hasRoute<HomeDestination>() -> TAB_HOME
            destination.hasRoute<TrainDestination>() ||
                destination.hasRoute<NewRoutineDestination>() ||
                destination.hasRoute<RoutineEditorDestination>() ||
                destination.hasRoute<WorkoutDestination>() -> TAB_TRAIN
            destination.hasRoute<ProgressDestination>() ||
                destination.hasRoute<ExerciseProgressDestination>() -> TAB_PROGRESS
            // Task 5 history sub-destinations stay under the History tab (KI-10 resolution).
            destination.hasRoute<HistoryDestination>() ||
                destination.hasRoute<SessionDetailDestination>() ||
                destination.hasRoute<EditCompletedWorkoutDestination>() -> TAB_HISTORY
            else -> TAB_SETTINGS // Settings, ExerciseLibrary, NewExercise, ExerciseEditor
        }
    }
}

private class TabEntry(
    val label: String,
    val icon: ImageVector,
    val navigate: () -> Unit,
)