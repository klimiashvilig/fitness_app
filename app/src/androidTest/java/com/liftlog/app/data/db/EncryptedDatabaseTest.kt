package com.liftlog.app.data.db
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.repo.RoomExerciseRepository
import com.liftlog.app.domain.model.Exercise
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.ExerciseType
import com.liftlog.app.domain.model.WeightConvention
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Proves the SQLCipher integration is actually active and the database lifecycle works
 * (ARCHITECTURE.md §9.3 verification obligations; Task 2 acceptance criterion "Encryption
 * is verified with an appropriate test — do not just assume the SQLCipher integration is
 * active").
 *
 * Key checks:
 * - the raw database file is NOT a plaintext SQLite file (magic-header check),
 * - data written through Room survives close + reopen with the unwrapped key,
 * - a database file encrypted under one key cannot be opened with different key material
 *   (typed DB_UNREADABLE failure, file preserved — no destructive retry).
 */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var databaseFile: File

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("enc")
        databaseFile = harness.databaseFile()
    }

    @After
    fun tearDown() {
        harness.cleanup()
    }

    @Test
    fun rawDatabaseFileIsNotPlaintextSqlite() = runBlocking {
        val database = harness.factory().create()
        val repository = RoomExerciseRepository(database.exerciseDao())
        repository.saveExercise(sampleExercise("encrypted-row"))
        database.close()

        assertTrue("Database file should exist after create+write", databaseFile.isFile)
        // readNBytes is a JDK 9+ API that Android's java.io does not provide; read the prefix
        // with a plain stream read instead.
        val header = databaseFile.inputStream().use { stream ->
            val buffer = ByteArray(PLAINTINCT_SQLITE_HEADER.length)
            var offset = 0
            while (offset < buffer.size) {
                val read = stream.read(buffer, offset, buffer.size - offset)
                if (read < 0) break
                offset += read
            }
            buffer.copyOf(offset)
        }
        val headerText = String(header, Charsets.US_ASCII)
        assertNotEquals(
            "Database file must be encrypted — plaintext SQLite header detected",
            PLAINTINCT_SQLITE_HEADER,
            headerText,
        )
        // An encrypted file still has content; guard against vacuous zero-byte passes.
        assertTrue(databaseFile.length() > PLAINTINCT_SQLITE_HEADER.length)
    }

    @Test
    fun createWriteCloseReopenReadBack() = runBlocking {
        // First creation.
        var database = harness.factory().create()
        var repository = RoomExerciseRepository(database.exerciseDao())
        val saved = repository.saveExercise(sampleExercise("bench-press"))
        repository.saveExercise(sampleExercise("squat"))
        assertEquals(2, database.exerciseDao().count())
        database.close()

        // Reopen with a NEW factory over the same key material — data must be intact.
        database = harness.factory().create()
        repository = RoomExerciseRepository(database.exerciseDao())
        val exercises = repository.getExercises()
        assertEquals(2, exercises.size)
        assertTrue(exercises.any { it.exerciseId == saved.exerciseId && it.name == "bench-press" })
        assertEquals(saved.exerciseId, repository.getExercise(saved.exerciseId)?.exerciseId)
        database.close()
    }

    @Test
    fun databaseEncryptedUnderDifferentKeyMaterialIsRefusedWithoutDestruction() = runBlocking {
        // Create the database normally (key A), then simulate "different key material" by
        // deleting the wrapped-key file and regenerating a fresh key (key B) over the same
        // database file — exactly the wrong-key situation SQLCipher must refuse.
        val database = harness.factory().create()
        RoomExerciseRepository(database.exerciseDao()).saveExercise(sampleExercise("row"))
        database.close()
        val bytesBefore = databaseFile.readBytes()

        harness.keyFile.delete() // forces key regeneration on next loadOrCreateKey
        val failure = runCatching { harness.factory().create() }.exceptionOrNull()

        assertTrue(
            "Expected DatabaseUnusableException(DB_UNREADABLE), got: $failure",
            failure is DatabaseUnusableException &&
                failure.reason == DatabaseUnusableException.Reason.DB_UNREADABLE,
        )
        // The original file must be preserved bit-for-bit — no overwrite, no deletion.
        assertTrue(databaseFile.readBytes().contentEquals(bytesBefore))
    }

    private fun sampleExercise(name: String) = Exercise(
        exerciseId = "",
        name = name,
        category = ExerciseCategory.CHEST,
        equipment = null,
        exerciseType = ExerciseType.WEIGHTED,
        loadMode = LoadMode.EXTERNAL_WEIGHT,
        measurementMode = MeasurementMode.REPS,
        weightConvention = WeightConvention.COMBINED_TOTAL,
        defaultRepMin = null,
        defaultRepMax = null,
        isCustom = true,
        isArchived = false,
        createdAt = 0L,
        updatedAt = 0L,
    )

    companion object {
        /** The first 16 bytes of any plaintext SQLite database file. */
        private const val PLAINTINCT_SQLITE_HEADER = "SQLite format 3\u0000"
    }
}