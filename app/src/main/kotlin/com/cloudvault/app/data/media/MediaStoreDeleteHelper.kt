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

    /**
     * Deletes a single user-selected photo, video, audio, or document from phone storage.
     * - If [removeRecordIfDeleted] is true (un-uploaded items), removes its DB row instead of marking localDeleted.
     * - Falls back cleanly from MediaStore.createDeleteRequest to contentResolver.delete / File.delete for non-media URIs.
     */
    suspend fun requestDeleteSingleFromGallery(
        record: FileRecordEntity,
        keepCloudRecord: Boolean,
    ): MediaStoreDeleteOutcome {
        val uri = runCatching { Uri.parse(record.contentUri) }.getOrNull()
        val isContentUri = uri?.scheme == ContentResolver.SCHEME_CONTENT

        if (!isContentUri) {
            val path = record.localPath ?: uri?.path
            if (path != null) {
                val f = File(path)
                val gone = !f.exists() || f.delete()
                if (gone) {
                    finalizeRecordAfterDelete(record, keepCloudRecord)
                    return MediaStoreDeleteOutcome.Completed(1)
                }
            }
            return MediaStoreDeleteOutcome.Completed(0)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uri != null) {
            val intentResult = runCatching {
                MediaStore.createDeleteRequest(context.contentResolver, listOf(uri))
            }.getOrNull()
            if (intentResult != null) {
                return MediaStoreDeleteOutcome.NeedsUserConsent(
                    pendingIntent = intentResult,
                    recordsPendingDeletion = listOf(record),
                )
            }
        }

        // Fallback for non-media content:// URIs or API < 30 or when All Files Access allows direct delete
        val deletedByPath = record.localPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.delete()) true else false
        } ?: false
        if (deletedByPath) {
            finalizeRecordAfterDelete(record, keepCloudRecord)
            return MediaStoreDeleteOutcome.Completed(1)
        }
        if (uri != null) {
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) {
                    finalizeRecordAfterDelete(record, keepCloudRecord)
                    return MediaStoreDeleteOutcome.Completed(1)
                }
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                    return MediaStoreDeleteOutcome.NeedsUserConsent(
                        pendingIntent = sec.userAction.actionIntent,
                        recordsPendingDeletion = listOf(record),
                    )
                }
            } catch (_: Throwable) {
                // ignore
            }
        }
        return MediaStoreDeleteOutcome.Completed(0)
    }

    suspend fun requestBatchDeleteFromGallery(
        records: List<FileRecordEntity>,
        keepCloudRecord: Boolean,
    ): MediaStoreDeleteOutcome {
        if (records.isEmpty()) return MediaStoreDeleteOutcome.Completed(0)
        val contentRecords = records.filter { it.contentUri.startsWith("content://") }
        val fileRecords = records.filter { !it.contentUri.startsWith("content://") }

        var deletedFiles = 0
        for (record in fileRecords) {
            val path = record.localPath ?: runCatching { Uri.parse(record.contentUri).path }.getOrNull()
            if (path != null) {
                val f = File(path)
                if (!f.exists() || f.delete()) {
                    finalizeRecordAfterDelete(record, keepCloudRecord && record.status == com.cloudvault.app.domain.model.FileStatus.UPLOADED)
                    deletedFiles++
                }
            }
        }
        if (contentRecords.isEmpty()) return MediaStoreDeleteOutcome.Completed(deletedFiles)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val uris = contentRecords.mapNotNull { runCatching { Uri.parse(it.contentUri) }.getOrNull() }
            if (uris.isNotEmpty()) {
                val intentResult = runCatching {
                    MediaStore.createDeleteRequest(context.contentResolver, uris)
                }.getOrNull()
                if (intentResult != null) {
                    return MediaStoreDeleteOutcome.NeedsUserConsent(
                        pendingIntent = intentResult,
                        recordsPendingDeletion = contentRecords,
                    )
                }
            }
        }

        var deletedContent = 0
        for (record in contentRecords) {
            val uri = runCatching { Uri.parse(record.contentUri) }.getOrNull() ?: continue
            val gone = runCatching { context.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
            if (gone) {
                finalizeRecordAfterDelete(record, keepCloudRecord && record.status == com.cloudvault.app.domain.model.FileStatus.UPLOADED)
                deletedContent++
            }
        }
        return MediaStoreDeleteOutcome.Completed(deletedFiles + deletedContent)
    }

    suspend fun confirmBatchGalleryDeletion(
        records: List<FileRecordEntity>,
        keepCloudRecord: Boolean,
    ): Int {
        var count = 0
        for (record in records) {
            if (confirmSingleGalleryDeletion(record, keepCloudRecord && record.status == com.cloudvault.app.domain.model.FileStatus.UPLOADED)) {
                count++
            }
        }
        return count
    }

    suspend fun confirmSingleGalleryDeletion(
        record: FileRecordEntity,
        keepCloudRecord: Boolean,
    ): Boolean {
        val uri = runCatching { Uri.parse(record.contentUri) }.getOrNull()
        val stillExists = runCatching {
            if (uri == null) {
                false
            } else if (uri.scheme == ContentResolver.SCHEME_FILE) {
                uri.path?.let(::File)?.exists() == true
            } else {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                    ?.use { it.count > 0 } ?: false
            }
        }.getOrDefault(false)

        // Ensure no duplicate/leftover raw file remains on phone storage once MediaStore consent completes
        val localFileRemoved = record.localPath?.let { path ->
            val f = File(path)
            !f.exists() || f.delete()
        } ?: true

        if (!stillExists && localFileRemoved) {
            finalizeRecordAfterDelete(record, keepCloudRecord)
            return true
        }
        val deleted = record.localPath?.let { path ->
            val f = File(path)
            !f.exists() || f.delete()
        } == true && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R || uri == null || !stillExists ||
            runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0) > 0)
        if (deleted) {
            finalizeRecordAfterDelete(record, keepCloudRecord)
            return true
        }
        return false
    }

    private suspend fun finalizeRecordAfterDelete(
        record: FileRecordEntity,
        keepCloudRecord: Boolean,
    ) {
        if (keepCloudRecord) {
            fileRecordDao.markLocalDeleted(record.id)
        } else {
            fileRecordDao.deleteById(record.id)
        }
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
                // Ensure any leftover raw file path is wiped from phone storage too
                record.localPath?.let { path ->
                    val f = File(path)
                    if (f.exists()) f.delete()
                }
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

