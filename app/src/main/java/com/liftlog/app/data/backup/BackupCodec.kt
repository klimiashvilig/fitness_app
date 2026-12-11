package com.liftlog.app.data.backup

import com.liftlog.app.data.db.LiftLogDatabase
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Encodes and decodes the backup payload (BACKUP.md — file format). The JSON instance is
 * strict: unknown keys are rejected, explicit nulls are kept, and defaults are always
 * encoded — a backup written by this app always round-trips through it unchanged. Any
 * decoding failure surfaces as [BackupFormatException] with a human-readable message;
 * unsupported format/schema versions are rejected with a message that says which direction
 * the mismatch goes (newer file / older file).
 */
object BackupCodec {

    /** The backup format version this app reads and writes. */
    const val FORMAT_VERSION: Int = 1

    /**
     * The oldest database schema version this app can restore. Older files predate the
     * additive unit/no-weights columns and are rejected; the current and older-but-supported
     * versions are accepted — a v2 file simply decodes the additive keys to their neutral
     * defaults (null unit / false).
     */
    const val MIN_SUPPORTED_SCHEMA_VERSION: Int = 2

    private val json = Json {
        ignoreUnknownKeys = false
        encodeDefaults = true
        explicitNulls = true
        isLenient = false
        coerceInputValues = false
    }

    fun encode(payload: BackupFile): ByteArray = json.encodeToString(BackupFile.serializer(), payload)
        .toByteArray(Charsets.UTF_8)

    /**
     * Decodes backup bytes. Throws [BackupFormatException] for malformed JSON, unknown keys,
     * missing table keys, or an unsupported `formatVersion` / `schemaVersion`.
     */
    fun decode(bytes: ByteArray): BackupFile {
        val payload = try {
            json.decodeFromString(BackupFile.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (error: SerializationException) {
            throw BackupFormatException(
                "This file is not a valid LiftLog backup. " +
                    "Expected a LiftLog JSON backup file.",
            )
        }
        if (payload.formatVersion != FORMAT_VERSION) {
            throw BackupFormatException(
                if (payload.formatVersion > FORMAT_VERSION) {
                    "This backup was created by a newer version of LiftLog " +
                        "(format version ${payload.formatVersion}; this app reads format " +
                        "version $FORMAT_VERSION). Update the app before restoring."
                } else {
                    "This backup uses an old format version ${payload.formatVersion} that " +
                        "this app can no longer read."
                },
            )
        }
        val currentSchema = LiftLogDatabase.CURRENT_VERSION
        if (payload.schemaVersion > currentSchema ||
            payload.schemaVersion < MIN_SUPPORTED_SCHEMA_VERSION
        ) {
            throw BackupFormatException(
                if (payload.schemaVersion > currentSchema) {
                    "This backup was created by a newer version of LiftLog (database schema " +
                        "version ${payload.schemaVersion}; this app understands schema " +
                        "version $currentSchema). Update the app before restoring."
                } else {
                    "This backup was created by an older version of LiftLog (database schema " +
                        "version ${payload.schemaVersion}) and is older than the oldest " +
                        "supported schema version $MIN_SUPPORTED_SCHEMA_VERSION."
                },
            )
        }
        return payload
    }
}