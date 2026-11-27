package com.cloudvault.app.data.media

import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface MediaStoreDeleteOutcome {
    data class NeedsUserConsent(
        val pendingIntent: PendingIntent,
        val recordsPendingDeletion: List<FileRecordEntity>,
    ) : MediaStoreDeleteOutcome

    data class Completed(val deletedCount: Int) : MediaStoreDeleteOutcome
}

@Singleton
class MediaStoreDeleteHelper @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileRecordDao: FileRecordDao,
) {
    /**
     * Initiates local deletion ONLY for already-verified [records].
     * On API 30+ returns a [MediaStore.createDeleteRequest] PendingIntent so Android asks the user's consent.
     */
    suspend fun requestDelete(records: List<FileRecordEntity>): MediaStoreDeleteOutcome {
        if (records.isEmpty()) return MediaStoreDeleteOutcome.Completed(0)

        val contentRecords = records.filter { it.contentUri.startsWith("content://") }
        val fileRecords = records.filter { !it.contentUri.startsWith("content://") }

        var deletedFiles = 0
        fileRecords.forEach { record ->
            val path = record.localPath ?: Uri.parse(record.contentUri).path
            if (path != null) {
                val f = File(path)
                if (!f.exists() || f.delete()) {
                    fileRecordDao.markLocalDeleted(record.id)
                    deletedFiles++
                }
            }
        }

        if (contentRecords.isEmpty()) {
            return MediaStoreDeleteOutcome.Completed(deletedFiles)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uris = contentRecords.mapNotNull { runCatching { Uri.parse(it.contentUri) }.getOrNull() }
            if (uris.isNotEmpty()) {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, uris)
                return MediaStoreDeleteOutcome.NeedsUserConsent(
                    pendingIntent = pendingIntent,
                    recordsPendingDeletion = contentRecords,
                )
            }
        }

        var deletedContent = 0
        for (record in contentRecords) {
            val uri = Uri.parse(record.contentUri)
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) {
                    fileRecordDao.markLocalDeleted(record.id)
                    deletedContent++
                }
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                    return MediaStoreDeleteOutcome.NeedsUserConsent(
                        pendingIntent = sec.userAction.actionIntent,
                        recordsPendingDeletion = listOf(record),
                    )
                }
            }
        }
        return MediaStoreDeleteOutcome.Completed(deletedFiles + deletedContent)
    }

    suspend fun confirmUserConsentedDeletion(records: List<FileRecordEntity>): Int {
        var marked = 0
        for (record in records) {
            val uri = Uri.parse(record.contentUri)
            val stillExists = runCatching {
                if (uri.scheme == ContentResolver.SCHEME_FILE) {
                    uri.path?.let(::File)?.exists() == true
                } else {
                    context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                        ?.use { it.count > 0 } ?: false
                }
            }.getOrDefault(false)

            if (!stillExists) {
                fileRecordDao.markLocalDeleted(record.id)
                marked++
            } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                val rows = runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0)
                if (rows > 0) {
                    fileRecordDao.markLocalDeleted(record.id)
                    marked++
                }
            }
        }
        return marked
    }
}

