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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.liftlog.app.ui.history.HistoryScreen
import com.liftlog.app.ui.home.HomeScreen
import com.liftlog.app.ui.progress.ProgressScreen
import com.liftlog.app.ui.settings.SettingsScreen
import com.liftlog.app.ui.train.TrainScreen

/**
 * App shell: single NavHost with the five primary destinations (plan §5) in a Material 3
 * bottom navigation bar.
 *
 * Selection tracking uses a saveable tab index; Task 1 has no sub-destinations, so index
 * and destination cannot drift. When nested graphs arrive (Tasks 2–7), selection should be
 * derived from the current back-stack destination instead.
 */
@Composable
fun LiftLogAppShell() {
    val navController = rememberNavController()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabs = remember(navController) {
        listOf(
            TabEntry("Home", Icons.Filled.Home) { navController.navigate(HomeDestination) },
            TabEntry("Train", Icons.Filled.FitnessCenter) { navController.navigate(TrainDestination) },
            TabEntry("Progress", Icons.AutoMirrored.Filled.ShowChart) { navController.navigate(ProgressDestination) },
            TabEntry("History", Icons.Filled.History) { navController.navigate(HistoryDestination) },
            TabEntry("Settings", Icons.Filled.Settings) { navController.navigate(SettingsDestination) },
        )
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = {
                            if (selectedTab != index) {
                                selectedTab = index
                                tab.navigate()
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
            composable<HomeDestination> { HomeScreen() }
            composable<TrainDestination> { TrainScreen() }
            composable<ProgressDestination> { ProgressScreen() }
            composable<HistoryDestination> { HistoryScreen() }
            composable<SettingsDestination> { SettingsScreen() }
        }
    }
}

private class TabEntry(
    val label: String,
    val icon: ImageVector,
    val navigate: () -> Unit,
)