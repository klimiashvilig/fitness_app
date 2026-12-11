package com.liftlog.app.data.backup

/**
 * The document provider returned a null stream for the selected file. Readable on purpose:
 * it replaces an unhelpful NullPointerException from a `!!` on the stream.
 */
class BackupFileOpenException : Exception("Could not open the selected file.")

/**
 * Returns the stream, or throws [BackupFileOpenException] when the provider returned null.
 * Used for every ContentResolver stream the backup/restore flows open.
 */
internal fun <T : Any> T?.orBackupFileError(): T = this ?: throw BackupFileOpenException()