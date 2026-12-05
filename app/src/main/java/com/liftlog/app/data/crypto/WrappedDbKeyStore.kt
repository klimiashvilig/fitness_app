package com.liftlog.app.data.crypto

import java.io.File
import java.io.IOException

/**
 * App-private persistence for the Keystore-wrapped database key (ARCHITECTURE.md §9.1).
 *
 * File: `files/db_key.enc` — the plaintext database key NEVER appears in this file or
 * anywhere on disk (plan §12.1). On-disk layout (defined here; the architecture specifies the
 * components, not their byte order):
 *
 * ```
 * [0]        version byte (currently 1)
 * [1..12]    12-byte GCM IV (produced by the Keystore cipher)
 * [13..]     wrapped key bytes = ciphertext ‖ 16-byte GCM tag (JCE convention)
 * ```
 *
 * Writes are atomic (temp file + rename) so a crash mid-write can never leave a half-written
 * key file. Reads are strict: any malformed/unknown-version file is treated as "no usable
 * wrapped key" ([load] returns null) and the caller applies the §9.2 lifecycle rules.
 */
class WrappedDbKeyStore(private val file: File) {

    fun exists(): Boolean = file.isFile

    /** @return the raw wrapped-key blob (version byte + IV + ciphertext‖tag), or null if absent/unusable. */
    fun load(): ByteArray? {
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            return null
        }
        if (bytes.size <= 1 + GCM_IV_LENGTH_BYTES) return null
        if (bytes[0] != FORMAT_VERSION) return null
        return bytes.copyOfRange(1, bytes.size)
    }

    /** Atomically stores [wrappedBlob] (the exact output of [KeystoreKeyManager.wrap]). */
    fun save(wrappedBlob: ByteArray) {
        require(wrappedBlob.size > GCM_IV_LENGTH_BYTES) { "Wrapped key blob is truncated" }
        val payload = byteArrayOf(FORMAT_VERSION) + wrappedBlob
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(payload)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("Failed to persist wrapped database key to ${file.name}")
        }
    }

    fun delete() {
        file.delete()
    }

    companion object {
        const val FILE_NAME = "db_key.enc"
        const val FORMAT_VERSION: Byte = 1
        private const val GCM_IV_LENGTH_BYTES = 12
    }
}