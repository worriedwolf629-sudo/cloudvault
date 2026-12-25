package com.cloudvault.app.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.cloudvault.app.domain.model.ByteRange
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InputStream

/**
 * Media3 [DataSource] that streams bytes on demand via HTTP/provider byte-range requests
 * for smooth video seeking against pooled Google Drive accounts.
 */
@UnstableApi
class CloudRangeDataSource(
    private val totalSizeBytes: Long,
    private val openStream: suspend (ByteRange) -> Result<InputStream>,
) : BaseDataSource(/* isNetwork = */ true) {

    private var activeStream: InputStream? = null
    private var bytesRemaining: Long = 0L
    private var openedUri: Uri? = null
    private var isOpened = false

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        openedUri = dataSpec.uri
        val start = dataSpec.position.coerceAtLeast(0L)
        val endInclusive = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            start + dataSpec.length - 1L
        } else {
            totalSizeBytes.takeIf { it > 0L }?.let { it - 1L }
        }
        val range = ByteRange(start = start, endInclusive = endInclusive)
        val stream = runBlocking { openStream(range) }
            .getOrElse { err -> throw IOException("Cloud range stream open failed: ${err.message}", err) }
        activeStream = stream

        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            totalSizeBytes > 0L -> (totalSizeBytes - start).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
        isOpened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val stream = activeStream ?: throw IOException("Stream not open")
        val maxRead = if (bytesRemaining == C.LENGTH_UNSET.toLong()) {
            length
        } else {
            minOf(length.toLong(), bytesRemaining).toInt()
        }
        val read = stream.read(buffer, offset, maxRead)
        if (read == -1) return C.RESULT_END_OF_INPUT
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= read.toLong()
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = openedUri

    override fun close() {
        openedUri = null
        try {
            activeStream?.close()
        } finally {
            activeStream = null
            if (isOpened) {
                isOpened = false
                transferEnded()
            }
        }
    }

    class Factory(
        private val totalSizeBytes: Long,
        private val openStream: suspend (ByteRange) -> Result<InputStream>,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = CloudRangeDataSource(totalSizeBytes, openStream)
    }
}
