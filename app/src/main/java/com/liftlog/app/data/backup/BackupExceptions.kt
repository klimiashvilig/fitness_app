package com.liftlog.app.data.backup

/** Typed backup failures with human-readable messages (BACKUP.md — failure behavior). */

/** The file is not a valid LiftLog backup: malformed JSON, unknown version, or bad shape. */
class BackupFormatException(message: String) : Exception(message)

/** The input file exceeds the 32 MiB counted-byte ceiling. */
class BackupTooLargeException(message: String) : Exception(message)

/** The decoded payload violates a structural validation rule (BACKUP.md validation rules). */
class BackupValidationException(message: String) : Exception(message)

/**
 * The restore transaction failed; Room rolled it back, so the live dataset is unchanged.
 * Covers storage failures inside the transaction (a real disk-full rolls back like any
 * other failure — BACKUP.md).
 */
class RestoreFailedException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Restore was refused because the device has an unfinished workout session. */
class ActiveWorkoutPendingException(message: String) : Exception(message)