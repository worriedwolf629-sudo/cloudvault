package com.cloudvault.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class BackendType {
    TELEGRAM,
    GOOGLE_DRIVE,
    FAKE,
}

@Serializable
enum class FileStatus {
    PENDING,
    UPLOADING,
    UPLOADED,
    FAILED,
}

@Serializable
enum class MediaCategory {
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
}

@Serializable
enum class RoutingStrategy {
    PRIORITY,
    MOST_FREE_SPACE,
}

data class StorageQuota(
    val usedBytes: Long,
    val totalBytes: Long,
    val appUsedBytes: Long = usedBytes,
    val isUnlimited: Boolean = false,
) {
    val freeBytes: Long
        get() = if (isUnlimited || totalBytes == Long.MAX_VALUE) {
            Long.MAX_VALUE
        } else {
            (totalBytes - usedBytes).coerceAtLeast(0L)
        }
}

data class UploadProgress(
    val bytesTransferred: Long,
    val totalBytes: Long,
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

data class UploadRequest(
    val localFileId: Long,
    val contentUri: String,
    val localPath: String? = null,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val existingResumeState: String? = null,
    val onCheckpoint: suspend (String) -> Unit = {},
)

data class UploadResult(
    val remoteId: String,
    val remoteMetadata: String? = null,
    val uploadedBytes: Long,
    val verifiedRemoteSizeBytes: Long? = uploadedBytes,
)

