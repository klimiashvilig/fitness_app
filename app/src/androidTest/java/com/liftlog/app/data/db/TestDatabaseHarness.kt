package com.liftlog.app.data.db

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import com.liftlog.app.data.crypto.DatabaseKeyProvider
import com.liftlog.app.data.crypto.KeystoreKeyManager
import com.liftlog.app.data.crypto.WrappedDbKeyStore
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * Builds isolated encrypted-database environments for instrumentation tests so tests never
 * touch the production database file, production key file, or the production Keystore alias
 * (`liftlog_db_wrap_key`). Each harness instance gets:
 *
 * - a unique database file name (`test_liftlog_<n>_<seq>.db` in the app's databases dir),
 * - a unique wrapped-key file in the app's files dir,
 * - a unique Android Keystore alias.
 *
 * [cleanup] removes every artifact the test created (database files, key file, Keystore
 * alias) so repeated runs — and the production environment — stay unaffected.
 */
class TestDatabaseHarness(context: Context, label: String) {

    val databaseName: String = "test_liftlog_${label}_${SEQ.getAndIncrement()}.db"

    val keyFile: File = File(context.filesDir, "test_db_key_${label}_${SEQ.get()}.enc")

    val keyAlias: String = "liftlog_test_wrap_key_${label}_${SEQ.get()}"

    private val appContext: Context = context.applicationContext

    fun databaseFile(): File = appContext.getDatabasePath(databaseName)

    fun keyProvider(): DatabaseKeyProvider = DatabaseKeyProvider(
        keyManager = KeystoreKeyManager(keyAlias),
        keyStore = WrappedDbKeyStore(keyFile),
        databaseFileExists = { databaseFile().exists() },
    )

    fun factory(): LiftLogDatabaseFactory = LiftLogDatabaseFactory(
        context = appContext,
        keyProvider = keyProvider(),
        databaseName = databaseName,
    )

    /** Deletes the Keystore wrap key for this harness (simulates key loss, ARCHITECTURE.md §9.3). */
    fun deleteKeystoreWrapKey() {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(keyAlias)) {
            // deleteEntry is the current KeyStore API for removing an alias entry
            // (the old deleteAlias overloads are gone from the platform SDK).
            keyStore.deleteEntry(keyAlias)
        }
    }

    fun keystoreWrapKeyExists(): Boolean {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.containsAlias(keyAlias)
    }

    fun cleanup() {
        databaseFile().delete()
        File(databaseFile().parentFile, "$databaseName-shm").delete()
        File(databaseFile().parentFile, "$databaseName-wal").delete()
        File(databaseFile().parentFile, "$databaseName-journal").delete()
        keyFile.delete()
        File(keyFile.parentFile, keyFile.name + ".tmp").delete()
        deleteKeystoreWrapKey()
    }

    companion object {
        private val SEQ = AtomicInteger(0)

        fun forContext(label: String): TestDatabaseHarness =
            TestDatabaseHarness(InstrumentationRegistry.getInstrumentation().targetContext, label)
    }
}