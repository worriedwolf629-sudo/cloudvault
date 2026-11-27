package com.cloudvault.app.domain.backend

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deterministic in-memory [StorageBackend] used for unit tests and offline verification.
 */
@Singleton
class FakeStorageBackend @Inject constructor() : StorageBackend {

    override val backendType: BackendType = BackendType.FAKE

    data class StoredObject(
        val accountId: Long,
        val remoteId: String,
        val fileName: String,
        val bytes: ByteArray,
        val sizeBytes: Long,
        val sha256: String,
    )

    private val storedObjects = ConcurrentHashMap<String, StoredObject>()
    private val accountQuotas = ConcurrentHashMap<Long, StorageQuota>()

    var failNextUpload: Throwable? = null
    var failNextDownload: Throwable? = null
    var failNextDelete: Throwable? = null
    var failNextQuota: Throwable? = null
    var reportedRemoteSizeOverride: Long? = null

    fun setQuota(accountId: Long, quota: StorageQuota) {
        accountQuotas[accountId] = quota
    }

    fun putObject(accountId: Long, remoteId: String, bytes: ByteArray, sha256: String = "") {
        storedObjects[remoteId] = StoredObject(
            accountId = accountId,
            remoteId = remoteId,
            fileName = remoteId,
            bytes = bytes,
            sizeBytes = bytes.size.toLong(),
            sha256 = sha256,
        )
    }

    fun getObject(remoteId: String): StoredObject? = storedObjects[remoteId]

    fun clear() {
        storedObjects.clear()
        accountQuotas.clear()
        failNextUpload = null
        failNextDownload = null
        failNextDelete = null
        failNextQuota = null
        reportedRemoteSizeOverride = null
    }

    override suspend fun upload(
        account: BackendAccountEntity,
        request: UploadRequest,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<UploadResult> {
        failNextUpload?.let { err ->
            failNextUpload = null
            return Result.failure(err)
        }

        val payload = request.localPath?.let { path ->
            val file = File(path)
            if (file.exists()) file.readBytes() else ByteArray(0)
        } ?: ByteArray(0)

        val total = request.sizeBytes.coerceAtLeast(payload.size.toLong())
        if (total > 0L) {
            onProgress(UploadProgress(total / 2L, total))
        }
        val remoteId = "fake_${account.id}_${UUID.randomUUID()}"
        storedObjects[remoteId] = StoredObject(
            accountId = account.id,
            remoteId = remoteId,
            fileName = request.fileName,
            bytes = payload,
            sizeBytes = total,
            sha256 = request.sha256,
        )

        val currentQuota = accountQuotas[account.id] ?: StorageQuota(
            usedBytes = account.usedBytes,
            totalBytes = account.totalBytes,
            appUsedBytes = account.appUsedBytes,
            isUnlimited = account.totalBytes == Long.MAX_VALUE,
        )
        accountQuotas[account.id] = currentQuota.copy(
            usedBytes = currentQuota.usedBytes + total,
            appUsedBytes = currentQuota.appUsedBytes + total,
        )

        onProgress(UploadProgress(total, total))
        return Result.success(
            UploadResult(
                remoteId = remoteId,
                remoteMetadata = """{"backend":"FAKE","sha256":"${request.sha256}","sizeBytes":$total}""",
                uploadedBytes = total,
                verifiedRemoteSizeBytes = reportedRemoteSizeOverride ?: total,
            ),
        )
    }

    override suspend fun download(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        destination: File,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<File> {
        failNextDownload?.let { err ->
            failNextDownload = null
            return Result.failure(err)
        }
        val stored = storedObjects[remoteId]
            ?: return Result.failure(NoSuchElementException("Remote object not found: $remoteId"))
        destination.parentFile?.mkdirs()
        destination.writeBytes(stored.bytes)
        onProgress(UploadProgress(stored.sizeBytes, stored.sizeBytes))
        return Result.success(destination)
    }

    override suspend fun delete(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
    ): Result<Unit> {
        failNextDelete?.let { err ->
            failNextDelete = null
            return Result.failure(err)
        }
        val removed = storedObjects.remove(remoteId)
        if (removed != null) {
            val current = accountQuotas[account.id]
            if (current != null) {
                accountQuotas[account.id] = current.copy(
                    usedBytes = (current.usedBytes - removed.sizeBytes).coerceAtLeast(0L),
                    appUsedBytes = (current.appUsedBytes - removed.sizeBytes).coerceAtLeast(0L),
                )
            }
        }
        return Result.success(Unit)
    }

    override suspend fun getQuota(account: BackendAccountEntity): Result<StorageQuota> {
        failNextQuota?.let { err ->
            failNextQuota = null
            return Result.failure(err)
        }
        val quota = accountQuotas[account.id] ?: StorageQuota(
            usedBytes = account.usedBytes,
            totalBytes = account.totalBytes,
            appUsedBytes = account.appUsedBytes,
            isUnlimited = account.totalBytes == Long.MAX_VALUE,
        )
        return Result.success(quota)
    }
}

