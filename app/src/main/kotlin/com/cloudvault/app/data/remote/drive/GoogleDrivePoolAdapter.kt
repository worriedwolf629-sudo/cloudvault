package com.cloudvault.app.data.remote.drive

import android.content.Context
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.backend.StorageProvider
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.MediaAssetMetadata
import com.cloudvault.app.domain.model.ProviderHealthStatus
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import com.cloudvault.app.domain.router.HybridStorageRouter
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Virtual File System (VFS) pool presenting N linked Google Drive accounts as a single
 * unified [StorageProvider] with max-free-space routing, combined quota reporting,
 * and HTTP Range streaming downloads.
 */
@Singleton
class GoogleDrivePoolAdapter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backendAccountDao: BackendAccountDao,
    private val driveBackend: GoogleDriveStorageBackend,
    private val hybridStorageRouter: HybridStorageRouter,
    private val authManager: GoogleDriveAuthManager,
) : StorageProvider {

    override suspend fun authenticate(config: Map<String, String>): Result<Unit> = runCatching {
        val email = config["email"]?.trim().orEmpty()
        val refreshToken = config["refreshToken"]?.trim().orEmpty()
        val clientId = config["clientId"]?.trim().orEmpty()
        val clientSecret = config["clientSecret"]?.trim().orEmpty()
        require(email.isNotBlank() && refreshToken.isNotBlank()) {
            "email and refreshToken are required for BYO Google Drive authentication"
        }

        val encrypted = authManager.encryptByoRefreshCredentials(
            clientId = clientId,
            clientSecret = clientSecret,
            refreshToken = refreshToken,
        )
        val existing = backendAccountDao.getByType(BackendType.GOOGLE_DRIVE)
            .firstOrNull { it.accountIdentifier.equals(email, ignoreCase = true) }
        val nextPriority = (backendAccountDao.getAll().maxOfOrNull { it.priority } ?: -1) + 1
        val account = existing?.copy(
            encryptedCredentials = encrypted,
            isAuthenticated = true,
            isEnabled = true,
            status = AccountStatus.ACTIVE,
            rateLimitedUntilMillis = null,
            authMode = BackendAccountEntity.AUTH_MODE_BYO_REFRESH_TOKEN,
        ) ?: BackendAccountEntity(
            backendType = BackendType.GOOGLE_DRIVE,
            displayName = config["displayName"]?.takeIf { it.isNotBlank() } ?: email,
            accountIdentifier = email,
            priority = nextPriority,
            isEnabled = true,
            isAuthenticated = true,
            capBytes = BackendAccountEntity.DEFAULT_DRIVE_CAP_BYTES,
            totalBytes = 15L * 1024L * 1024L * 1024L,
            encryptedCredentials = encrypted,
            status = AccountStatus.ACTIVE,
            authMode = BackendAccountEntity.AUTH_MODE_BYO_REFRESH_TOKEN,
        )
        backendAccountDao.upsert(account)
    }

    override suspend fun getQuotaStatus(): Result<StorageQuota> = runCatching {
        val accounts = backendAccountDao.getByType(BackendType.GOOGLE_DRIVE)
        val summary = hybridStorageRouter.computeDrivePoolSummary(accounts)
        val appUsed = accounts.sumOf { it.appUsedBytes }
        StorageQuota(
            usedBytes = summary.usedBytes,
            totalBytes = summary.effectiveCapBytes.takeIf { it > 0L } ?: summary.totalBytes,
            appUsedBytes = appUsed,
            isUnlimited = false,
        )
    }

    override suspend fun uploadStream(
        fileStream: InputStream,
        metadata: MediaAssetMetadata,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<UploadResult> {
        val accounts = backendAccountDao.getByType(BackendType.GOOGLE_DRIVE)
        val best = accounts
            .filter { it.isEnabled && it.isAuthenticated && it.status == AccountStatus.ACTIVE }
            .maxByOrNull { account ->
                val cap = account.capBytes ?: account.totalBytes
                (minOf(cap, account.totalBytes) - maxOf(account.usedBytes, account.appUsedBytes)).coerceAtLeast(0L)
            }
            ?: return Result.failure(IllegalStateException("No healthy Google Drive accounts in pool"))

        val stagingDir = File(context.cacheDir, "drive_pool_staging").apply { mkdirs() }
        val tmpFile = File.createTempFile("pool_", "_${metadata.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")}", stagingDir)
        return try {
            fileStream.use { input -> tmpFile.outputStream().use { out -> input.copyTo(out) } }
            val result = driveBackend.upload(
                account = best,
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
            result.map { uploaded ->
                backendAccountDao.incrementUsage(best.id, uploaded.uploadedBytes)
                uploaded.copy(remoteId = "${best.id}:${uploaded.remoteId}")
            }
        } finally {
            tmpFile.delete()
        }
    }

    override suspend fun downloadStream(
        remoteFileId: String,
        byteRange: ByteRange?,
    ): Result<InputStream> {
        val (account, fileId) = resolveAccountAndFileId(remoteFileId)
            ?: return Result.failure(NoSuchElementException("No Drive account found for $remoteFileId"))
        return driveBackend.openRangeStream(account, fileId, null, byteRange)
    }

    override suspend fun deleteFile(remoteFileId: String): Result<Unit> {
        val (account, fileId) = resolveAccountAndFileId(remoteFileId)
            ?: return Result.failure(NoSuchElementException("No Drive account found for $remoteFileId"))
        return driveBackend.delete(account, fileId, null)
    }

    override suspend fun healthCheck(): Result<ProviderHealthStatus> = runCatching {
        val start = System.currentTimeMillis()
        val accounts = backendAccountDao.getByType(BackendType.GOOGLE_DRIVE)
        if (accounts.isEmpty()) {
            return@runCatching ProviderHealthStatus(
                isHealthy = false,
                status = AccountStatus.AUTH_EXPIRED,
                message = "No Google Drive accounts linked",
            )
        }
        var healthyCount = 0
        for (acc in accounts) {
            val status = driveBackend.checkHealth(acc).getOrNull()
            if (status != null) {
                if (status.isHealthy) healthyCount++
                val rateLimitUntil = if (status.status == AccountStatus.RATE_LIMITED) {
                    System.currentTimeMillis() + 5 * 60_000L
                } else {
                    null
                }
                backendAccountDao.updateStatus(acc.id, status.status, rateLimitUntil)
            }
        }
        ProviderHealthStatus(
            isHealthy = healthyCount > 0,
            status = if (healthyCount > 0) AccountStatus.ACTIVE else AccountStatus.AUTH_EXPIRED,
            message = "$healthyCount/${accounts.size} Drive accounts healthy",
            latencyMs = System.currentTimeMillis() - start,
        )
    }

    private suspend fun resolveAccountAndFileId(compositeRef: String): Pair<BackendAccountEntity, String>? {
        val parts = compositeRef.split(":", limit = 2)
        return if (parts.size == 2 && parts[0].toLongOrNull() != null) {
            val acc = backendAccountDao.getById(parts[0].toLong()) ?: return null
            acc to parts[1]
        } else {
            val fallback = backendAccountDao.getByType(BackendType.GOOGLE_DRIVE).firstOrNull() ?: return null
            fallback to compositeRef
        }
    }
}
