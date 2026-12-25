package com.cloudvault.app.data.remote.telegram

import android.content.Context
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.backend.StorageProvider
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.MediaAssetMetadata
import com.cloudvault.app.domain.model.ProviderHealthStatus
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unified [StorageProvider] adapter for Telegram TDLib unlimited private-channel storage.
 */
@Singleton
class TelegramStorageAdapter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tdLib: TdLibClientManager,
    private val telegramBackend: TelegramStorageBackend,
    private val backendAccountDao: BackendAccountDao,
) : StorageProvider {

    override suspend fun authenticate(config: Map<String, String>): Result<Unit> = runCatching {
        val apiId = config["apiId"]?.toIntOrNull()
        val apiHash = config["apiHash"]?.trim()
        if (apiId != null && apiId > 0 && !apiHash.isNullOrBlank()) {
            tdLib.saveCustomApiCredentials(apiId, apiHash)
        }
        tdLib.ensureStarted()
    }

    override suspend fun getQuotaStatus(): Result<StorageQuota> {
        val account = getPrimaryAccount()
            ?: return Result.success(StorageQuota(usedBytes = 0L, totalBytes = Long.MAX_VALUE, isUnlimited = true))
        return telegramBackend.getQuota(account)
    }

    override suspend fun uploadStream(
        fileStream: InputStream,
        metadata: MediaAssetMetadata,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<UploadResult> {
        val account = getPrimaryAccount()
            ?: return Result.failure(IllegalStateException("Telegram account not connected"))
        val stagingDir = File(context.cacheDir, "tg_provider_staging").apply { mkdirs() }
        val tmpFile = File.createTempFile("tgp_", "_${metadata.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}", stagingDir)
        return try {
            fileStream.use { input -> tmpFile.outputStream().use { out -> input.copyTo(out) } }
            telegramBackend.upload(
                account = account,
                request = UploadRequest(
                    localFileId = metadata.localFileId,
                    contentUri = tmpFile.toURI().toString(),
                    localPath = tmpFile.absolutePath,
                    fileName = metadata.fileName,
                    mimeType = metadata.mimeType,
                    sizeBytes = tmpFile.length(),
                    sha256 = metadata.sha256,
                    existingResumeState = metadata.existingResumeState,
                    onCheckpoint = metadata.onCheckpoint,
                    isThumbnail = metadata.isThumbnail,
                    isMetadataBackup = metadata.isMetadataBackup,
                    encryptionIv = metadata.encryptionIv,
                    encryptionMetadata = metadata.encryptionMetadata,
                ),
                onProgress = onProgress,
            )
        } finally {
            tmpFile.delete()
        }
    }

    override suspend fun downloadStream(
        remoteFileId: String,
        byteRange: ByteRange?,
    ): Result<InputStream> {
        val account = getPrimaryAccount()
            ?: return Result.failure(IllegalStateException("Telegram account not connected"))
        return telegramBackend.openRangeStream(account, remoteFileId, null, byteRange)
    }

    override suspend fun deleteFile(remoteFileId: String): Result<Unit> {
        val account = getPrimaryAccount()
            ?: return Result.failure(IllegalStateException("Telegram account not connected"))
        return telegramBackend.delete(account, remoteFileId, null)
    }

    override suspend fun healthCheck(): Result<ProviderHealthStatus> {
        val account = getPrimaryAccount()
            ?: return Result.success(
                ProviderHealthStatus(
                    isHealthy = false,
                    status = com.cloudvault.app.domain.model.AccountStatus.AUTH_EXPIRED,
                    message = "No Telegram account configured",
                ),
            )
        return telegramBackend.checkHealth(account)
    }

    private suspend fun getPrimaryAccount(): BackendAccountEntity? {
        return backendAccountDao.getByType(BackendType.TELEGRAM)
            .firstOrNull { it.isEnabled && it.isAuthenticated }
    }
}
