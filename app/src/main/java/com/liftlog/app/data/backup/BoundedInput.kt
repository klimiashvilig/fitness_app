package com.liftlog.app.data.backup

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Bounded stream reading for backup files (BACKUP.md — input ceiling). The 32 MiB ceiling
 * counts ACTUAL bytes read, chunk by chunk; the stream's reported size is never consulted
 * (a content URI may report -1 or a wrong value). The stream is always closed, on success
 * and on failure.
 */

/** The backup byte ceiling: 32 MiB, counted from actual bytes read. */
const val MAX_BACKUP_BYTES: Long = 32L * 1024L * 1024L

/**
 * Reads [input] to the end, throwing [BackupTooLargeException] the moment the counted bytes
 * exceed [maxBytes] (a stream of exactly [maxBytes] bytes is accepted). Always closes the
 * stream.
 */
fun readAllBounded(input: InputStream, maxBytes: Long = MAX_BACKUP_BYTES): ByteArray {
    input.use { stream ->
        var totalBytes = 0L
        val output = ByteArrayOutputStream(DEFAULT_CHUNK)
        val chunk = ByteArray(DEFAULT_CHUNK)
        while (true) {
            val read = stream.read(chunk)
            if (read < 0) break
            totalBytes += read
            if (totalBytes > maxBytes) {
                throw BackupTooLargeException(
                    "Backup file is larger than the ${maxBytes / (1024 * 1024)} MiB limit.",
                )
            }
            output.write(chunk, 0, read)
        }
        return output.toByteArray()
    }
}

private const val DEFAULT_CHUNK = 8 * 1024