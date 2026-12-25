package com.cloudvault.app.domain.backend

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.MediaAssetMetadata
import com.cloudvault.app.domain.model.ProviderHealthStatus
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Unified VFS provider interface supporting authentication, quota inspection,
 * streaming uploads/downloads with HTTP/chunk byte ranges, deletion, and health checks.
 */
interface StorageProvider {
    suspend fun authenticate(config: Map<String, String>): Result<Unit>

    suspend fun getQuotaStatus(): Result<StorageQuota>

    suspend fun uploadStream(
        fileStream: InputStream,
        metadata: MediaAssetMetadata,
        onProgress: suspend (UploadProgress) -> Unit = {},
    ): Result<UploadResult>

    suspend fun downloadStream(
        remoteFileId: String,
        byteRange: ByteRange? = null,
    ): Result<InputStream>

    suspend fun deleteFile(remoteFileId: String): Result<Unit>

    suspend fun healthCheck(): Result<ProviderHealthStatus>
}

/**
 * Optional capability implemented by [StorageBackend] instances that support native byte-range
 * streaming without downloading the full object into memory/disk first.
 */
interface RangeStreamCapable {
    suspend fun openRangeStream(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        byteRange: ByteRange?,
    ): Result<InputStream>

    suspend fun checkHealth(
        account: BackendAccountEntity,
    ): Result<ProviderHealthStatus>
}

/**
 * Bridges any existing [StorageBackend] + [BackendAccountEntity] into the unified [StorageProvider] contract.
 */
class StorageBackendProviderAdapter(
    private val backend: StorageBackend,
    private val accountProvider: suspend () -> BackendAccountEntity,
    private val tempDir: File,
    private val onAuthenticate: (suspend (Map<String, String>) -> Result<Unit>)? = null,
) : StorageProvider {

    override suspend fun authenticate(config: Map<String, String>): Result<Unit> {
        return onAuthenticate?.invoke(config)
            ?: Result.success(Unit)
    }

    override suspend fun getQuotaStatus(): Result<StorageQuota> {
        val account = accountProvider()
        return backend.getQuota(account)
    }

    override suspend fun uploadStream(
        fileStream: InputStream,
        metadata: MediaAssetMetadata,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<UploadResult> {
        val account = accountProvider()
        tempDir.mkdirs()
        val stagedFile = if (!metadata.localPath.isNullOrBlank() && File(metadata.localPath).exists()) {
            null
        } else {
            File.createTempFile("vfs_up_", "_${metadata.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}", tempDir).also { tmp ->
                fileStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
            }
        }
        return try {
            val request = UploadRequest(
                localFileId = metadata.localFileId,
                contentUri = stagedFile?.toURI()?.toString() ?: metadata.contentUri,
                localPath = stagedFile?.absolutePath ?: metadata.localPath,
                fileName = metadata.fileName,
                mimeType = metadata.mimeType,
                sizeBytes = stagedFile?.length() ?: metadata.sizeBytes,
                sha256 = metadata.sha256,
                existingResumeState = metadata.existingResumeState,
                onCheckpoint = metadata.onCheckpoint,
                isThumbnail = metadata.isThumbnail,
                isMetadataBackup = metadata.isMetadataBackup,
                encryptionIv = metadata.encryptionIv,
                encryptionMetadata = metadata.encryptionMetadata,
            )
            backend.upload(account, request, onProgress)
        } finally {
            stagedFile?.delete()
        }
    }

    override suspend fun downloadStream(
        remoteFileId: String,
        byteRange: ByteRange?,
    ): Result<InputStream> {
        val account = accountProvider()
        if (backend is RangeStreamCapable) {
            return backend.openRangeStream(account, remoteFileId, null, byteRange)
        }
        tempDir.mkdirs()
        val target = File.createTempFile("vfs_dl_", ".bin", tempDir)
        return backend.download(account, remoteFileId, null, target).map { file ->
            openRangedDeletingStream(file, byteRange)
        }
    }

    override suspend fun deleteFile(remoteFileId: String): Result<Unit> {
        val account = accountProvider()
        return backend.delete(account, remoteFileId, null)
    }

    override suspend fun healthCheck(): Result<ProviderHealthStatus> {
        val start = System.currentTimeMillis()
        val account = accountProvider()
        if (backend is RangeStreamCapable) {
            return backend.checkHealth(account)
        }
        return backend.getQuota(account).fold(
            onSuccess = {
                Result.success(
                    ProviderHealthStatus(
                        isHealthy = account.isEnabled && account.isAuthenticated,
                        status = account.status,
                        message = "Quota check succeeded",
                        latencyMs = System.currentTimeMillis() - start,
                    ),
                )
            },
            onFailure = { err ->
                val inferredStatus = when {
                    err.message?.contains("401") == true || err.message?.contains("auth", ignoreCase = true) == true -> AccountStatus.AUTH_EXPIRED
                    err.message?.contains("429") == true || err.message?.contains("FLOOD_WAIT", ignoreCase = true) == true -> AccountStatus.RATE_LIMITED
                    else -> account.status
                }
                Result.success(
                    ProviderHealthStatus(
                        isHealthy = false,
                        status = inferredStatus,
                        message = err.message,
                        latencyMs = System.currentTimeMillis() - start,
                    ),
                )
            },
        )
    }

    private fun openRangedDeletingStream(file: File, byteRange: ByteRange?): InputStream {
        if (byteRange == null) {
            return object : FileInputStream(file) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        file.delete()
                    }
                }
            }
        }
        val raf = RandomAccessFile(file, "r")
        raf.seek(byteRange.start.coerceAtMost(file.length()))
        val maxBytes = byteRange.endInclusive?.let { (it - byteRange.start + 1L).coerceAtLeast(0L) } ?: Long.MAX_VALUE
        var remaining = maxBytes
        return object : InputStream() {
            override fun read(): Int {
                if (remaining <= 0L) return -1
                val b = raf.read()
                if (b != -1) remaining--
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0L) return -1
                val toRead = minOf(len.toLong(), remaining).toInt()
                val n = raf.read(b, off, toRead)
                if (n > 0) remaining -= n.toLong()
                return n
            }

            override fun close() {
                try {
                    raf.close()
                } finally {
                    file.delete()
                }
            }
        }
    }
}
