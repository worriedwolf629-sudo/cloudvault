package com.cloudvault.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.media.ExifMetadataExtractor
import com.cloudvault.app.data.media.MediaIndexer
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.media.MediaStoreQuerySource
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.util.PermissionHelper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

@HiltWorker
class MediaScanWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val querySource: MediaStoreQuerySource,
    private val mediaIndexer: MediaIndexer,
    private val exifMetadataExtractor: ExifMetadataExtractor,
    private val fileRecordDao: FileRecordDao,
    private val syncQueueDao: SyncQueueDao,
    private val uploadScheduler: UploadScheduler,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val appPreferences: AppPreferences,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        mediaStoreObserverManager.onScanStarted()
        return try {
            if (!PermissionHelper.hasMediaPermissions(appContext)) {
                return Result.success()
            }

            appPreferences.ensureAutoQueueDefaultEnabledOnce()
            val settings = appPreferences.settings.first()
            val forceFullScan = inputData.getBoolean(KEY_FORCE_FULL_SCAN, false)
            val sinceSeconds = if (forceFullScan) 0L else settings.lastMediaScanSeconds
            val scanStartSeconds = System.currentTimeMillis() / 1000L

            val discovered = querySource.queryAllMedia()
            val summary = mediaIndexer.indexDiscoveredItems(
                items = discovered,
                openStream = { item -> querySource.openInputStream(item) },
                extractMetadata = { item -> exifMetadataExtractor.extract(item) },
                syncQueueDao = syncQueueDao,
                autoQueueNewFiles = settings.autoQueueNewFiles,
                sinceModifiedSeconds = sinceSeconds,
                autoSyncFoldersOnly = settings.autoSyncFoldersOnly,
            )
            appPreferences.setLastMediaScanSeconds(scanStartSeconds)
            val unqueuedIds = fileRecordDao.getAllLocalOnlyIds()
            if (unqueuedIds.isNotEmpty()) {
                fileRecordDao.promoteAllLocalOnlyToPending()
                unqueuedIds.forEach { assetId ->
                    syncQueueDao.insertIgnore(
                        SyncQueueEntity(
                            assetId = assetId,
                            targetProvider = "AUTO",
                            retryCount = 0,
                            nextRetryAt = 0L,
                            priority = 0,
                        ),
                    )
                }
            }
            if ((summary.insertedCount - summary.largeApprovalCount) > 0 || unqueuedIds.isNotEmpty()) {
                uploadScheduler.enqueueUploads(ignorePause = false)
            }
            Result.success()
        } finally {
            // Re-arm OS Content URI trigger so future camera photos and downloads wake the scanner automatically
            mediaStoreObserverManager.scheduleContentUriWatch()
            mediaStoreObserverManager.onScanFinished()
        }
    }

    companion object {
        const val PERIODIC_WORK_NAME = "cloudvault_periodic_media_scan"
        const val IMMEDIATE_WORK_NAME = "cloudvault_immediate_media_scan"
        const val CONTENT_TRIGGER_WORK_NAME = "cloudvault_content_uri_media_scan"
        const val KEY_FORCE_FULL_SCAN = "force_full_scan"
    }
}
