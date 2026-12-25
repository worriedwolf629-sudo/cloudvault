package com.cloudvault.app.data.security

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the 256-bit Data Encryption Key (DEK) for optional zero-knowledge AES-256-GCM file encryption.
 * The DEK is stored wrapped by Android Keystore via [CryptoManager].
 */
@Singleton
class PayloadKeyStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: CryptoManager,
) {
    private val keyFile: File by lazy {
        File(context.filesDir, "cloudvault_dek_v1.enc")
    }

    val engine: PayloadCryptoEngine by lazy {
        PayloadCryptoEngine(keyProvider = { getOrCreateDek() })
    }

    @Synchronized
    fun getOrCreateDek(): ByteArray {
        if (keyFile.exists()) {
            val b64 = runCatching { cryptoManager.decrypt(keyFile.readText()) }.getOrNull()
            if (!b64.isNullOrBlank()) {
                val decoded = runCatching { Base64.getDecoder().decode(b64) }.getOrNull()
                if (decoded != null && decoded.size == 32) return decoded
            }
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        saveDek(raw)
        return raw
    }

    @Synchronized
    fun deriveAndSaveFromPassphrase(passphrase: String, saltBase64: String? = null): String {
        val salt = saltBase64?.let { Base64.getDecoder().decode(it) }
            ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
        val derived = deriveKeyBytes(passphrase, salt)
        saveDek(derived)
        return Base64.getEncoder().encodeToString(salt)
    }

    @Synchronized
    fun setDekBytes(raw: ByteArray) {
        require(raw.size == 32) { "Key must be 32 bytes (AES-256)" }
        saveDek(raw)
    }

    fun exportDekBase64(): String = Base64.getEncoder().encodeToString(getOrCreateDek())

    fun importDekBase64(b64: String) {
        val raw = Base64.getDecoder().decode(b64.trim())
        require(raw.size == 32) { "Key must decode to 32 bytes (AES-256)" }
        saveDek(raw)
    }

    private fun saveDek(raw: ByteArray) {
        val b64 = Base64.getEncoder().encodeToString(raw)
        keyFile.writeText(cryptoManager.encrypt(b64))
    }

    companion object {
        private const val PBKDF2_ITERATIONS = 120_000

        fun deriveKeyBytes(passphrase: String, salt: ByteArray): ByteArray {
            require(passphrase.length >= 6) { "Password must be at least 6 characters" }
            val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        }

        fun deriveKeyBytes(passphrase: String, saltBase64: String): ByteArray {
            val salt = Base64.getDecoder().decode(saltBase64.trim())
            return deriveKeyBytes(passphrase, salt)
        }
    }
}
