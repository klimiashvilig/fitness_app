package com.liftlog.app.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.ui.awaitText
import org.junit.AfterClass
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Settings backup section smoke coverage: the "Backup and restore" section, both action
 * buttons, the unencrypted-file warning, and the "Last backup: never" state render on the
 * real Settings screen with an isolated test container (BACKUP.md — UI).
 */
@RunWith(AndroidJUnit4::class)
class SettingsBackupUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = com.liftlog.app.ui.liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("ui_backup_settings")
            app.replaceContainerForTesting(
                AppContainer(app, harness.databaseName, harness.keyProvider()),
            )
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Test
    fun backupSectionRendersWithWarningAndNeverState() {
        composeRule.onNodeWithText("Settings").performClick()

        composeRule.awaitText("Backup and restore")
        composeRule.onNodeWithText("Backup and restore").assertIsDisplayed()
        composeRule.onNodeWithText("Export backup").assertIsDisplayed()
        composeRule.onNodeWithText("Restore from backup").assertIsDisplayed()
        composeRule.awaitText(
            "Backup files are not encrypted. Anyone with the file can read your workouts. " +
                "Store it somewhere you trust.",
        )
        composeRule.onNodeWithText(
            "Backup files are not encrypted. Anyone with the file can read your workouts. " +
                "Store it somewhere you trust.",
        ).assertIsDisplayed()
        composeRule.awaitText("Last backup: never")
        composeRule.onNodeWithText("Last backup: never").assertIsDisplayed()
    }
}