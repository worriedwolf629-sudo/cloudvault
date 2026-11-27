package com.cloudvault.app.data.remote.telegram

import com.cloudvault.app.util.Sha256Hasher
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class FileSliceSpec(
    val partIndex: Int,
    val totalParts: Int,
    val offsetBytes: Long,
    val lengthBytes: Long,
)

@Singleton
class FileChunker @Inject constructor() {

    fun computeSlices(totalBytes: Long, maxPartBytes: Long = DEFAULT_PART_LIMIT_BYTES): List<FileSliceSpec> {
        require(totalBytes >= 0L) { "totalBytes must be >= 0" }
        require(maxPartBytes > 0L) { "maxPartBytes must be > 0" }
        if (totalBytes == 0L) {
            return listOf(FileSliceSpec(partIndex = 0, totalParts = 1, offsetBytes = 0L, lengthBytes = 0L))
        }

        val totalParts = ((totalBytes + maxPartBytes - 1L) / maxPartBytes).toInt()
        val slices = ArrayList<FileSliceSpec>(totalParts)
        var offset = 0L
        for (i in 0 until totalParts) {
            val len = minOf(maxPartBytes, totalBytes - offset)
            slices += FileSliceSpec(
                partIndex = i,
                totalParts = totalParts,
                offsetBytes = offset,
                lengthBytes = len,
            )
            offset += len
        }
        return slices
    }

    fun writePartToTempFile(
        sourceStream: InputStream,
        offsetBytes: Long,
        lengthBytes: Long,
        destinationFile: File,
    ): String {
        destinationFile.parentFile?.mkdirs()
        var skipped = 0L
        while (skipped < offsetBytes) {
            val step = sourceStream.skip(offsetBytes - skipped)
            if (step <= 0L) {
                if (sourceStream.read() == -1) break
                skipped += 1L
            } else {
                skipped += step
            }
        }

        val buffer = ByteArray(64 * 1024)
        var remaining = lengthBytes
        FileOutputStream(destinationFile).use { out ->
            while (remaining > 0L) {
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = sourceStream.read(buffer, 0, toRead)
                if (read <= 0) break
                out.write(buffer, 0, read)
                remaining -= read.toLong()
            }
        }
        return Sha256Hasher.hash(destinationFile)
    }

    fun reassembleParts(parts: List<File>, destination: File): String {
        destination.parentFile?.mkdirs()
        val buffer = ByteArray(64 * 1024)
        FileOutputStream(destination).use { out ->
            for (part in parts) {
                FileInputStream(part).use { input ->
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        if (read > 0) out.write(buffer, 0, read)
                    }
                }
            }
        }
        return Sha256Hasher.hash(destination)
    }

    companion object {
        // Stay safely below Telegram's 2 GB (2,000,000,000 byte) per-document limit.
        const val DEFAULT_PART_LIMIT_BYTES: Long = 1_900L * 1024L * 1024L
    }
}

