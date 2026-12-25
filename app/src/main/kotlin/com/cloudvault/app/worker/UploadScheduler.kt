package com.cloudvault.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UploadScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences,
) {
    suspend fun enqueueUploads(
        ignorePause: Boolean = false,
        replaceExisting: Boolean = false,
    ) {
        val settings = appPreferences.settings.first()
        if (!ignorePause) {
            if (settings.pauseAllUploads || settings.uploadScheduleMode == UploadScheduleMode.MANUAL_ONLY) {
                cancelScheduledUploads()
                return
            }
        }

        val initialDelayMs = if (!ignorePause && settings.uploadScheduleMode == UploadScheduleMode.NIGHT_ONLY) {
            UploadSchedulePolicy.delayUntilNextWindowMs(
                nowMillis = System.currentTimeMillis(),
                startHour = settings.uploadWindowStartHour,
                endHour = settings.uploadWindowEndHour,
            )
        } else {
            0L
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresCharging(settings.chargingOnly)
            .setRequiresBatteryNotLow(!ignorePause)
            .build()

        val requestBuilder = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(UploadWorker.KEY_MANUAL_TRIGGER to ignorePause))

        if (initialDelayMs > 0L) {
            requestBuilder.setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
        }

        val policy = if (ignorePause || replaceExisting || initialDelayMs > 0L) {
            ExistingWorkPolicy.REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }

        WorkManager.getInstance(context).enqueueUniqueWork(
            UploadWorker.WORK_NAME,
            policy,
            requestBuilder.build(),
        )
    }

    fun cancelScheduledUploads() {
        WorkManager.getInstance(context).cancelUniqueWork(UploadWorker.WORK_NAME)
    }
}
