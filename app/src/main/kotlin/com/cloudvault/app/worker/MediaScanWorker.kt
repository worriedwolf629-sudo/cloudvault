package com.cloudvault.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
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
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (!PermissionHelper.hasMediaPermissions(appContext)) {
            return Result.success()
        }

        val discovered = querySource.queryAllMedia()
        mediaIndexer.indexDiscoveredItems(discovered) { item ->
            querySource.openInputStream(item)
        }
        return Result.success()
    }

    companion object {
        const val PERIODIC_WORK_NAME = "cloudvault_periodic_media_scan"
        const val IMMEDIATE_WORK_NAME = "cloudvault_immediate_media_scan"
    }
}

