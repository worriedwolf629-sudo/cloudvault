package com.cloudvault.app.data.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.AEADBadTagException

class PayloadCryptoEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun multiChunkRoundTrip_preservesExactBytes() {
        val key = ByteArray(32) { (it * 7 + 1).toByte() }
        val engine = PayloadCryptoEngine { key }

        // 2.5 chunks of 4096 bytes each to exercise full + partial trailing chunks
        val original = ByteArray(4096 * 2 + 1337) { (it % 251).toByte() }
        val src = tempFolder.newFile("plain.bin").apply { writeBytes(original) }
        val enc = tempFolder.newFile("enc.bin")
        val dec = tempFolder.newFile("dec.bin")

        val meta = engine.encryptFile(src, enc, chunkSizeBytes = 4096)
        assertEquals(original.size.toLong(), meta.originalSizeBytes)
        assertEquals(enc.length(), meta.encryptedSizeBytes)
        assertTrue(meta.encryptedSizeBytes > meta.originalSizeBytes)

        val encoded = engine.encodeMetadata(meta)
        engine.decryptFile(enc, dec, encoded)
        assertArrayEquals(original, dec.readBytes())
    }

    @Test(expected = AEADBadTagException::class)
    fun tamperedCiphertext_failsGcmAuthenticationTag() {
        val key = ByteArray(32) { (it + 5).toByte() }
        val engine = PayloadCryptoEngine { key }

        val src = tempFolder.newFile("src.bin").apply { writeBytes("important-integrity-data".toByteArray()) }
        val enc = tempFolder.newFile("tamper.enc")
        val dec = tempFolder.newFile("tamper.dec")

        val meta = engine.encryptFile(src, enc, chunkSizeBytes = 1024)
        val bytes = enc.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0x01).toByte()
        enc.writeBytes(bytes)

        engine.decryptFile(enc, dec, engine.encodeMetadata(meta))
    }

    @Test
    fun encryptedRangeForPlaintextRange_mapsChunksAndClampsEnd() {
        val engine = PayloadCryptoEngine { ByteArray(32) }
        val meta = FileEncryptionMetadata(
            chunkSizeBytes = 100,
            baseNonceB64 = "AAAAAAAAAAAAAAAA",
            originalSizeBytes = 250L,
            encryptedSizeBytes = (120L + 120L + 70L), // 2 full chunks (4+100+16=120) + 1 partial (4+50+16=70)
        )

        val (start0, end0) = engine.encryptedRangeForPlaintextRange(meta, 10L, 90L)
        assertEquals(0L, start0)
        assertEquals(119L, end0)

        val (start1, end1) = engine.encryptedRangeForPlaintextRange(meta, 100L, 249L)
        assertEquals(120L, start1)
        assertEquals(309L, end1)
    }
}
