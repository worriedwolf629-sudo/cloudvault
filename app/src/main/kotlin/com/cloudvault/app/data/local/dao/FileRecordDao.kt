package com.cloudvault.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import kotlinx.coroutines.flow.Flow

data class AlbumBucketRow(
    val albumName: String,
    val itemCount: Int,
    val totalBytes: Long,
    val latestAddedSeconds: Long,
    val cloudOnlyCount: Int,
    val coverId: Long,
)

data class FolderCountRow(
    val folderName: String,
    val itemCount: Int,
    val latestAddedSeconds: Long,
)

data class StatusAggregateRow(
    val status: FileStatus,
    val fileCount: Int,
    val totalBytes: Long,
    val uploadedBytes: Long,
)

data class AccountUploadedRow(
    val accountId: Long?,
    val fileCount: Int,
    val totalBytes: Long,
)

@Dao
interface FileRecordDao {
    @Query("SELECT * FROM file_records ORDER BY dateAddedSeconds DESC, id DESC")
    fun observeAll(): Flow<List<FileRecordEntity>>

    @Query("SELECT * FROM file_records ORDER BY dateAddedSeconds DESC, id DESC")
    suspend fun getAll(): List<FileRecordEntity>

    @Query(
        """
        SELECT status,
               COUNT(*) AS fileCount,
               COALESCE(SUM(sizeBytes), 0) AS totalBytes,
               COALESCE(SUM(bytesUploaded), 0) AS uploadedBytes
        FROM file_records
        GROUP BY status
        """,
    )
    fun observeStatusAggregates(): Flow<List<StatusAggregateRow>>

    @Query(
        """
        SELECT targetAccountId AS accountId,
               COUNT(*) AS fileCount,
               COALESCE(SUM(sizeBytes), 0) AS totalBytes
        FROM file_records
        WHERE status = 'UPLOADED'
        GROUP BY targetAccountId
        """,
    )
    fun observeAccountUploadedAggregates(): Flow<List<AccountUploadedRow>>

    @Query("SELECT * FROM file_records WHERE status = 'UPLOADED' AND localDeleted = 0 ORDER BY dateAddedSeconds DESC, id DESC")
    fun observeReclaimableFiles(): Flow<List<FileRecordEntity>>

    @Query("SELECT * FROM file_records WHERE status = 'UPLOADED' AND localDeleted = 0")
    suspend fun getReclaimableFilesNow(): List<FileRecordEntity>

    @Query("SELECT * FROM file_records WHERE status IN (:statuses) ORDER BY createdAtMillis ASC, id ASC")
    fun observeByStatuses(statuses: List<FileStatus>): Flow<List<FileRecordEntity>>

    @Query("SELECT * FROM file_records WHERE status IN ('PENDING', 'FAILED') ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getPendingOrFailed(): List<FileRecordEntity>

    @Query("SELECT * FROM file_records WHERE category IN (:categories) ORDER BY dateAddedSeconds DESC, id DESC")
    fun observeByCategories(categories: List<MediaCategory>): Flow<List<FileRecordEntity>>

    @Query("SELECT * FROM file_records WHERE id = :id")
    suspend fun getById(id: Long): FileRecordEntity?

    @Query("SELECT * FROM file_records WHERE sha256 = :sha256 LIMIT 1")
    suspend fun findBySha256(sha256: String): FileRecordEntity?

    @Query("SELECT * FROM file_records WHERE contentUri = :contentUri LIMIT 1")
    suspend fun findByContentUri(contentUri: String): FileRecordEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(record: FileRecordEntity): Long

    @Update
    suspend fun update(record: FileRecordEntity)

    @Query(
        "UPDATE file_records SET status = :status, bytesUploaded = :bytesUploaded, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun updateProgress(
        id: Long,
        status: FileStatus,
        bytesUploaded: Long,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE file_records SET resumeStateJson = :resumeStateJson, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun updateResumeState(
        id: Long,
        resumeStateJson: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE file_records SET status = 'UPLOADED', targetAccountId = :accountId, remoteId = :remoteId, remoteMetadata = :remoteMetadata, remoteSizeBytes = :remoteSizeBytes, bytesUploaded = sizeBytes, resumeStateJson = NULL, lastError = NULL, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun markUploaded(
        id: Long,
        accountId: Long,
        remoteId: String,
        remoteMetadata: String?,
        remoteSizeBytes: Long?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE file_records SET status = 'UPLOADED', targetAccountId = :accountId, primaryProvider = :primaryProvider, remoteId = :remoteId, remoteMetadata = :remoteMetadata, remoteSizeBytes = :remoteSizeBytes, encryptionIv = :encryptionIv, encryptionMetadata = :encryptionMetadata, bytesUploaded = sizeBytes, resumeStateJson = NULL, lastError = NULL, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun markUploadedWithMeta(
        id: Long,
        accountId: Long,
        primaryProvider: String?,
        remoteId: String,
        remoteMetadata: String?,
        remoteSizeBytes: Long?,
        encryptionIv: String?,
        encryptionMetadata: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE file_records SET thumbnailRemoteRef = :remoteRef, thumbnailAccountId = :accountId, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun updateThumbnailRemote(
        id: Long,
        remoteRef: String,
        accountId: Long,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query(
        "UPDATE file_records SET status = 'FAILED', retryCount = retryCount + 1, lastError = :error, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun markFailed(
        id: Long,
        error: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE file_records SET status = 'PENDING', lastError = NULL, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun resetToPending(id: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE file_records SET status = 'PENDING', targetAccountId = :accountId, primaryProvider = :primaryProvider, lastError = NULL, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun enqueueForUpload(
        id: Long,
        accountId: Long?,
        primaryProvider: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE file_records SET status = 'PENDING', targetAccountId = :accountId, primaryProvider = :primaryProvider, lastError = NULL, updatedAtMillis = :updatedAt WHERE id IN (:ids) AND status != 'UPLOADED'")
    suspend fun bulkEnqueueForUpload(
        ids: List<Long>,
        accountId: Long?,
        primaryProvider: String?,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE file_records SET status = 'LOCAL_ONLY', lastError = NULL, updatedAtMillis = :updatedAt WHERE id IN (:ids) AND status IN ('PENDING', 'FAILED')")
    suspend fun bulkRemoveFromQueue(
        ids: List<Long>,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE file_records SET status = 'LOCAL_ONLY', lastError = NULL, updatedAtMillis = :updatedAt WHERE id = :id AND status IN ('PENDING', 'FAILED')")
    suspend fun removeFromQueue(id: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("SELECT id FROM file_records WHERE status = 'LOCAL_ONLY' AND localDeleted = 0 AND sizeBytes <= :maxAutoQueueBytes")
    suspend fun getAllLocalOnlyIds(maxAutoQueueBytes: Long = 1073741824L): List<Long>

    @Query("UPDATE file_records SET status = 'PENDING', lastError = NULL, updatedAtMillis = :updatedAt WHERE status = 'LOCAL_ONLY' AND localDeleted = 0 AND sizeBytes <= :maxAutoQueueBytes")
    suspend fun promoteAllLocalOnlyToPending(
        maxAutoQueueBytes: Long = 1073741824L,
        updatedAt: Long = System.currentTimeMillis(),
    ): Int

    @Query("SELECT * FROM file_records WHERE status = 'LOCAL_ONLY' AND localDeleted = 0 AND sizeBytes > :thresholdBytes ORDER BY sizeBytes DESC, dateAddedSeconds DESC")
    fun observeLargePendingApproval(thresholdBytes: Long = 1073741824L): Flow<List<FileRecordEntity>>

    @Query("SELECT id FROM file_records WHERE status IN ('PENDING', 'FAILED') AND bytesUploaded = 0 AND localDeleted = 0 AND sizeBytes > :thresholdBytes")
    suspend fun getPendingOrFailedLargeIds(thresholdBytes: Long = 1073741824L): List<Long>

    @Query("UPDATE file_records SET status = 'LOCAL_ONLY', lastError = NULL, updatedAtMillis = :updatedAt WHERE status IN ('PENDING', 'FAILED') AND bytesUploaded = 0 AND localDeleted = 0 AND sizeBytes > :thresholdBytes")
    suspend fun demotePendingOrFailedLargeToLocalOnly(
        thresholdBytes: Long = 1073741824L,
        updatedAt: Long = System.currentTimeMillis(),
    ): Int

    @Query("UPDATE file_records SET thumbnailPath = :thumbnailPath, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun updateThumbnailPath(
        id: Long,
        thumbnailPath: String,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE file_records SET status = 'LOCAL_ONLY', lastError = NULL, updatedAtMillis = :updatedAt WHERE status IN ('PENDING', 'FAILED')")
    suspend fun clearAllQueuedToLocalOnly(updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE file_records SET localDeleted = 1, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun markLocalDeleted(id: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM file_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM file_records WHERE status = 'UPLOADED'")
    fun observeTotalUploadedBytes(): Flow<Long>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM file_records WHERE status = 'UPLOADED' AND targetAccountId = :accountId")
    suspend fun getUploadedBytesForAccount(accountId: Long): Long

    @Query("SELECT contentUri FROM file_records")
    suspend fun getAllContentUris(): List<String>

    @Query("SELECT COUNT(*) FROM file_records")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM file_records WHERE category = :category")
    fun observeCountByCategory(category: MediaCategory): Flow<Int>

    @Query("SELECT * FROM file_records WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<FileRecordEntity>

    @Query("SELECT * FROM file_records WHERE category = 'IMAGE'")
    suspend fun getAllImages(): List<FileRecordEntity>

    @Query(
        """
        SELECT
            COALESCE(NULLIF(TRIM(bucketName), ''), 'Other') AS albumName,
            COUNT(*) AS itemCount,
            COALESCE(SUM(sizeBytes), 0) AS totalBytes,
            COALESCE(MAX(dateAddedSeconds), 0) AS latestAddedSeconds,
            SUM(CASE WHEN status = 'UPLOADED' AND localDeleted = 1 THEN 1 ELSE 0 END) AS cloudOnlyCount,
            MAX(id) AS coverId
        FROM file_records
        WHERE category IN ('IMAGE', 'VIDEO')
        GROUP BY albumName
        ORDER BY itemCount DESC, latestAddedSeconds DESC
        """,
    )
    fun observeAlbumBuckets(): Flow<List<AlbumBucketRow>>

    @Query("SELECT COUNT(*) FROM file_records WHERE status = 'UPLOADED' AND localDeleted = 1 AND category IN ('IMAGE', 'VIDEO')")
    fun observeCloudOnlyCount(): Flow<Int>

    @Query("SELECT id FROM file_records WHERE status = 'UPLOADED' AND localDeleted = 1 AND category IN ('IMAGE', 'VIDEO') ORDER BY dateAddedSeconds DESC LIMIT 1")
    suspend fun getLatestCloudOnlyCoverId(): Long?

    @Query("UPDATE file_records SET fileName = :newFileName, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun renameFile(id: Long, newFileName: String, updatedAt: Long = System.currentTimeMillis())

    @Query(
        """
        SELECT COALESCE(NULLIF(TRIM(bucketName), ''), 'Other') AS folderName,
               COUNT(*) AS itemCount,
               COALESCE(MAX(dateAddedSeconds), 0) AS latestAddedSeconds
        FROM file_records
        WHERE category = 'DOCUMENT'
        GROUP BY folderName
        ORDER BY itemCount DESC, latestAddedSeconds DESC
        """,
    )
    fun observeDocumentFolders(): Flow<List<FolderCountRow>>

    @Query(
        """
        SELECT COALESCE(NULLIF(TRIM(bucketName), ''), 'Other') AS folderName,
               COUNT(*) AS itemCount,
               COALESCE(MAX(dateAddedSeconds), 0) AS latestAddedSeconds
        FROM file_records
        WHERE category = 'AUDIO'
        GROUP BY folderName
        ORDER BY itemCount DESC, latestAddedSeconds DESC
        """,
    )
    fun observeAudioFolders(): Flow<List<FolderCountRow>>

    @RawQuery(observedEntities = [FileRecordEntity::class])
    suspend fun queryRaw(query: SupportSQLiteQuery): List<FileRecordEntity>

    @RawQuery
    suspend fun countRaw(query: SupportSQLiteQuery): Int
}
