package com.cloudvault.app.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.cloudvault.app.R
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.upload.UploadOrchestrator
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first

@HiltWorker
class UploadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val uploadOrchestrator: UploadOrchestrator,
    private val appPreferences: AppPreferences,
    private val uploadScheduler: UploadScheduler,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val isManual = inputData.getBoolean(KEY_MANUAL_TRIGGER, false)
        if (!isManual) {
            val settings = appPreferences.settings.first()
            if (settings.pauseAllUploads) return Result.success()
            if (!UploadSchedulePolicy.isAutoUploadAllowedNow(
                    mode = settings.uploadScheduleMode,
                    startHour = settings.uploadWindowStartHour,
                    endHour = settings.uploadWindowEndHour,
                )
            ) {
                uploadScheduler.enqueueUploads(ignorePause = false)
                return Result.success()
            }
        }

        ensureNotificationChannel()
        setForeground(createForegroundInfo("Preparing background uploads...", 0, 0, true))

        val summary = uploadOrchestrator.processPendingUploads { fileName, index, total, bytesDone, totalBytes ->
            val pct = if (totalBytes > 0L) ((bytesDone * 100L) / totalBytes).toInt().coerceIn(0, 100) else 0
            setForeground(
                createForegroundInfo(
                    text = "Uploading $fileName ($index/$total)",
                    progress = pct,
                    max = 100,
                    indeterminate = totalBytes <= 0L,
                ),
            )
        }

        return if (summary.failed > 0 && summary.succeeded == 0 && !summary.skippedPaused) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun createForegroundInfo(
        text: String,
        progress: Int,
        max: Int,
        indeterminate: Boolean,
    ): ForegroundInfo {
        val notification: Notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("CloudVault Backup")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(max, progress, indeterminate)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "CloudVault Uploads",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Background media and document backup progress"
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val WORK_NAME = "cloudvault_upload_work"
        const val CHANNEL_ID = "cloudvault_uploads"
        const val NOTIFICATION_ID = 1001
        const val KEY_MANUAL_TRIGGER = "manual_trigger"
    }
}

