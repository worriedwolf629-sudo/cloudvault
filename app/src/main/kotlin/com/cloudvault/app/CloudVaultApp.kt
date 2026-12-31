package com.cloudvault.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class CloudVaultApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var mediaStoreObserverManager: MediaStoreObserverManager

    @Inject
    lateinit var appPreferences: AppPreferences

    @Inject
    lateinit var fileRecordDao: FileRecordDao

    @Inject
    lateinit var syncQueueDao: SyncQueueDao

    @Inject
    lateinit var uploadScheduler: UploadScheduler

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("coil_thumbs"))
                    .maxSizeBytes(250L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        // Keep cold start instant: register observers, WorkManager, and DB promotion off the main thread.
        appScope.launch {
            mediaStoreObserverManager.startObservingAndSchedulePeriodicScan()
            appPreferences.ensureAutoQueueDefaultEnabledOnce()
            if (appPreferences.consumeLargeFilesApprovalMigrationOnce()) {
                val largeQueuedIds = fileRecordDao.getPendingOrFailedLargeIds()
                if (largeQueuedIds.isNotEmpty()) {
                    fileRecordDao.demotePendingOrFailedLargeToLocalOnly()
                    largeQueuedIds.chunked(500).forEach { chunk ->
                        syncQueueDao.deleteByAssetIds(chunk)
                    }
                }
            }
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
                uploadScheduler.enqueueUploads(ignorePause = false)
            }
        }
    }
}
