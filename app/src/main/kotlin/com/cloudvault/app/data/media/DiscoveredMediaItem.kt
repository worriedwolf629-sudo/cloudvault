package com.cloudvault.app.data.media

import com.cloudvault.app.domain.model.MediaCategory

data class DiscoveredMediaItem(
    val contentUri: String,
    val localPath: String? = null,
    val fileName: String,
    val mimeType: String,
    val category: MediaCategory,
    val bucketName: String? = null,
    val relativePath: String? = null,
    val sizeBytes: Long,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
)

