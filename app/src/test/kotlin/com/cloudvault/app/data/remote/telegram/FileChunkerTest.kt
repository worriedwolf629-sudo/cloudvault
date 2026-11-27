package com.cloudvault.app.data.remote.telegram

import com.cloudvault.app.util.BackoffPolicy
import com.cloudvault.app.util.Sha256Hasher
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class FileChunkerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val chunker = FileChunker()

    @Test
    fun splitAndReassemble_preservesExactBytesAndSha256() {
        val original = ByteArray(1024 * 10 + 137) { idx -> (idx % 251).toByte() }
        val originalSha = Sha256Hasher.hash(ByteArrayInputStream(original))

        val slices = chunker.computeSlices(totalBytes = original.size.toLong(), maxPartBytes = 4096L)
        assertEquals(3, slices.size)
        assertEquals(4096L, slices[0].lengthBytes)
        assertEquals(4096L, slices[1].lengthBytes)
        assertEquals((1024 * 10 + 137 - 8192).toLong(), slices[2].lengthBytes)

        val partFiles = slices.map { slice ->
            val partFile = File(tempFolder.root, "part_${slice.partIndex}.bin")
            chunker.writePartToTempFile(
                sourceStream = ByteArrayInputStream(original),
                offsetBytes = slice.offsetBytes,
                lengthBytes = slice.lengthBytes,
                destinationFile = partFile,
            )
            partFile
        }

        val reassembled = File(tempFolder.root, "reassembled.bin")
        val reassembledSha = chunker.reassembleParts(partFiles, reassembled)

        assertEquals(originalSha, reassembledSha)
        assertArrayEquals(original, reassembled.readBytes())
    }

    @Test
    fun splitManifest_serializesAndDeserializesCleanly() {
        val manifest = SplitManifest(
            originalFileName = "big_video.mp4",
            mimeType = "video/mp4",
            totalSizeBytes = 3_000_000_000L,
            sha256 = "deadbeef",
            channelId = -1001234567890L,
            parts = listOf(
                SplitPart(0, 2, 0L, 1_992_294_400L, "p0", 101L, "rf0"),
                SplitPart(1, 2, 1_992_294_400L, 1_007_705_600L, "p1", 102L, "rf1"),
            ),
        )

        val encoded = Json.encodeToString(manifest)
        val decoded = Json.decodeFromString<SplitManifest>(encoded)
        assertEquals(manifest, decoded)
    }

    @Test
    fun backoffPolicy_respectsFloodWaitSeconds() {
        val delayMs = BackoffPolicy.computeDelayMs(
            attempt = 0,
            errorMessage = "TDLib error 429: Too Many Requests: FLOOD_WAIT_12",
        )
        assertEquals(13_000L, delayMs)
    }
}

