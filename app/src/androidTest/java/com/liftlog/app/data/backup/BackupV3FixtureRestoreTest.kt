package com.liftlog.app.data.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.data.db.LiftLogDatabase
import com.liftlog.app.data.db.TestDatabaseHarness
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The committed schemaVersion 3 fixture restores into the current (v4) database: every stored
 * v3 value survives verbatim, the v3-era keys keep their meaning (entered weight units, slot
 * no-weights flag), and the v4 rest column takes its neutral NULL default — a v3 file never
 * invents a rest plan. The fixture is also decoded by the current codec: schemaVersion 3 is
 * inside the accepted 2..4 band and its session exercises decode with a null rest.
 */
@RunWith(AndroidJUnit4::class)
class BackupV3FixtureRestoreTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var database: LiftLogDatabase
    private lateinit var settings: SettingsFixture

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        harness = TestDatabaseHarness.forContext("backup_v3_restore")
        database = harness.factory().create()
        settings = BackupTestData.settingsPort(context, "backup_v3_restore")
    }

    @After
    fun tearDown() {
        database.close()
        settings.close()
        harness.cleanup()
    }

    private fun fixtureBytes(): ByteArray =
        InstrumentationRegistry.getInstrumentation().context.assets
            .open(FIXTURE_ASSET)
            .use { it.readBytes() }

    @Test
    fun v3FixtureRestoresIntoAV4DatabaseWithEverythingIntact() = runBlocking {
        val restorer = BackupRestorer(database, database.backupDao(), settings.port)
        val result = restorer.restore { fixtureBytes().inputStream() }
        assertTrue(result.settingsApplied)

        // Every table came across with the fixture's row counts.
        assertEquals(2, database.backupDao().getAllExercises().size)
        assertEquals(2, database.backupDao().getAllSessions().size)
        assertEquals(2, database.backupDao().getAllSessionExercises().size)
        assertEquals(3, database.backupDao().getAllSetEntries().size)

        // The v4 column takes its neutral default: a v3 file never invents a rest plan.
        database.backupDao().getAllSessionExercises().forEach { exercise ->
            assertNull("A v3 row must default to a NULL rest", exercise.restSeconds)
        }

        // The v3-era keys keep their meaning: the entered unit survives, the slot flag stays 0.
        val setA = database.backupDao().getAllSetEntries().first { it.setId == "st-1" }
        assertEquals(82.5, setA.weightKg!!, 0.0)
        assertEquals("KG", setA.weightUnit?.name)
        val durationSet = database.backupDao().getAllSetEntries().first { it.setId == "st-3" }
        assertEquals(90, durationSet.actualDurationSeconds)
        assertNull(durationSet.weightUnit)
        val slot = database.backupDao().getAllRoutineExercises().single()
        assertEquals(90, slot.defaultRestSeconds)
        assertEquals(false, slot.noWeights)
        val bodyweight = database.backupDao()
            .getAllBodyweightMeasurements().first { it.measurementId == "bw-1" }
        assertEquals("KG", bodyweight.weightUnit?.name)

        // Snapshots and identities survive verbatim.
        val sx1 = database.backupDao().getAllSessionExercises().first { it.sessionExerciseId == "sx-1" }
        assertEquals("EXTERNAL_WEIGHT", sx1.loadMode.name)
        assertEquals("COMBINED_TOTAL", sx1.weightConvention.name)
    }

    @Test
    fun v3FixturePreviewsAndDecodesWithTheCurrentCodec() {
        val decoded = BackupCodec.decode(fixtureBytes())
        assertEquals(1, decoded.formatVersion)
        assertEquals(3, decoded.schemaVersion)
        // A v3 file carries no rest key at all: every session exercise decodes to null.
        decoded.tables.sessionExercises.forEach { row ->
            assertNull(row.restSeconds)
        }
        assertNotNull(decoded.tables.sessionExercises.single { it.sessionExerciseId == "sx-1" })
    }

    @Test
    fun aV4FileRoundTripsTheRestSeconds() {
        val decoded = BackupCodec.decode(fixtureBytes())
        val withRest = decoded.copy(
            schemaVersion = LiftLogDatabase.CURRENT_VERSION,
            tables = decoded.tables.copy(
                sessionExercises = decoded.tables.sessionExercises.map { row ->
                    row.copy(restSeconds = if (row.sessionExerciseId == "sx-1") 90 else null)
                },
            ),
        )
        val reDecoded = BackupCodec.decode(BackupCodec.encode(withRest))
        assertEquals(
            90,
            reDecoded.tables.sessionExercises
                .single { it.sessionExerciseId == "sx-1" }.restSeconds,
        )
        assertNull(
            reDecoded.tables.sessionExercises
                .single { it.sessionExerciseId == "sx-2" }.restSeconds,
        )
    }

    private companion object {
        const val FIXTURE_ASSET = "legacy/backup_v3_fixture.json"
    }
}
