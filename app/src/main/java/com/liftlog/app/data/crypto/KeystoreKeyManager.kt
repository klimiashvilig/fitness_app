package com.liftlog.app.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps and unwraps the LiftLog database key with an AES-256-GCM key inside the Android
 * Keystore (ARCHITECTURE.md §9.1, approved decision D2).
 *
 * Design constraints (do not weaken):
 * - The wrap key is generated with `setUserAuthenticationRequired(false)`: workout continuity
 *   must not require biometrics (ARCHITECTURE.md §9.1). App lock (Task 7, D5) is a separate,
 *   UI-level concern and never gates this key.
 * - `setInvalidatedByBiometricEnrollment` is NOT set: enrolling/removing biometrics must not
 *   destroy the database key (ARCHITECTURE.md §9.1/§9.2).
 * - Key material is never logged, never written in plaintext, never leaves the process
 *   (plan §12.1, ARCHITECTURE.md §9.1/§15).
 *
 * [wrap] output format: 12-byte GCM IV followed by ciphertext‖16-byte tag (JCE convention).
 * [unwrap] is the exact inverse; a wrong/missing wrap key fails authentication (no oracle
 * beyond pass/fail).
 */
class KeystoreKeyManager(
    private val keyAlias: String = PRODUCTION_KEY_ALIAS,
) {

    fun wrap(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapKey())
        val iv = cipher.iv ?: throw IllegalStateException("Keystore GCM cipher produced no IV")
        val ciphertext = cipher.doFinal(plaintext)
        return iv + ciphertext
    }

    /**
     * @throws Exception if the wrap key is missing, the blob is malformed, or authentication
     * fails (wrong key material). Callers decide how to surface the failure — this method
     * never creates or repairs anything by itself.
     */
    fun unwrap(wrapped: ByteArray): ByteArray {
        require(wrapped.size > GCM_IV_LENGTH_BYTES) { "Wrapped key blob is truncated" }
        val iv = wrapped.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertext = wrapped.copyOfRange(GCM_IV_LENGTH_BYTES, wrapped.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            requireWrapKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv),
        )
        return cipher.doFinal(ciphertext)
    }

    fun wrapKeyExists(): Boolean = findWrapKey() != null

    private fun findWrapKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun requireWrapKey(): SecretKey =
        findWrapKey() ?: throw WrapKeyUnavailableException()

    private fun getOrCreateWrapKey(): SecretKey {
        findWrapKey()?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            // ARCHITECTURE.md §9.1: workout continuity must not require biometrics.
            .setUserAuthenticationRequired(false)
            // ARCHITECTURE.md §9.1: biometric enrollment changes must NOT destroy the DB key,
            // so invalidatedByBiometricEnrollment is deliberately left at its false default.
            .build()
        // Correct JCA lookup: algorithm "AES" served BY provider "AndroidKeyStore"
        // (the provider registers KeyGenerator.AES — a single-argument getInstance
        // keyed on the provider name is not a valid lookup).
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    /** Distinguishes "wrap key gone/corrupt" from generic crypto failures for callers. */
    class WrapKeyUnavailableException : Exception(
        "The Android Keystore wrap key is unavailable (missing or corrupted).",
    )

    companion object {
        /** Approved Keystore alias for the database wrap key (ARCHITECTURE.md §9.1). */
        const val PRODUCTION_KEY_ALIAS = "liftlog_db_wrap_key"

        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LENGTH_BYTES = 12
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}