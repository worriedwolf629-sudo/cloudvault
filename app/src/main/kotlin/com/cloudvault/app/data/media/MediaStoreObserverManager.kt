package com.cloudvault.app.data.media

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.cloudvault.app.worker.MediaScanWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreObserverManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val registered = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())
    private val debounceRunnable = Runnable { triggerImmediateScan() }

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            handler.removeCallbacks(debounceRunnable)
            handler.postDelayed(debounceRunnable, DEBOUNCE_MS)
        }
    }

    fun startObservingAndSchedulePeriodicScan() {
        if (registered.compareAndSet(false, true)) {
            val resolver = context.contentResolver
            val uris = listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Files.getContentUri("external"),
            )
            uris.forEach { uri ->
                runCatching {
                    resolver.registerContentObserver(uri, true, observer)
                }
            }
        }

        val periodic = PeriodicWorkRequestBuilder<MediaScanWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            MediaScanWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            periodic,
        )
    }

    fun triggerImmediateScan() {
        val request = OneTimeWorkRequestBuilder<MediaScanWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            MediaScanWorker.IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private companion object {
        const val DEBOUNCE_MS = 2_000L
    }
}

