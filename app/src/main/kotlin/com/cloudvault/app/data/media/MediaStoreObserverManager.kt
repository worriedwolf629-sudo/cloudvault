package com.cloudvault.app.data.media

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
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
    private val scanInProgress = AtomicBoolean(false)
    private val rescanQueued = AtomicBoolean(false)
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
            val uris = buildList {
                add(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                add(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
                add(MediaStore.Files.getContentUri("external"))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Downloads.EXTERNAL_CONTENT_URI)
                }
            }
            uris.forEach { uri ->
                runCatching {
                    resolver.registerContentObserver(uri, true, observer)
                }
            }
        }

        val periodicConstraints = Constraints.Builder()
            .setRequiresBatteryNotLow(true)
            .build()
        val periodic = PeriodicWorkRequestBuilder<MediaScanWorker>(60, TimeUnit.MINUTES)
            .setConstraints(periodicConstraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            MediaScanWorker.PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic,
        )

        // OS-level content URI trigger wakes MediaScanWorker even if the app process was killed
        // Replace once on startup so upgraded installs immediately pick up Downloads & Files triggers.
        scheduleContentUriWatch(replaceExisting = true)
    }

    fun scheduleContentUriWatch(replaceExisting: Boolean = false) {
        val constraintsBuilder = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            .addContentUriTrigger(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true)
        runCatching {
            constraintsBuilder.addContentUriTrigger(MediaStore.Files.getContentUri("external"), true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                constraintsBuilder.addContentUriTrigger(MediaStore.Downloads.EXTERNAL_CONTENT_URI, true)
            }
        }
        val constraints = constraintsBuilder
            .setTriggerContentUpdateDelay(2, TimeUnit.SECONDS)
            .setTriggerContentMaxDelay(10, TimeUnit.SECONDS)
            .build()

        val request = OneTimeWorkRequestBuilder<MediaScanWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            MediaScanWorker.CONTENT_TRIGGER_WORK_NAME,
            if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun onScanStarted() {
        scanInProgress.set(true)
    }

    fun onScanFinished() {
        scanInProgress.set(false)
        if (rescanQueued.compareAndSet(true, false)) {
            triggerImmediateScan(forceFullScan = false)
        }
    }

    fun triggerImmediateScan(forceFullScan: Boolean = false) {
        if (!forceFullScan && scanInProgress.get()) {
            rescanQueued.set(true)
            return
        }
        val request = OneTimeWorkRequestBuilder<MediaScanWorker>()
            .setInputData(workDataOf(MediaScanWorker.KEY_FORCE_FULL_SCAN to forceFullScan))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            MediaScanWorker.IMMEDIATE_WORK_NAME,
            if (forceFullScan) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    private companion object {
        const val DEBOUNCE_MS = 2_000L
    }
}
