package com.liftlog.app.data.backup

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Codec round trip and strict-decode rejection cases (BACKUP.md — file format). */
class BackupCodecTest {

    @Test
    fun roundTripPreservesAllFieldsNullsAndPrecision() {
        val payload = BackupFixtures.validFile().copy(
            appVersionName = "9.8.7",
            exportedAtEpochMs = 9_007_199_254_740_993L,
            tables = BackupFixtures.validTables().copy(
                exercises = listOf(
                    BackupFixtures.validExercise().copy(
                        equipment = null,
                        defaultRepMin = null,
                        defaultRepMax = null,
                    ),
                ),
                setEntries = listOf(
                    BackupFixtures.validSetEntry().copy(
                        weightKg = 0.1 + 0.2, // 0.30000000000000004 — must survive exactly
                        actualReps = null,
                        targetRepMin = null,
                        targetRepMax = null,
                        rir = null,
                    ),
                    // A non-null entered unit must survive the codec byte-for-byte.
                    BackupFixtures.validSetEntry(id = "st-2")
                        .copy(weightKg = 82.5, weightUnit = "LB"),
                ),
                bodyweightMeasurements = listOf(
                    BackupFixtures.validBodyweight()
                        .copy(weightKg = 82.5, notes = null, weightUnit = "LB"),
                ),
                routineExercises = listOf(
                    BackupFixtures.validRoutineExercise().copy(noWeights = true),
                ),
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(payload))
        assertEquals(payload, decoded)
    }

    @Test
    fun roundTripPreservesLargeLongTimestampsAndNullableText() {
        val payload = BackupFixtures.validFile().copy(
            tables = BackupFixtures.validTables().copy(
                workoutSessions = listOf(
                    BackupFixtures.validSession().copy(
                        startedAt = Long.MAX_VALUE / 2,
                        completedAt = null,
                        routineId = null,
                        routineNameSnapshot = null,
                    ),
                ),
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(payload))
        assertEquals(payload, decoded)
    }

    @Test
    fun newerFormatVersionIsRejectedWithClearMessage() {
        val json = BackupCodec.encode(BackupFixtures.validFile().copy(formatVersion = 2))
        val error = expectFormatFailure(json)
        assertTrue(error.message!!.contains("newer", ignoreCase = true))
    }

    @Test
    fun olderFormatVersionIsRejected() {
        val json = BackupCodec.encode(BackupFixtures.validFile().copy(formatVersion = 0))
        val error = expectFormatFailure(json)
        assertTrue(error.message!!.contains("old", ignoreCase = true))
    }

    @Test
    fun newerSchemaVersionIsRejected() {
        val json = BackupCodec.encode(BackupFixtures.validFile().copy(schemaVersion = 5))
        val error = expectFormatFailure(json)
        assertTrue(error.message!!.contains("newer", ignoreCase = true))
    }

    @Test
    fun olderSchemaVersionIsRejected() {
        val json = BackupCodec.encode(BackupFixtures.validFile().copy(schemaVersion = 1))
        val error = expectFormatFailure(json)
        assertTrue(error.message!!.contains("older", ignoreCase = true))
    }

    @Test
    fun supportedSchemaVersionsAreAccepted() {
        // The current schema version round-trips.
        BackupCodec.decode(
            BackupCodec.encode(BackupFixtures.validFile().copy(schemaVersion = 4)),
        )
        // A v3 file (no rest key at all) decodes its session exercises to a null rest.
        val v3Like = BackupCodec
            .encode(BackupFixtures.validFile().copy(schemaVersion = 3))
            .toString(Charsets.UTF_8)
            // Drop the v4-only key without leaving a dangling comma behind.
            .replace(",\"restSeconds\":null,", ",")
            .replace(",\"restSeconds\":null", "")
        val decodedV3 = BackupCodec.decode(v3Like.toByteArray(Charsets.UTF_8))
        assertEquals(3, decodedV3.schemaVersion)
        decodedV3.tables.sessionExercises.forEach { row -> assertNull(row.restSeconds) }
        // So does the oldest supported version: a file without the additive v3 keys decodes
        // them to their neutral defaults (null unit / false) instead of failing.
        val v2Like = BackupCodec
            .encode(BackupFixtures.validFile().copy(schemaVersion = 2))
            .toString(Charsets.UTF_8)
            .replace("\"weightUnit\":\"KG\",", "")
            .replace("\"weightUnit\":null,", "")
            .replace("\"noWeights\":false,", "")
        val decoded = BackupCodec.decode(v2Like.toByteArray(Charsets.UTF_8))
        assertEquals(2, decoded.schemaVersion)
        assertNull(decoded.tables.setEntries.single().weightUnit)
        assertNull(decoded.tables.bodyweightMeasurements.single().weightUnit)
        assertEquals(false, decoded.tables.routineExercises.single().noWeights)
    }

    @Test
    fun missingTableKeyIsRejected() {
        // Drop the set_entries key from an otherwise valid file.
        val full = BackupCodec.encode(BackupFixtures.validFile()).toString(Charsets.UTF_8)
        val trimmed = full.replace("\"setEntries\":[{", "\"unusedSetEntries\":[{")
        expectFormatFailure(trimmed.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun unknownExtraKeyIsRejected() {
        val full = BackupCodec.encode(BackupFixtures.validFile()).toString(Charsets.UTF_8)
        val injected = full.replaceFirst("{", """{"surpriseKey":42,""")
        expectFormatFailure(injected.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun truncatedJsonIsRejected() {
        val full = BackupCodec.encode(BackupFixtures.validFile())
        val truncated = full.copyOfRange(0, full.size / 2)
        expectFormatFailure(truncated)
    }

    @Test
    fun garbageJsonIsRejected() {
        expectFormatFailure("this is definitely not backup json".toByteArray(Charsets.UTF_8))
        expectFormatFailure(ByteArray(0))
    }

    private fun expectFormatFailure(bytes: ByteArray): BackupFormatException {
        try {
            BackupCodec.decode(bytes)
            fail("Expected BackupFormatException")
        } catch (error: BackupFormatException) {
            assertTrue(error.message!!.isNotBlank())
            return error
        }
        throw AssertionError("unreachable")
    }
}