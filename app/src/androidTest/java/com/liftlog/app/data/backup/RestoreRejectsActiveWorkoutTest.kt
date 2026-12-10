package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.TestDatabaseHarness
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Restore refusal while a workout is in progress: an unfinished session in the LIVE database
 * blocks the restore before anything is written, with the exact documented message, and the
 * database stays unchanged (BACKUP.md — restore step 5).
 */
@RunWith(AndroidJUnit4::class)
class RestoreRejectsActiveWorkoutTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var settings: DataStoreBackupSettings
    private lateinit var backupFile: File

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        harness = TestDatabaseHarness.forContext("backup_active")
        database = harness.factory().create()
        settings = BackupTestData.settingsPort(context, "active")
        BackupTestData.populateSevenTables(database)
        backupFile = File(context.filesDir, "backup_active.json")
        BackupExporter(database, database.backupDao(), settings, "0.1.0").export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        // An active workout appears AFTER the backup was taken.
        database.backupDao().insertSessions(
            listOf(BackupTestData.session("se-active", "Unfinished workout", completedAt = null)),
        )
    }

    @After
    fun tearDown() {
        database.close()
        backupFile.delete()
        File(backupFile.parentFile, "test_backup_settings_active.preferences_pb").delete()
        harness.cleanup()
    }

    @Test
    fun restoreIsRefusedWhileAWorkoutIsActiveAndDataIsUnchanged() = runBlocking {
        val exercisesBefore = database.backupDao().getAllExercises()
        val sessionsBefore = database.backupDao().getAllSessions()

        val restorer = BackupRestorer(database, database.backupDao(), settings)
        try {
            restorer.restore { backupFile.inputStream() }
            fail("Expected ActiveWorkoutPendingException")
        } catch (expected: ActiveWorkoutPendingException) {
            assertEquals("Finish or discard your active workout before restoring.", expected.message)
        }

        // Nothing was written: the active session survived and nothing was replaced.
        assertEquals(exercisesBefore, database.backupDao().getAllExercises())
        assertEquals(sessionsBefore, database.backupDao().getAllSessions())
        assertEquals(1, database.backupDao().countUnfinishedSessions())
    }
}