package com.liftlog.app.data.crypto

import com.liftlog.app.data.db.DatabaseUnusableException
import java.io.File
import java.security.SecureRandom

/**
 * Orchestrates the database-key lifecycle (ARCHITECTURE.md §9.1/§9.2):
 *
 * | Situation                                              | Behavior                                   |
 * |--------------------------------------------------------|--------------------------------------------|
 * | First launch (no wrapped key file)                     | Generate 32-byte key → wrap → store → open |
 * | Normal restart (wrapped key file present, Keystore OK) | Unwrap → open (transparent)                |
 * | Wrap key invalid/missing AND DB file exists            | [DatabaseUnusableException] KEY_LOST — never create a new DB over existing data |
 * | Wrap key invalid/missing AND no DB file                | Treat as first launch (fresh generate)    |
 *
 * The plaintext key exists only in process memory. It is never logged, never persisted in
 * plaintext, never placed in DataStore/preferences/resources (plan §12.1, ARCHITECTURE.md §9.1).
 *
 * [databaseFileExists] is injected as a lambda so the provider stays testable and decoupled
 * from the database path resolution used by the factory.
 */
class DatabaseKeyProvider(
    private val keyManager: KeystoreKeyManager,
    private val keyStore: WrappedDbKeyStore,
    private val databaseFileExists: () -> Boolean,
    private val secureRandom: SecureRandom = SecureRandom(),
) {

    /**
     * @return the 32-byte plaintext database key (process memory only).
     * @throws DatabaseUnusableException with [DatabaseUnusableException.Reason.KEY_LOST] when
     * the wrapped key is unusable while a database file exists — the caller must NOT create,
     * overwrite, or delete anything in that case.
     */
    fun loadOrCreateKey(): ByteArray {
        val wrapped = keyStore.load()
        if (wrapped != null) {
            val unwrapped = runCatching { keyManager.unwrap(wrapped) }.getOrNull()
            if (unwrapped != null && unwrapped.size == DB_KEY_LENGTH_BYTES) {
                return unwrapped
            }
            // Wrap key missing/corrupted or blob malformed.
            if (databaseFileExists()) {
                throw DatabaseUnusableException(DatabaseUnusableException.Reason.KEY_LOST)
            }
            // No database to protect: fall through to a fresh first-launch key.
        }
        return generateAndStoreKey()
    }

    private fun generateAndStoreKey(): ByteArray {
        val key = ByteArray(DB_KEY_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        keyStore.save(keyManager.wrap(key))
        return key
    }

    companion object {
        /** 32-byte (256-bit) database key (ARCHITECTURE.md §9.1). */
        const val DB_KEY_LENGTH_BYTES = 32

        fun production(context: android.content.Context, databaseName: String): DatabaseKeyProvider =
            DatabaseKeyProvider(
                keyManager = KeystoreKeyManager(),
                keyStore = WrappedDbKeyStore(File(context.filesDir, WrappedDbKeyStore.FILE_NAME)),
                databaseFileExists = { context.getDatabasePath(databaseName).exists() },
            )
    }
}