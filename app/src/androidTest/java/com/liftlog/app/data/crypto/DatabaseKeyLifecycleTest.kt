package com.liftlog.app.data.crypto

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.data.db.DatabaseUnusableException
import com.liftlog.app.data.db.TestDatabaseHarness
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Verifies the Keystore-wrapped database-key lifecycle (ARCHITECTURE.md §9.1/§9.2 and the
 * §9.3 verification obligations):
 *
 * - first launch generates a 32-byte key, wraps it, and stores it with NO plaintext key on disk,
 * - restarts unwrap the identical key (round-trip),
 * - key loss with an existing database throws KEY_LOST and leaves the database file untouched
 *   (LiftLog never creates a new empty database over inaccessible user data),
 * - key loss with no database file is treated as first launch (fresh generation).
 *
 * All tests run against isolated test aliases/files ([TestDatabaseHarness]) — the production
 * alias and key file are never touched.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseKeyLifecycleTest {

    private lateinit var harness: TestDatabaseHarness
    private lateinit var keyFile: File

    @Before
    fun setUp() {
        harness = TestDatabaseHarness.forContext("keylifecycle")
        keyFile = harness.keyFile
    }

    @After
    fun tearDown() {
        harness.cleanup()
    }

    @Test
    fun firstLaunchGeneratesWrappedKeyWithoutPlaintextOnDisk() {
        val provider = harness.keyProvider()

        val key = provider.loadOrCreateKey()

        assertEquals(DatabaseKeyProvider.DB_KEY_LENGTH_BYTES, key.size)
        assertTrue("Wrapped key file must exist after first launch", keyFile.isFile)

        // §9.3: prove db_key.enc contains no plaintext key.
        val fileBytes = keyFile.readBytes()
        assertFalse(
            "Wrapped key file must not contain the plaintext database key",
            fileBytes.indices.any { offset -> windowContains(fileBytes, key, offset) },
        )

        // The file must unwrap back to the exact key via the same Keystore wrap key.
        val wrapped = WrappedDbKeyStore(keyFile).load()
        assertNotNullWrapped(wrapped)
        val keystore = KeystoreKeyManager(harness.keyAlias)
        assertArrayEquals(key, keystore.unwrap(requireNotNull(wrapped)))

        // Format contract: version byte 1, then a 12-byte IV, then ciphertext‖tag (>= 16 bytes).
        assertEquals(WrappedDbKeyStore.FORMAT_VERSION.toInt(), fileBytes[0].toInt())
        assertTrue(fileBytes.size >= 1 + 12 + 16)
    }

    @Test
    fun restartUnwrapsTheIdenticalKey() {
        val firstKey = harness.keyProvider().loadOrCreateKey()

        // A brand-new provider over the same files/alias = an app restart.
        val secondKey = harness.keyProvider().loadOrCreateKey()

        assertArrayEquals("Restart must unwrap the identical database key", firstKey, secondKey)
        assertTrue(harness.keystoreWrapKeyExists())
    }

    @Test
    fun keyLossWithExistingDatabaseThrowsKeyLostAndPreservesDatabase() = kotlinx.coroutines.runBlocking {
        // Create a real database first (writes key file + DB file + Keystore alias).
        val database = harness.factory().create()
        database.exerciseDao().count() // touch it
        database.close()
        val databaseBytesBefore = harness.databaseFile().readBytes()
        assertTrue(databaseBytesBefore.isNotEmpty())

        // Simulate Keystore key loss (ARCHITECTURE.md §9.3 test story): the wrap key is
        // deleted from the Keystore while the wrapped-key file remains — the "key invalid/
        // missing and DB file exists" row of the §9.2 lifecycle table (reinstall-credential
        // reset / Keystore corruption class of events).
        harness.deleteKeystoreWrapKey()
        assertTrue("Wrapped-key file must remain for the KEY_LOST path", keyFile.isFile)
        assertFalse(harness.keystoreWrapKeyExists())

        val failure = runCatching { harness.keyProvider().loadOrCreateKey() }.exceptionOrNull()

        assertTrue(
            "Expected DatabaseUnusableException(KEY_LOST), got: $failure",
            failure is DatabaseUnusableException &&
                failure.reason == DatabaseUnusableException.Reason.KEY_LOST,
        )
        // No new database may be created over the inaccessible one; nothing may be deleted.
        assertTrue(harness.databaseFile().readBytes().contentEquals(databaseBytesBefore))
    }

    @Test
    fun keyLossWithoutDatabaseFileIsTreatedAsFirstLaunch() {
        // Generate a key once, then lose it while no database file exists.
        harness.keyProvider().loadOrCreateKey()
        harness.deleteKeystoreWrapKey()
        keyFile.delete()
        assertFalse(harness.databaseFile().exists())

        val freshKey = harness.keyProvider().loadOrCreateKey()

        assertEquals(DatabaseKeyProvider.DB_KEY_LENGTH_BYTES, freshKey.size)
        assertTrue(keyFile.isFile)
    }

    @Test
    fun wrappedKeyFileIsAtomicAndStrictAboutFormat() {
        val key = harness.keyProvider().loadOrCreateKey()

        // No temp file may linger after a successful save.
        assertFalse(File(keyFile.parentFile, keyFile.name + ".tmp").exists())

        // A truncated or wrong-version file must be treated as "no usable wrapped key".
        val store = WrappedDbKeyStore(keyFile)
        val good = store.load()
        assertNotNullWrapped(good)

        keyFile.writeBytes(byteArrayOf(99) + requireNotNull(good)) // unknown version
        assertEquals(null, store.load())

        keyFile.writeBytes(ByteArray(4)) // truncated
        assertEquals(null, store.load())

        // Still recoverable: regenerate over the corrupt file (no database exists here).
        val recovered = harness.keyProvider().loadOrCreateKey()
        assertEquals(DatabaseKeyProvider.DB_KEY_LENGTH_BYTES, recovered.size)
    }

    private fun assertNotNullWrapped(value: ByteArray?) {
        assertTrue("Wrapped key blob must load", value != null && value.isNotEmpty())
    }

    private fun windowContains(haystack: ByteArray, needle: ByteArray, start: Int): Boolean {
        if (start + needle.size > haystack.size) return false
        for (i in needle.indices) {
            if (haystack[start + i] != needle[i]) return false
        }
        return true
    }
}