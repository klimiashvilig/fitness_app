package com.liftlog.app.data.db

/**
 * Thrown when the encrypted database cannot be opened safely and the app must NOT attempt
 * to create or overwrite anything (ARCHITECTURE.md §9.2 — the RecoveryRequired state).
 *
 * The two triggers:
 * - [Reason.KEY_LOST]: the Keystore-wrapped database key is missing/corrupted/unusable while
 *   a database file exists. The data is inaccessible; silently creating a new empty database
 *   over it would hide user data — forbidden. Recovery path: restore a `.fitlog` portable
 *   backup (Task 7) or keep retrying later.
 * - [Reason.DB_UNREADABLE]: valid key material, but the database file itself fails to open
 *   (corruption, or a file encrypted under different key material). Same no-destructive-retry
 *   rule applies.
 *
 * The exception message never contains key material, passphrases, or user data (plan §12.6,
 * ARCHITECTURE.md §15). UI surfacing of this state is a later task; Task 2 defines and
 * verifies the behavior contract.
 */
class DatabaseUnusableException(
    val reason: Reason,
    cause: Throwable? = null,
) : Exception(
    when (reason) {
        Reason.KEY_LOST ->
            "Database key is missing or unusable while an existing database was found. " +
                "LiftLog will not create a new database over existing data. " +
                "Restore from a backup or contact support documentation for recovery."
        Reason.DB_UNREADABLE ->
            "The existing database file could not be opened with the available key. " +
                "LiftLog will not overwrite it. Restore from a backup for recovery."
    },
    cause,
) {
    enum class Reason {
        /** Keystore wrap key or wrapped-key file missing/corrupted while the DB file exists. */
        KEY_LOST,

        /** DB file present and key unwrap succeeded, but the file fails to open (corrupt/wrong key). */
        DB_UNREADABLE,
    }
}