package com.cloudvault.app.domain.upload

import android.content.Context
import com.cloudvault.app.data.backup.MetadataSnapshotManager
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.media.ThumbnailCacheManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.preferences.UserSettings
import com.cloudvault.app.data.remote.drive.DriveApiException
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.data.security.PayloadKeyStore
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.router.FolderRouteResolver
import com.cloudvault.app.domain.router.HybridStorageRouter
import com.cloudvault.app.domain.router.RoutingPolicyConfig
import com.cloudvault.app.domain.router.RoutingRequest
import com.cloudvault.app.domain.router.StorageRouter
import com.cloudvault.app.util.BackoffPolicy
import com.cloudvault.app.util.Sha256Hasher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

data class UploadRunSummary(
    val attempted: Int,
    val succeeded: Int,
    val failed: Int,
    val skippedPaused: Boolean = false,
    val skippedWaitingBackoff: Int = 0,
)

@Singleton
class UploadOrchestrator(
    private val fileRecordDao: FileRecordDao,
    private val backendAccountDao: BackendAccountDao,
    private val folderRouteDao: FolderRouteDao,
    private val backendRegistry: BackendRegistry,
    private val storageRouter: StorageRouter,
    private val folderRouteResolver: FolderRouteResolver,
    private val appPreferences: AppPreferences,
    private val hybridStorageRouter: HybridStorageRouter = HybridStorageRouter(storageRouter),
    private val syncQueueDao: SyncQueueDao? = null,
    private val thumbnailCacheManager: ThumbnailCacheManager? = null,
    private val payloadKeyStore: PayloadKeyStore? = null,
    private val metadataSnapshotManager: MetadataSnapshotManager? = null,
    private val cryptoEngineOverride: PayloadCryptoEngine? = null,
    private val tempDirOverride: File? = null,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        fileRecordDao: FileRecordDao,
        backendAccountDao: BackendAccountDao,
        folderRouteDao: FolderRouteDao,
        backendRegistry: BackendRegistry,
        storageRouter: StorageRouter,
        folderRouteResolver: FolderRouteResolver,
        appPreferences: AppPreferences,
        hybridStorageRouter: HybridStorageRouter,
        syncQueueDao: SyncQueueDao,
        thumbnailCacheManager: ThumbnailCacheManager,
        payloadKeyStore: PayloadKeyStore,
        metadataSnapshotManager: MetadataSnapshotManager,
    ) : this(
        fileRecordDao = fileRecordDao,
        backendAccountDao = backendAccountDao,
        folderRouteDao = folderRouteDao,
        backendRegistry = backendRegistry,
        storageRouter = storageRouter,
        folderRouteResolver = folderRouteResolver,
        appPreferences = appPreferences,
        hybridStorageRouter = hybridStorageRouter,
        syncQueueDao = syncQueueDao,
        thumbnailCacheManager = thumbnailCacheManager,
        payloadKeyStore = payloadKeyStore,
        metadataSnapshotManager = metadataSnapshotManager,
        cryptoEngineOverride = null,
        tempDirOverride = File(context.cacheDir, "cv_enc"),
    )

    suspend fun syncAccountQuotas(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val accounts = backendAccountDao.getAll()
        for (account in accounts) {
            if (!account.isEnabled || !account.isAuthenticated) continue
            val lastSync = account.lastQuotaSyncAt ?: 0L
            if (!force && now - lastSync < QUOTA_REFRESH_INTERVAL_MS) continue

            val backend = backendRegistry.getOrNull(account.backendType) ?: continue
            backend.getQuota(account).fold(
                onSuccess = { quota ->
                    backendAccountDao.updateQuota(
                        id = account.id,
                        usedBytes = quota.usedBytes,
                        totalBytes = quota.totalBytes,
                        appUsedBytes = account.appUsedBytes,
                        syncedAt = now,
                    )
                    if (account.status != AccountStatus.ACTIVE) {
                        backendAccountDao.updateStatus(account.id, AccountStatus.ACTIVE, null)
                    }
                },
                onFailure = { err ->
                    updateAccountHealthFromError(account, err, now)
                },
            )
        }
    }

    suspend fun processPendingUploads(
        ignoreBackoffSchedule: Boolean = false,
        onItemProgress: suspend (fileName: String, index: Int, total: Int, bytesDone: Long, totalBytes: Long) -> Unit = { _, _, _, _, _ -> },
    ): UploadRunSummary {
        val settings = appPreferences.settings.first()
        if (settings.pauseAllUploads) {
            return UploadRunSummary(attempted = 0, succeeded = 0, failed = 0, skippedPaused = true)
        }

        val allCandidates = fileRecordDao.getPendingOrFailed()
        if (allCandidates.isEmpty()) {
            return UploadRunSummary(attempted = 0, succeeded = 0, failed = 0)
        }

        val now = System.currentTimeMillis()
        // Mirror candidates into persistent sync_queue and filter by nextRetryAt
        val readyQueue = mutableListOf<FileRecordEntity>()
        var waitingBackoff = 0
        for (record in allCandidates) {
            val queueEntry = syncQueueDao?.getByAssetId(record.id)
            if (queueEntry == null) {
                syncQueueDao?.insertIgnore(
                    SyncQueueEntity(
                        assetId = record.id,
                        targetProvider = "AUTO",
                        retryCount = record.retryCount,
                        nextRetryAt = 0L,
                        lastError = record.lastError,
                    ),
                )
                readyQueue += record
            } else if (ignoreBackoffSchedule || queueEntry.nextRetryAt <= now) {
                readyQueue += record
            } else {
                waitingBackoff++
            }
        }

        if (readyQueue.isEmpty()) {
            return UploadRunSummary(
                attempted = 0,
                succeeded = 0,
                failed = 0,
                skippedWaitingBackoff = waitingBackoff,
            )
        }

        syncAccountQuotas(force = false)

        val routes = folderRouteDao.getAll()
        val semaphore = Semaphore(settings.maxConcurrentUploads.coerceIn(1, 4))
        val succeededCount = AtomicInteger(0)
        val failedCount = AtomicInteger(0)
        val total = readyQueue.size

        coroutineScope {
            readyQueue.mapIndexed { idx, record ->
                async {
                    semaphore.withPermit {
                        val ok = uploadSingleRecord(
                            record = record,
                            index = idx + 1,
                            total = total,
                            routes = routes,
                            settings = settings,
                            onItemProgress = onItemProgress,
                        )
                        if (ok) succeededCount.incrementAndGet() else failedCount.incrementAndGet()
                    }
                }
            }.awaitAll()
        }

        val succeeded = succeededCount.get()
        val failed = failedCount.get()

        if (succeeded > 0 && settings.autoSnapshotEnabled) {
            metadataSnapshotManager?.let { mgr ->
                runCatching { mgr.uploadEncryptedSnapshotToCloud() }
            }
        }

        return UploadRunSummary(
            attempted = total,
            succeeded = succeeded,
            failed = failed,
            skippedWaitingBackoff = waitingBackoff,
        )
    }

    private suspend fun uploadSingleRecord(
        record: FileRecordEntity,
        index: Int,
        total: Int,
        routes: List<com.cloudvault.app.data.local.entity.FolderRouteEntity>,
        settings: UserSettings,
        onItemProgress: suspend (String, Int, Int, Long, Long) -> Unit,
    ): Boolean {
        val now = System.currentTimeMillis()
        val accounts = backendAccountDao.getAll()
        val matchedRoute = folderRouteResolver.resolveMatchingRoute(
            routes = routes,
            bucketName = record.bucketName,
            relativePath = record.relativePath,
            localPath = record.localPath,
        )

        val policy = RoutingPolicyConfig(
            strategy = settings.routingStrategy,
            tieredThresholdBytes = settings.tieredThresholdMb.toLong() * 1024L * 1024L,
            driveOverflowRatio = settings.driveOverflowPercent.toDouble() / 100.0,
            nowMillis = now,
        )

        val decision = hybridStorageRouter.selectDestination(
            accounts = accounts,
            request = RoutingRequest(
                fileName = record.fileName,
                mimeType = record.mimeType,
                fileSizeBytes = record.sizeBytes,
                preferredAccountId = record.targetAccountId ?: matchedRoute?.preferredAccountId,
                preferredBackendType = matchedRoute?.preferredBackendType,
                requireAuthenticated = true,
            ),
            policy = policy,
        )

        if (decision == null) {
            val error = "No eligible healthy storage backend with enough capacity under cap"
            fileRecordDao.markFailed(record.id, error)
            scheduleQueueRetry(record, "AUTO", error, now)
            return false
        }

        val destination = decision.account
        fileRecordDao.updateProgress(record.id, FileStatus.UPLOADING, record.bytesUploaded)
        val backend = backendRegistry.get(destination.backendType)

        // Optional local WebP thumbnail generation + upload to Drive pool before/alongside main upload
        val thumbFile: File? = thumbnailCacheManager?.let { mgr ->
            runCatching { mgr.ensureThumbnail(record) }.getOrNull()
        }

        // Optional client-side AES-256-GCM chunked encryption
        val cryptoEngine = cryptoEngineOverride ?: payloadKeyStore?.engine
        var encryptedTempFile: File? = null
        var encryptionIv: String? = null
        var encryptionMetaJson: String? = null
        var uploadLocalPath = record.localPath
        var uploadContentUri = record.contentUri
        var uploadSizeBytes = record.sizeBytes
        var uploadFileName = record.fileName

        if (settings.encryptionPlaceholderEnabled && cryptoEngine != null && !record.localPath.isNullOrBlank()) {
            val src = File(record.localPath)
            if (src.exists() && src.canRead()) {
                val encDir = tempDirOverride ?: File(src.parentFile ?: File("."), ".cv_enc")
                val encFile = File.createTempFile("cv_enc_${record.id}_", ".bin", encDir.apply { mkdirs() })
                val encResult = runCatching {
                    cryptoEngine.encryptFile(src, encFile)
                }
                encResult.onSuccess { meta ->
                    encryptedTempFile = encFile
                    encryptionIv = meta.baseNonceB64
                    encryptionMetaJson = cryptoEngine.encodeMetadata(meta)
                    uploadLocalPath = encFile.absolutePath
                    uploadContentUri = encFile.toURI().toString()
                    uploadSizeBytes = encFile.length()
                    uploadFileName = "${record.fileName}.cvenc"
                }.onFailure {
                    encFile.delete()
                }
            }
        }

        return try {
            val result = backend.upload(
                account = destination,
                request = UploadRequest(
                    localFileId = record.id,
                    contentUri = uploadContentUri,
                    localPath = uploadLocalPath,
                    fileName = uploadFileName,
                    mimeType = if (encryptedTempFile != null) "application/octet-stream" else record.mimeType,
                    sizeBytes = uploadSizeBytes,
                    sha256 = record.sha256,
                    existingResumeState = record.resumeStateJson,
                    onCheckpoint = { checkpoint ->
                        fileRecordDao.updateResumeState(record.id, checkpoint)
                    },
                    encryptionIv = encryptionIv,
                    encryptionMetadata = encryptionMetaJson,
                ),
                onProgress = { progress ->
                    fileRecordDao.updateProgress(record.id, FileStatus.UPLOADING, progress.bytesTransferred)
                    onItemProgress(record.fileName, index, total, progress.bytesTransferred, progress.totalBytes)
                },
            )

            result.fold(
                onSuccess = { uploaded ->
                    fileRecordDao.markUploadedWithMeta(
                        id = record.id,
                        accountId = destination.id,
                        primaryProvider = decision.primaryProviderLabel,
                        remoteId = uploaded.remoteId,
                        remoteMetadata = uploaded.remoteMetadata,
                        remoteSizeBytes = uploaded.verifiedRemoteSizeBytes,
                        encryptionIv = encryptionIv,
                        encryptionMetadata = encryptionMetaJson,
                    )
                    backendAccountDao.incrementUsage(destination.id, uploadSizeBytes)
                    syncQueueDao?.deleteByAssetId(record.id)

                    if (settings.uploadThumbnailsToCloud && thumbFile != null && thumbFile.exists() && record.thumbnailRemoteRef == null) {
                        uploadThumbnailToPool(record, thumbFile, accounts, policy)
                    }
                    true
                },
                onFailure = { error ->
                    val errMsg = error.message ?: error.javaClass.simpleName
                    fileRecordDao.markFailed(id = record.id, error = errMsg)
                    updateAccountHealthFromError(destination, error, System.currentTimeMillis())
                    scheduleQueueRetry(record, decision.primaryProviderLabel, errMsg, System.currentTimeMillis())
                    false
                },
            )
        } finally {
            encryptedTempFile?.delete()
        }
    }

    private suspend fun uploadThumbnailToPool(
        record: FileRecordEntity,
        thumbFile: File,
        accounts: List<BackendAccountEntity>,
        policy: RoutingPolicyConfig,
    ) {
        val thumbDecision = hybridStorageRouter.selectDestination(
            accounts = accounts,
            request = RoutingRequest(
                fileName = "${record.sha256.take(16)}.webp",
                mimeType = "image/webp",
                fileSizeBytes = thumbFile.length(),
                isThumbnail = true,
            ),
            policy = policy,
        ) ?: return

        val thumbBackend = backendRegistry.getOrNull(thumbDecision.account.backendType) ?: return
        val res = thumbBackend.upload(
            account = thumbDecision.account,
            request = UploadRequest(
                localFileId = record.id,
                contentUri = thumbFile.toURI().toString(),
                localPath = thumbFile.absolutePath,
                fileName = "thumb_${record.sha256.take(16)}.webp",
                mimeType = "image/webp",
                sizeBytes = thumbFile.length(),
                sha256 = Sha256Hasher.hash(thumbFile),
                isThumbnail = true,
            ),
        )
        res.onSuccess { uploaded ->
            fileRecordDao.updateThumbnailRemote(
                id = record.id,
                remoteRef = uploaded.remoteId,
                accountId = thumbDecision.account.id,
            )
        }
    }

    private suspend fun scheduleQueueRetry(
        record: FileRecordEntity,
        targetProvider: String,
        errorMessage: String,
        nowMillis: Long,
    ) {
        val nextRetryCount = record.retryCount + 1
        val delayMs = BackoffPolicy.computeDelayMs(
            attempt = nextRetryCount - 1,
            baseDelayMs = RETRY_BASE_DELAY_MS,
            maxDelayMs = RETRY_MAX_DELAY_MS,
            errorMessage = errorMessage,
        )
        syncQueueDao?.upsert(
            SyncQueueEntity(
                assetId = record.id,
                targetProvider = targetProvider,
                retryCount = nextRetryCount,
                nextRetryAt = nowMillis + delayMs,
                lastError = errorMessage,
            ),
        )
    }

    private suspend fun updateAccountHealthFromError(
        account: BackendAccountEntity,
        error: Throwable,
        nowMillis: Long,
    ) {
        val msg = error.message.orEmpty()
        when {
            error is DriveApiException && error.isRateLimited -> {
                val until = nowMillis + (error.retryAfterMs ?: DEFAULT_RATE_LIMIT_COOLDOWN_MS)
                backendAccountDao.updateStatus(account.id, AccountStatus.RATE_LIMITED, until)
            }
            msg.contains("FLOOD_WAIT", ignoreCase = true) || msg.contains("429") -> {
                val waitSec = BackoffPolicy.extractFloodWaitSeconds(msg)
                val until = nowMillis + (waitSec?.times(1_000L) ?: DEFAULT_RATE_LIMIT_COOLDOWN_MS)
                backendAccountDao.updateStatus(account.id, AccountStatus.RATE_LIMITED, until)
            }
            (error is DriveApiException && error.isAuthExpired) ||
                msg.contains("authorization required", ignoreCase = true) ||
                msg.contains("401") -> {
                backendAccountDao.updateStatus(account.id, AccountStatus.AUTH_EXPIRED, null)
            }
        }
    }

    private companion object {
        const val QUOTA_REFRESH_INTERVAL_MS = 60_000L
        const val RETRY_BASE_DELAY_MS = 30_000L
        const val RETRY_MAX_DELAY_MS = 60 * 60_000L
        const val DEFAULT_RATE_LIMIT_COOLDOWN_MS = 5 * 60_000L
    }
}
