package com.cloudvault.app.data.security

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class FileEncryptionMetadata(
    val algorithm: String = "AES-256-GCM-CHUNKED",
    val version: Int = 1,
    val chunkSizeBytes: Int = PayloadCryptoEngine.DEFAULT_CHUNK_SIZE_BYTES,
    val baseNonceB64: String,
    val originalSizeBytes: Long,
    val encryptedSizeBytes: Long,
)

/**
 * Pure JVM-testable chunked AES-256-GCM encryption engine.
 * Each plaintext chunk of [chunkSizeBytes] is encrypted independently with a unique 96-bit nonce
 * derived from `baseNonce XOR chunkIndex` (big-endian in last 8 bytes), allowing random-access
 * chunk decryption for streaming/range playback without loading the entire file into memory.
 */
class PayloadCryptoEngine(
    private val keyProvider: () -> ByteArray,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun encryptFile(source: File, destination: File, chunkSizeBytes: Int = DEFAULT_CHUNK_SIZE_BYTES): FileEncryptionMetadata {
        FileInputStream(source).use { input ->
            destination.parentFile?.mkdirs()
            FileOutputStream(destination).use { out ->
                return encryptStream(input, out, source.length(), chunkSizeBytes)
            }
        }
    }

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        originalSizeBytes: Long,
        chunkSizeBytes: Int = DEFAULT_CHUNK_SIZE_BYTES,
    ): FileEncryptionMetadata {
        val key = SecretKeySpec(validateKey(keyProvider()), "AES")
        val baseNonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val baseNonceB64 = Base64.getEncoder().encodeToString(baseNonce)

        val buffer = ByteArray(chunkSizeBytes)
        var chunkIndex = 0L
        var totalEncrypted = 0L

        while (true) {
            val read = readUpTo(input, buffer)
            if (read <= 0) break

            val chunkPlain = if (read == buffer.size) buffer else buffer.copyOf(read)
            val nonce = deriveChunkNonce(baseNonce, chunkIndex)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            val aad = ByteBuffer.allocate(8).putLong(chunkIndex).array()
            cipher.updateAAD(aad)
            val encryptedChunk = cipher.doFinal(chunkPlain)

            val lengthPrefix = ByteBuffer.allocate(4).putInt(encryptedChunk.size).array()
            output.write(lengthPrefix)
            output.write(encryptedChunk)
            totalEncrypted += 4L + encryptedChunk.size.toLong()
            chunkIndex++
        }

        return FileEncryptionMetadata(
            chunkSizeBytes = chunkSizeBytes,
            baseNonceB64 = baseNonceB64,
            originalSizeBytes = originalSizeBytes,
            encryptedSizeBytes = totalEncrypted,
        )
    }

    fun decryptFile(source: File, destination: File, metadataJson: String): File {
        val meta = json.decodeFromString<FileEncryptionMetadata>(metadataJson)
        FileInputStream(source).use { input ->
            destination.parentFile?.mkdirs()
            FileOutputStream(destination).use { out ->
                decryptStream(input, out, meta)
            }
        }
        return destination
    }

    fun decryptStream(input: InputStream, output: OutputStream, metadata: FileEncryptionMetadata) {
        val key = SecretKeySpec(validateKey(keyProvider()), "AES")
        val baseNonce = Base64.getDecoder().decode(metadata.baseNonceB64)
        val lengthBuf = ByteArray(4)
        var chunkIndex = 0L

        while (true) {
            val headerRead = readExactOrEof(input, lengthBuf)
            if (headerRead == 0) break
            if (headerRead != 4) {
                throw IllegalStateException("Corrupted encrypted stream: truncated chunk header")
            }
            val encryptedLen = ByteBuffer.wrap(lengthBuf).int
            require(encryptedLen >= GCM_TAG_BYTES && encryptedLen <= metadata.chunkSizeBytes + GCM_TAG_BYTES) {
                "Invalid encrypted chunk size: $encryptedLen"
            }

            val encryptedChunk = ByteArray(encryptedLen)
            val bodyRead = readExactOrEof(input, encryptedChunk)
            if (bodyRead != encryptedLen) {
                throw IllegalStateException("Corrupted encrypted stream: truncated chunk body")
            }

            val nonce = deriveChunkNonce(baseNonce, chunkIndex)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            val aad = ByteBuffer.allocate(8).putLong(chunkIndex).array()
            cipher.updateAAD(aad)
            val plainChunk = cipher.doFinal(encryptedChunk)
            output.write(plainChunk)
            chunkIndex++
        }
    }

    fun encodeMetadata(metadata: FileEncryptionMetadata): String = json.encodeToString(metadata)

    fun decodeMetadata(metadataJson: String): FileEncryptionMetadata = json.decodeFromString(metadataJson)

    /**
     * Computes which encrypted chunk byte range corresponds to a plaintext byte range,
     * enabling seekable streaming decryption for Media3 ExoPlayer.
     */
    fun encryptedRangeForPlaintextRange(
        metadata: FileEncryptionMetadata,
        plainStart: Long,
        plainEndInclusive: Long,
    ): Pair<Long, Long> {
        val chunkPlain = metadata.chunkSizeBytes.toLong()
        val chunkEncFull = 4L + chunkPlain + GCM_TAG_BYTES.toLong()
        val startChunk = (plainStart / chunkPlain).coerceAtLeast(0L)
        val endChunk = (plainEndInclusive / chunkPlain).coerceAtLeast(startChunk)
        val encStart = startChunk * chunkEncFull
        val encEnd = ((endChunk + 1L) * chunkEncFull - 1L).coerceAtMost(metadata.encryptedSizeBytes - 1L)
        return encStart to encEnd
    }

    fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        require(baseNonce.size == NONCE_BYTES) { "Base nonce must be $NONCE_BYTES bytes" }
        val out = baseNonce.copyOf()
        val indexBytes = ByteBuffer.allocate(8).putLong(chunkIndex).array()
        for (i in 0 until 8) {
            out[NONCE_BYTES - 8 + i] = (out[NONCE_BYTES - 8 + i].toInt() xor indexBytes[i].toInt()).toByte()
        }
        return out
    }

    private fun validateKey(raw: ByteArray): ByteArray {
        require(raw.size == 32) { "AES-256-GCM requires a 32-byte key (got ${raw.size})" }
        return raw
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n == -1) break
            total += n
        }
        return total
    }

    private fun readExactOrEof(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n == -1) return total
            total += n
        }
        return total
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE_BYTES = 1024 * 1024 // 1 MiB chunks for seekable streaming
        private const val NONCE_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
