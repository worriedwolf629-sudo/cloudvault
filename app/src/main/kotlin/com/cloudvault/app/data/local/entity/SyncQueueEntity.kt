package com.cloudvault.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sync_queue",
    indices = [
        Index(value = ["assetId"], unique = true),
        Index(value = ["nextRetryAt"]),
    ],
)
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val assetId: Long,
    val targetProvider: String = "AUTO",
    val retryCount: Int = 0,
    val nextRetryAt: Long = 0L,
    val lastError: String? = null,
    val priority: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis(),
)
