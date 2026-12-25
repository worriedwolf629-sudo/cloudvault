package com.cloudvault.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.media.ExifMetadataExtractor
import com.cloudvault.app.data.media.MediaIndexer
import com.cloudvault.app.data.media.MediaStoreQuerySource
import com.cloudvault.app.util.PermissionHelper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class MediaScanWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val querySource: MediaStoreQuerySource,
    private val mediaIndexer: MediaIndexer,
    private val exifMetadataExtractor: ExifMetadataExtractor,
    private val syncQueueDao: SyncQueueDao,
    private val uploadScheduler: UploadScheduler,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!PermissionHelper.hasMediaPermissions(appContext)) {
            return Result.success()
        }

        val discovered = querySource.queryAllMedia()
        val summary = mediaIndexer.indexDiscoveredItems(
            items = discovered,
            openStream = { item -> querySource.openInputStream(item) },
            extractMetadata = { item -> exifMetadataExtractor.extract(item) },
            syncQueueDao = syncQueueDao,
        )
        if (summary.insertedCount > 0) {
            uploadScheduler.enqueueUploads()
        }
        return Result.success()
    }

    companion object {
        const val PERIODIC_WORK_NAME = "cloudvault_periodic_media_scan"
        const val IMMEDIATE_WORK_NAME = "cloudvault_immediate_media_scan"
    }
}
