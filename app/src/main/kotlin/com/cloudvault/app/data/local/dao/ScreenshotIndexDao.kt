package com.cloudvault.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.cloudvault.app.data.local.entity.ScreenshotIndexEntity
import com.cloudvault.app.domain.model.FileStatus
import kotlinx.coroutines.flow.Flow

data class ScreenshotCategoryCountRow(
    val category: String,
    val itemCount: Int,
)

data class ScreenshotSummaryRow(
    val totalCount: Int,
    val indexedCount: Int,
    val pendingCount: Int,
    val failedCount: Int,
)

data class ScreenshotJoinedRow(
    val assetId: Long,
    val fileName: String,
    val mimeType: String,
    val contentUri: String,
    val localPath: String?,
    val thumbnailPath: String?,
    val sha256: String,
    val bucketName: String?,
    val sizeBytes: Long,
    val status: FileStatus,
    val remoteId: String?,
    val localDeleted: Boolean,
    val primaryProvider: String?,
    val targetAccountId: Long?,
    val encryptionMetadata: String?,
    val category: String,
    val manualOverride: Boolean,
    val ocrText: String,
    val userNote: String,
    val ocrStatus: String,
    val capturedAtMillis: Long,
    val indexedAtMillis: Long?,
)

@Dao
interface ScreenshotIndexDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: ScreenshotIndexEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(entities: List<ScreenshotIndexEntity>)

    @Query("SELECT assetId FROM screenshot_index")
    suspend fun getAllIndexedAssetIds(): List<Long>

    @Query(
        """
        SELECT
            COUNT(*) AS totalCount,
            COALESCE(SUM(CASE WHEN ocrStatus = 'INDEXED' THEN 1 ELSE 0 END), 0) AS indexedCount,
            COALESCE(SUM(CASE WHEN ocrStatus = 'PENDING' THEN 1 ELSE 0 END), 0) AS pendingCount,
            COALESCE(SUM(CASE WHEN ocrStatus = 'FAILED' THEN 1 ELSE 0 END), 0) AS failedCount
        FROM screenshot_index
        """,
    )
    fun observeSummary(): Flow<ScreenshotSummaryRow>

    @Query("SELECT category, COUNT(*) AS itemCount FROM screenshot_index GROUP BY category")
    fun observeCategoryCounts(): Flow<List<ScreenshotCategoryCountRow>>

    @Query("SELECT COUNT(*) FROM screenshot_index WHERE capturedAtMillis >= :monthStartMillis")
    fun observeMonthCount(monthStartMillis: Long): Flow<Int>

    @Query(
        """
        SELECT s.assetId, f.fileName, f.mimeType, f.contentUri, f.localPath, f.thumbnailPath,
               f.sha256, f.bucketName, f.sizeBytes, f.status, f.remoteId, f.localDeleted,
               f.primaryProvider, f.targetAccountId, f.encryptionMetadata,
               s.category, s.manualOverride, s.ocrText, s.userNote, s.ocrStatus,
               s.capturedAtMillis, s.indexedAtMillis
        FROM screenshot_index s
        INNER JOIN file_records f ON f.id = s.assetId
        WHERE s.capturedAtMillis >= :monthStartMillis
        ORDER BY s.capturedAtMillis DESC, s.assetId DESC
        LIMIT :limit
        """,
    )
    fun observeMonthPreview(monthStartMillis: Long, limit: Int = 3): Flow<List<ScreenshotJoinedRow>>

    @Query(
        """
        SELECT s.assetId, f.fileName, f.mimeType, f.contentUri, f.localPath, f.thumbnailPath,
               f.sha256, f.bucketName, f.sizeBytes, f.status, f.remoteId, f.localDeleted,
               f.primaryProvider, f.targetAccountId, f.encryptionMetadata,
               s.category, s.manualOverride, s.ocrText, s.userNote, s.ocrStatus,
               s.capturedAtMillis, s.indexedAtMillis
        FROM screenshot_index s
        INNER JOIN file_records f ON f.id = s.assetId
        WHERE s.assetId = :assetId
        LIMIT 1
        """,
    )
    suspend fun getJoinedById(assetId: Long): ScreenshotJoinedRow?

    @Query(
        """
        SELECT s.assetId, f.fileName, f.mimeType, f.contentUri, f.localPath, f.thumbnailPath,
               f.sha256, f.bucketName, f.sizeBytes, f.status, f.remoteId, f.localDeleted,
               f.primaryProvider, f.targetAccountId, f.encryptionMetadata,
               s.category, s.manualOverride, s.ocrText, s.userNote, s.ocrStatus,
               s.capturedAtMillis, s.indexedAtMillis
        FROM screenshot_index s
        INNER JOIN file_records f ON f.id = s.assetId
        WHERE s.ocrStatus = 'PENDING'
        ORDER BY s.capturedAtMillis DESC
        LIMIT :limit
        """,
    )
    suspend fun getPendingBatch(limit: Int = 200): List<ScreenshotJoinedRow>

    @Query("SELECT * FROM screenshot_index WHERE manualOverride = 0")
    suspend fun getAllNonManual(): List<ScreenshotIndexEntity>

    @Query("SELECT * FROM screenshot_index WHERE manualOverride = 0 AND category = 'other' LIMIT :limit")
    suspend fun getOtherNonManual(limit: Int = 30): List<ScreenshotIndexEntity>

    @Query(
        """
        UPDATE screenshot_index
        SET ocrText = :ocrText,
            ocrStatus = :status,
            category = CASE WHEN manualOverride = 1 THEN category ELSE :category END,
            indexedAtMillis = :indexedAtMillis
        WHERE assetId = :assetId
        """,
    )
    suspend fun saveOcrResult(
        assetId: Long,
        ocrText: String,
        status: String,
        category: String,
        indexedAtMillis: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE screenshot_index SET category = :category, manualOverride = :manualOverride WHERE assetId = :assetId")
    suspend fun updateCategory(assetId: Long, category: String, manualOverride: Boolean)

    @Query("UPDATE screenshot_index SET userNote = :userNote WHERE assetId = :assetId")
    suspend fun updateNote(assetId: Long, userNote: String)

    @RawQuery
    suspend fun searchOrListRaw(query: SupportSQLiteQuery): List<ScreenshotJoinedRow>

    @RawQuery
    suspend fun countRaw(query: SupportSQLiteQuery): Int
}
