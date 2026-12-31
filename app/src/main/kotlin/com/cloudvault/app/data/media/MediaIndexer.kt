package com.cloudvault.app.data.media

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.router.FolderRouteResolver
import com.cloudvault.app.util.Sha256Hasher
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

data class MediaScanSummary(
    val scannedCount: Int,
    val insertedCount: Int,
    val duplicateSkippedCount: Int,
    val disabledFolderSkippedCount: Int,
    val largeApprovalCount: Int = 0,
)

@Singleton
class MediaIndexer @Inject constructor(
    private val fileRecordDao: FileRecordDao,
    private val folderRouteDao: FolderRouteDao,
    private val backendAccountDao: BackendAccountDao,
    private val folderRouteResolver: FolderRouteResolver,
) {
    suspend fun indexDiscoveredItems(
        items: List<DiscoveredMediaItem>,
        openStream: (DiscoveredMediaItem) -> InputStream?,
        extractMetadata: (DiscoveredMediaItem) -> ExtractedMediaMetadata = { ExtractedMediaMetadata() },
        syncQueueDao: SyncQueueDao? = null,
        autoQueueNewFiles: Boolean = true,
        sinceModifiedSeconds: Long = 0L,
        autoSyncFoldersOnly: Boolean = false,
    ): MediaScanSummary {
        folderRouteDao.insertAllIgnore(folderRouteResolver.defaultRoutes())
        val routes = folderRouteDao.getAll()
        val accounts = backendAccountDao.getAll()
        // Batch load existing URIs in one indexed query instead of N per-row lookups across 16k+ files
        val existingUris = fileRecordDao.getAllContentUris().toHashSet()
        val deltaCutoff = if (sinceModifiedSeconds > 0L) (sinceModifiedSeconds - 60L).coerceAtLeast(0L) else 0L

        var inserted = 0
        var duplicates = 0
        var disabledSkipped = 0
        var largeSkippedAutoQueue = 0

        for (item in items) {
            if (item.sizeBytes <= 0L) continue

            // Fast incremental delta skip: files already older than last scan & already indexed
            if (item.contentUri in existingUris) {
                duplicates++
                continue
            }
            if (deltaCutoff > 0L && item.dateModifiedSeconds in 1L..deltaCutoff && item.dateAddedSeconds in 1L..deltaCutoff) {
                duplicates++
                continue
            }

            val matchedRoute = folderRouteResolver.resolveMatchingRoute(
                routes = routes,
                bucketName = item.bucketName,
                relativePath = item.relativePath,
                localPath = item.localPath,
            )
            if (matchedRoute != null && !matchedRoute.isEnabled) {
                disabledSkipped++
                continue
            }

            val sha256 = openStream(item)?.use { stream ->
                Sha256Hasher.hash(stream)
            } ?: continue

            if (fileRecordDao.findBySha256(sha256) != null) {
                existingUris.add(item.contentUri)
                duplicates++
                continue
            }

            val meta = runCatching { extractMetadata(item) }.getOrDefault(ExtractedMediaMetadata())

            val preferredAccountId = matchedRoute?.preferredAccountId
                ?: matchedRoute?.preferredBackendType?.let { preferredType ->
                    accounts.firstOrNull {
                        it.backendType == preferredType && it.isEnabled && it.isAuthenticated
                    }?.id
                }

            // Auto-queue every discovered file <= 1 GB; hold files > 1 GB as LOCAL_ONLY so the user
            // explicitly chooses whether to add them to the upload queue.
            val needsLargeApproval = isLargeFile(item.sizeBytes)
            val rowId = fileRecordDao.insertIgnore(
                FileRecordEntity(
                    contentUri = item.contentUri,
                    localPath = item.localPath,
                    fileName = item.fileName,
                    mimeType = item.mimeType,
                    category = item.category,
                    bucketName = item.bucketName,
                    relativePath = item.relativePath,
                    sizeBytes = item.sizeBytes,
                    sha256 = sha256,
                    dateAddedSeconds = item.dateAddedSeconds,
                    dateModifiedSeconds = item.dateModifiedSeconds,
                    status = if (needsLargeApproval) FileStatus.LOCAL_ONLY else FileStatus.PENDING,
                    targetAccountId = preferredAccountId,
                    width = meta.width,
                    height = meta.height,
                    durationMs = meta.durationMs,
                    exifTakenAt = meta.exifTakenAt,
                    exifLatitude = meta.exifLatitude,
                    exifLongitude = meta.exifLongitude,
                ),
            )
            existingUris.add(item.contentUri)
            if (rowId > 0L) {
                inserted++
                if (needsLargeApproval) {
                    largeSkippedAutoQueue++
                } else {
                    syncQueueDao?.insertIgnore(
                        SyncQueueEntity(
                            assetId = rowId,
                            targetProvider = matchedRoute?.preferredBackendType?.name ?: "AUTO",
                            retryCount = 0,
                            nextRetryAt = 0L,
                            priority = 0,
                        ),
                    )
                }
            } else {
                duplicates++
            }
        }

        return MediaScanSummary(
            scannedCount = items.size,
            insertedCount = inserted,
            duplicateSkippedCount = duplicates,
            disabledFolderSkippedCount = disabledSkipped,
            largeApprovalCount = largeSkippedAutoQueue,
        )
    }

    companion object {
        const val LARGE_FILE_THRESHOLD_BYTES: Long = 1L * 1024L * 1024L * 1024L // 1 GiB

        fun isLargeFile(sizeBytes: Long): Boolean = sizeBytes > LARGE_FILE_THRESHOLD_BYTES
    }
}
