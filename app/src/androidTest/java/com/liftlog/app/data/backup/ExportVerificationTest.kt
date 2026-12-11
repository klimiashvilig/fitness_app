package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.TestDatabaseHarness
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Export verification gate: when the destination cannot be re-read faithfully (corrupted or
 * truncated content on re-open), the result is "written but NOT verified" and the
 * last-backup timestamp is NOT updated. A faithful re-read verifies and records the
 * timestamp (BACKUP.md — export sequence step 4).
 */
@RunWith(AndroidJUnit4::class)
class ExportVerificationTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var settingsFixture: SettingsFixture
    private lateinit var backupFile: File

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        harness = TestDatabaseHarness.forContext("backup_verify")
        database = harness.factory().create()
        settingsFixture = BackupTestData.settingsPort(context, "verify")
        BackupTestData.populateSevenTables(database)
        backupFile = File(context.filesDir, "backup_verify.json")
    }

    @After
    fun tearDown() {
        database.close()
        backupFile.delete()
        settingsFixture.close()
        harness.cleanup()
    }

    @Test
    fun corruptedReReadReportsWrittenButNotVerified() = runBlocking {
        val exporter = BackupExporter(database, database.backupDao(), settingsFixture.port, "0.1.0")
        val outcome = exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { ByteArrayInputStream("garbage".toByteArray(Charsets.UTF_8)) },
        )
        assertTrue(outcome is BackupExporter.ExportOutcome.WrittenNotVerified)
        assertNull("lastBackupEpochMs must not be updated", settingsFixture.port.lastBackupEpochMs())
    }

    @Test
    fun truncatedReReadReportsWrittenButNotVerified() = runBlocking {
        val exporter = BackupExporter(database, database.backupDao(), settingsFixture.port, "0.1.0")
        val outcome = exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = {
                // Simulates a destination that only hands back half of what was written.
                val all = readAllBounded(backupFile.inputStream())
                ByteArrayInputStream(all.copyOf(all.size / 2))
            },
        )
        assertTrue(outcome is BackupExporter.ExportOutcome.WrittenNotVerified)
        assertNull("lastBackupEpochMs must not be updated", settingsFixture.port.lastBackupEpochMs())
    }

    @Test
    fun faithfulReReadVerifiesAndRecordsTheTimestamp() = runBlocking {
        val exporter = BackupExporter(database, database.backupDao(), settingsFixture.port, "0.1.0")
        val outcome = exporter.export(
            openDestination = { backupFile.outputStream() },
            openForVerification = { backupFile.inputStream() },
        )
        assertTrue(outcome is BackupExporter.ExportOutcome.Verified)
        assertNotNull(settingsFixture.port.lastBackupEpochMs())
    }
}