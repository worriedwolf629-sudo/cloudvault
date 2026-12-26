package com.cloudvault.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "screenshot_index",
    foreignKeys = [
        ForeignKey(
            entity = FileRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["assetId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["category"]),
        Index(value = ["capturedAtMillis"]),
        Index(value = ["ocrStatus"]),
    ],
)
data class ScreenshotIndexEntity(
    @PrimaryKey
    val assetId: Long,
    val category: String = "other",
    val manualOverride: Boolean = false,
    val ocrText: String = "",
    val userNote: String = "",
    val ocrStatus: String = "PENDING",
    val capturedAtMillis: Long,
    val indexedAtMillis: Long? = null,
)
