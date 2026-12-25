package com.cloudvault.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class BackendType {
    TELEGRAM,
    GOOGLE_DRIVE,
    FAKE,
}

@Serializable
enum class AccountStatus {
    ACTIVE,
    RATE_LIMITED,
    AUTH_EXPIRED,
}

@Serializable
enum class PrimaryProvider {
    LOCAL,
    GDRIVE_POOL,
    TELEGRAM,
    FAKE,
}

@Serializable
enum class FileStatus {
    LOCAL_ONLY,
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
    SMART_TIERED,
}

data class ByteRange(
    val start: Long,
    val endInclusive: Long? = null,
) {
    init {
        require(start >= 0L) { "ByteRange.start must be >= 0" }
        require(endInclusive == null || endInclusive >= start) {
            "ByteRange.endInclusive ($endInclusive) must be >= start ($start)"
        }
    }

    fun toHttpRangeHeader(): String = if (endInclusive != null) {
        "bytes=$start-$endInclusive"
    } else {
        "bytes=$start-"
    }
}

data class ProviderHealthStatus(
    val isHealthy: Boolean,
    val status: AccountStatus,
    val message: String? = null,
    val latencyMs: Long = 0L,
)

data class MediaAssetMetadata(
    val localFileId: Long = 0L,
    val contentUri: String = "",
    val localPath: String? = null,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val exifTakenAt: Long? = null,
    val isThumbnail: Boolean = false,
    val isMetadataBackup: Boolean = false,
    val existingResumeState: String? = null,
    val encryptionIv: String? = null,
    val encryptionMetadata: String? = null,
    val onCheckpoint: suspend (String) -> Unit = {},
)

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
    val isThumbnail: Boolean = false,
    val isMetadataBackup: Boolean = false,
    val encryptionIv: String? = null,
    val encryptionMetadata: String? = null,
)

data class UploadResult(
    val remoteId: String,
    val remoteMetadata: String? = null,
    val uploadedBytes: Long,
    val verifiedRemoteSizeBytes: Long? = uploadedBytes,
)
