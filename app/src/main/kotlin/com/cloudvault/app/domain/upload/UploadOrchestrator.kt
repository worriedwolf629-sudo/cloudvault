package com.cloudvault.app.domain.upload

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.router.FolderRouteResolver
import com.cloudvault.app.domain.router.StorageRouter
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

data class UploadRunSummary(
    val attempted: Int,
    val succeeded: Int,
    val failed: Int,
    val skippedPaused: Boolean = false,
)

@Singleton
class UploadOrchestrator @Inject constructor(
    private val fileRecordDao: FileRecordDao,
    private val backendAccountDao: BackendAccountDao,
    private val folderRouteDao: FolderRouteDao,
    private val backendRegistry: BackendRegistry,
    private val storageRouter: StorageRouter,
    private val folderRouteResolver: FolderRouteResolver,
    private val appPreferences: AppPreferences,
) {
    suspend fun syncAccountQuotas(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val accounts = backendAccountDao.getAll()
        for (account in accounts) {
            if (!account.isEnabled || !account.isAuthenticated) continue
            val lastSync = account.lastQuotaSyncAt ?: 0L
            if (!force && now - lastSync < QUOTA_REFRESH_INTERVAL_MS) continue

            val backend = backendRegistry.getOrNull(account.backendType) ?: continue
            backend.getQuota(account).onSuccess { quota ->
                backendAccountDao.updateQuota(
                    id = account.id,
                    usedBytes = quota.usedBytes,
                    totalBytes = quota.totalBytes,
                    appUsedBytes = account.appUsedBytes,
                    syncedAt = now,
                )
            }
        }
    }

    suspend fun processPendingUploads(
        onItemProgress: suspend (fileName: String, index: Int, total: Int, bytesDone: Long, totalBytes: Long) -> Unit = { _, _, _, _, _ -> },
    ): UploadRunSummary {
        val settings = appPreferences.settings.first()
        if (settings.pauseAllUploads) {
            return UploadRunSummary(attempted = 0, succeeded = 0, failed = 0, skippedPaused = true)
        }

        val queue = fileRecordDao.getPendingOrFailed()
        if (queue.isEmpty()) {
            return UploadRunSummary(attempted = 0, succeeded = 0, failed = 0)
        }

        syncAccountQuotas(force = false)

        val routes = folderRouteDao.getAll()
        var succeeded = 0
        var failed = 0

        queue.forEachIndexed { idx, record ->
            val accounts = backendAccountDao.getAll()
            val matchedRoute = folderRouteResolver.resolveMatchingRoute(
                routes = routes,
                bucketName = record.bucketName,
                relativePath = record.relativePath,
                localPath = record.localPath,
            )

            val destination = storageRouter.selectDestination(
                accounts = accounts,
                fileSizeBytes = record.sizeBytes,
                strategy = settings.routingStrategy,
                preferredAccountId = record.targetAccountId ?: matchedRoute?.preferredAccountId,
                preferredBackendType = matchedRoute?.preferredBackendType,
                requireAuthenticated = true,
            )

            if (destination == null) {
                fileRecordDao.markFailed(record.id, "No eligible storage backend with enough capacity under cap")
                failed++
                return@forEachIndexed
            }

            fileRecordDao.updateProgress(record.id, FileStatus.UPLOADING, record.bytesUploaded)
            val backend = backendRegistry.get(destination.backendType)

            val result = backend.upload(
                account = destination,
                request = UploadRequest(
                    localFileId = record.id,
                    contentUri = record.contentUri,
                    localPath = record.localPath,
                    fileName = record.fileName,
                    mimeType = record.mimeType,
                    sizeBytes = record.sizeBytes,
                    sha256 = record.sha256,
                    existingResumeState = record.resumeStateJson,
                    onCheckpoint = { checkpoint ->
                        fileRecordDao.updateResumeState(record.id, checkpoint)
                    },
                ),
                onProgress = { progress ->
                    fileRecordDao.updateProgress(record.id, FileStatus.UPLOADING, progress.bytesTransferred)
                    onItemProgress(record.fileName, idx + 1, queue.size, progress.bytesTransferred, progress.totalBytes)
                },
            )

            result.fold(
                onSuccess = { uploaded ->
                    fileRecordDao.markUploaded(
                        id = record.id,
                        accountId = destination.id,
                        remoteId = uploaded.remoteId,
                        remoteMetadata = uploaded.remoteMetadata,
                        remoteSizeBytes = uploaded.verifiedRemoteSizeBytes,
                    )
                    backendAccountDao.incrementUsage(destination.id, record.sizeBytes)
                    succeeded++
                },
                onFailure = { error ->
                    fileRecordDao.markFailed(
                        id = record.id,
                        error = error.message ?: error.javaClass.simpleName,
                    )
                    failed++
                },
            )
        }

        return UploadRunSummary(
            attempted = queue.size,
            succeeded = succeeded,
            failed = failed,
        )
    }

    private companion object {
        const val QUOTA_REFRESH_INTERVAL_MS = 60_000L
    }
}
