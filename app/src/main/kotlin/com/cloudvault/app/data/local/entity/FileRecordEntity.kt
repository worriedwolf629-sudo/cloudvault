package com.cloudvault.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory

@Entity(
    tableName = "file_records",
    indices = [
        Index(value = ["sha256"]),
        Index(value = ["contentUri"], unique = true),
        Index(value = ["status"]),
        Index(value = ["category"]),
        Index(value = ["bucketName"]),
        Index(value = ["mimeType"]),
        Index(value = ["dateAddedSeconds"]),
        Index(value = ["dateModifiedSeconds"]),
        Index(value = ["sizeBytes"]),
        Index(value = ["category", "dateAddedSeconds"]),
    ],
)
data class FileRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val contentUri: String,
    val localPath: String? = null,
    val fileName: String,
    val mimeType: String,
    val category: MediaCategory,
    val bucketName: String? = null,
    val relativePath: String? = null,
    val sizeBytes: Long,
    val sha256: String,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val status: FileStatus = FileStatus.PENDING,
    val targetAccountId: Long? = null,
    val remoteId: String? = null,
    val remoteMetadata: String? = null,
    val remoteSizeBytes: Long? = null,
    val bytesUploaded: Long = 0L,
    val resumeStateJson: String? = null,
    val thumbnailPath: String? = null,
    val localDeleted: Boolean = false,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val exifTakenAt: Long? = null,
    val exifLatitude: Double? = null,
    val exifLongitude: Double? = null,
    val thumbnailRemoteRef: String? = null,
    val thumbnailAccountId: Long? = null,
    val primaryProvider: String? = null,
    val encryptionIv: String? = null,
    val encryptionMetadata: String? = null,
)
