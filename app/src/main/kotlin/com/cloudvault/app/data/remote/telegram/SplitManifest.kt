package com.cloudvault.app.data.remote.telegram

import kotlinx.serialization.Serializable

@Serializable
data class SplitPart(
    val partIndex: Int,
    val totalParts: Int,
    val offsetBytes: Long,
    val lengthBytes: Long,
    val partSha256: String,
    val remoteMessageId: Long,
    val remoteFileId: String = "",
)

@Serializable
data class SplitManifest(
    val originalFileName: String,
    val mimeType: String,
    val totalSizeBytes: Long,
    val sha256: String,
    val channelId: Long,
    val parts: List<SplitPart>,
)

@Serializable
data class TelegramUploadResumeState(
    val channelId: Long,
    val completedParts: List<SplitPart> = emptyList(),
)

