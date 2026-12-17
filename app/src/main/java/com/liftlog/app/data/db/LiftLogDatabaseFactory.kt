package com.liftlog.app.data.db

import android.content.Context
import androidx.room.Room
import com.liftlog.app.data.crypto.DatabaseKeyProvider
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Creates the encrypted [LiftLogDatabase] (ARCHITECTURE.md §9).
 *
 * Integration choice (approved D2, ARCHITECTURE.md §9.1): SQLCipher for Android
 * (`net.zetetic:sqlcipher-android` 4.21.0) through Room's legacy `SupportOpenHelperFactory`
 * path — the exact pairing documented by the official SQLCipher README with
 * `androidx.sqlite:2.7.0`. The README requires the native library to be loaded explicitly
 * before any library use; [ensureNativeLibraryLoaded] does that once per process.
 *
 * Safety contract (§9.2 — never lose or hide user data):
 * 1. Key material is obtained first; key loss with an existing DB file throws
 *    [DatabaseUnusableException] KEY_LOST *before* anything is opened or created.
 * 2. The database is then force-opened with a probe query. If the file cannot be opened
 *    with valid key material (corruption, or a file encrypted under different key material),
 *    the instance is closed and [DatabaseUnusableException] DB_UNREADABLE is thrown.
 *    No destructive retry, no fallback to an unencrypted database, no file deletion.
 *
 * There is deliberately NO `fallbackToDestructiveMigration` and NO plaintext fallback here
 * (plan §10/§12.1, ARCHITECTURE.md §9).
 */
class LiftLogDatabaseFactory(
    private val context: Context,
    private val keyProvider: DatabaseKeyProvider,
    private val databaseName: String = DEFAULT_DATABASE_NAME,
) {

    fun create(): LiftLogDatabase {
        ensureNativeLibraryLoaded()

        // Step 1: key lifecycle. Throws DatabaseUnusableException(KEY_LOST) — before any
        // database file is touched — when key material is unusable and a DB file exists.
        val key = keyProvider.loadOrCreateKey()

        // Step 2: build with the SQLCipher open-helper factory (raw key bytes as the
        // passphrase material, exactly as the official README documents).
        val database = Room.databaseBuilder(context, LiftLogDatabase::class.java, databaseName)
            .openHelperFactory(SupportOpenHelperFactory(key))
            // Approved additive migrations (v1 → v2 → v3). There is deliberately NO
            // destructive fallback anywhere in this factory.
            .addMigrations(
                LiftLogDatabase.MIGRATION_1_2,
                LiftLogDatabase.MIGRATION_2_3,
                LiftLogDatabase.MIGRATION_3_4,
            )
            .build()

        // Step 3: probe-open with a real read. Reading sqlite_master forces decryption of
        // page 1, which is what surfaces wrong-key or corrupt-file failures now instead of
        // on a later user query; on failure the instance is closed and the exception typed.
        return try {
            database.openHelper.writableDatabase
                .query("SELECT count(*) FROM sqlite_master")
                .use { it.moveToFirst() }
            database
        } catch (error: Throwable) {
            runCatching { database.close() }
            throw DatabaseUnusableException(DatabaseUnusableException.Reason.DB_UNREADABLE, error)
        }
    }

    companion object {
        /** Private app-storage database file name (ARCHITECTURE.md §9.1). */
        const val DEFAULT_DATABASE_NAME = "liftlog.db"

        private const val NATIVE_LIBRARY = "sqlcipher"

        private val nativeLibraryLoaded = AtomicBoolean(false)

        /**
         * The official SQLCipher README: "prior to using any portion of the SQLCipher for
         * Android library, the native SQLCipher core library must be loaded ... the developer
         * must load this library explicitly". loadLibrary is idempotent per process.
         */
        private fun ensureNativeLibraryLoaded() {
            if (nativeLibraryLoaded.compareAndSet(false, true)) {
                System.loadLibrary(NATIVE_LIBRARY)
            }
        }
    }
}