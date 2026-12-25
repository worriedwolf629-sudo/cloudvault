package com.cloudvault.app.data.remote.drive

import android.content.Context
import android.net.Uri
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.backend.RangeStreamCapable
import com.cloudvault.app.domain.backend.StorageBackend
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.ProviderHealthStatus
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GoogleDriveStorageBackend @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authManager: GoogleDriveAuthManager,
    private val driveClient: GoogleDriveRestClient,
) : StorageBackend, RangeStreamCapable {

    override val backendType: BackendType = BackendType.GOOGLE_DRIVE

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun upload(
        account: BackendAccountEntity,
        request: UploadRequest,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<UploadResult> = withContext(Dispatchers.IO) {
        runCatching {
            val accessToken = authManager.getFreshAccessToken(
                email = account.accountIdentifier,
                fallbackEncryptedToken = account.encryptedCredentials,
                authMode = account.authMode,
            ).getOrThrow()

            val resumeState = request.existingResumeState?.let {
                runCatching { json.decodeFromString<DriveUploadResumeState>(it) }.getOrNull()
            }

            val targetFolder = when {
                request.isThumbnail -> "CloudVault/thumbnails"
                request.isMetadataBackup -> "CloudVault/backups"
                else -> "CloudVault"
            }
            val folderId = resumeState?.folderId ?: driveClient.ensureAppFolder(accessToken, targetFolder)
            val sessionUri = resumeState?.sessionUri ?: driveClient.startResumableSession(
                accessToken = accessToken,
                fileName = request.fileName,
                mimeType = request.mimeType,
                totalBytes = request.sizeBytes,
                parentFolderId = folderId,
            )

            var offset = resumeState?.uploadedBytes ?: 0L
            onProgress(UploadProgress(offset, request.sizeBytes))

            val stream = openSourceStream(request)
                ?: throw IllegalStateException("Cannot open source stream for ${request.fileName}")

            var finalMeta: DriveFileMetadata? = null
            stream.use { input ->
                skipFully(input, offset)
                val buffer = ByteArray(GoogleDriveRestClient.CHUNK_SIZE_BYTES)
                while (offset < request.sizeBytes) {
                    val read = readFullChunk(input, buffer)
                    if (read <= 0) break
                    val chunk = if (read == buffer.size) buffer else buffer.copyOf(read)

                    when (
                        val outcome = driveClient.uploadChunk(
                            sessionUri = sessionUri,
                            mimeType = request.mimeType,
                            chunkBytes = chunk,
                            offsetBytes = offset,
                            totalBytes = request.sizeBytes,
                        )
                    ) {
                        is DriveChunkUploadOutcome.Incomplete -> {
                            offset = outcome.nextOffsetBytes
                            onProgress(UploadProgress(offset, request.sizeBytes))
                            request.onCheckpoint(
                                json.encodeToString(
                                    DriveUploadResumeState(
                                        sessionUri = sessionUri,
                                        uploadedBytes = offset,
                                        folderId = folderId,
                                    ),
                                ),
                            )
                        }
                        is DriveChunkUploadOutcome.Complete -> {
                            offset = request.sizeBytes
                            finalMeta = outcome.metadata
                            onProgress(UploadProgress(request.sizeBytes, request.sizeBytes))
                        }
                    }
                }
            }

            val uploaded = finalMeta
                ?: throw IllegalStateException("Drive upload ended before server confirmation")
            val verifiedSize = uploaded.size?.toLongOrNull() ?: request.sizeBytes

            UploadResult(
                remoteId = uploaded.id,
                remoteMetadata = json.encodeToString(uploaded),
                uploadedBytes = request.sizeBytes,
                verifiedRemoteSizeBytes = verifiedSize,
            )
        }
    }

    override suspend fun download(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        destination: File,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val accessToken = authManager.getFreshAccessToken(
                email = account.accountIdentifier,
                fallbackEncryptedToken = account.encryptedCredentials,
                authMode = account.authMode,
            ).getOrThrow()

            var latestDone = 0L
            var latestTotal = 0L
            val file = driveClient.downloadFile(
                accessToken = accessToken,
                fileId = remoteId,
                destination = destination,
                onProgress = { done, total ->
                    latestDone = done
                    latestTotal = total
                },
            )
            onProgress(UploadProgress(maxOf(latestDone, file.length()), maxOf(latestTotal, file.length())))
            file
        }
    }

    override suspend fun openRangeStream(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        byteRange: ByteRange?,
    ): Result<InputStream> = withContext(Dispatchers.IO) {
        runCatching {
            val accessToken = authManager.getFreshAccessToken(
                email = account.accountIdentifier,
                fallbackEncryptedToken = account.encryptedCredentials,
                authMode = account.authMode,
            ).getOrThrow()
            driveClient.openDownloadStream(accessToken, remoteId, byteRange)
        }
    }

    override suspend fun checkHealth(account: BackendAccountEntity): Result<ProviderHealthStatus> =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val quotaResult = getQuota(account)
            quotaResult.fold(
                onSuccess = { q ->
                    Result.success(
                        ProviderHealthStatus(
                            isHealthy = true,
                            status = AccountStatus.ACTIVE,
                            message = "Free: ${q.freeBytes / (1024 * 1024)} MB",
                            latencyMs = System.currentTimeMillis() - start,
                        ),
                    )
                },
                onFailure = { err ->
                    val status = when {
                        err is DriveApiException && err.isRateLimited -> AccountStatus.RATE_LIMITED
                        err is DriveApiException && err.isAuthExpired -> AccountStatus.AUTH_EXPIRED
                        err.message?.contains("authorization required", ignoreCase = true) == true -> AccountStatus.AUTH_EXPIRED
                        else -> AccountStatus.AUTH_EXPIRED
                    }
                    Result.success(
                        ProviderHealthStatus(
                            isHealthy = false,
                            status = status,
                            message = err.message,
                            latencyMs = System.currentTimeMillis() - start,
                        ),
                    )
                },
            )
        }

    override suspend fun delete(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val accessToken = authManager.getFreshAccessToken(
                email = account.accountIdentifier,
                fallbackEncryptedToken = account.encryptedCredentials,
                authMode = account.authMode,
            ).getOrThrow()
            driveClient.deleteFile(accessToken, remoteId)
        }
    }

    override suspend fun getQuota(account: BackendAccountEntity): Result<StorageQuota> = withContext(Dispatchers.IO) {
        runCatching {
            val accessToken = authManager.getFreshAccessToken(
                email = account.accountIdentifier,
                fallbackEncryptedToken = account.encryptedCredentials,
                authMode = account.authMode,
            ).getOrThrow()

            val about = driveClient.getAboutQuota(accessToken)
            val usage = about.storageQuota?.usage?.toLongOrNull() ?: account.usedBytes
            val limit = about.storageQuota?.limit?.toLongOrNull() ?: Long.MAX_VALUE
            StorageQuota(
                usedBytes = usage,
                totalBytes = limit,
                appUsedBytes = account.appUsedBytes,
                isUnlimited = limit == Long.MAX_VALUE,
            )
        }
    }

    private fun openSourceStream(request: UploadRequest): InputStream? {
        request.localPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.canRead()) return FileInputStream(f)
        }
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(request.contentUri))
        }.getOrNull()
    }

    private fun skipFully(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped <= 0L) {
                if (input.read() == -1) break
                remaining -= 1L
            } else {
                remaining -= skipped
            }
        }
    }

    private fun readFullChunk(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read == -1) break
            total += read
        }
        return total
    }
}
