package com.cloudvault.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_queue ORDER BY priority ASC, nextRetryAt ASC, id ASC")
    fun observeAll(): Flow<List<SyncQueueEntity>>

    @Query("SELECT * FROM sync_queue ORDER BY priority ASC, nextRetryAt ASC, id ASC")
    suspend fun getAll(): List<SyncQueueEntity>

    @Query("SELECT * FROM sync_queue WHERE nextRetryAt <= :nowMillis ORDER BY priority ASC, createdAtMillis ASC, id ASC")
    suspend fun getDueItems(nowMillis: Long): List<SyncQueueEntity>

    @Query("SELECT * FROM sync_queue WHERE assetId = :assetId LIMIT 1")
    suspend fun getByAssetId(assetId: Long): SyncQueueEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SyncQueueEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<SyncQueueEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entry: SyncQueueEntity): Long

    @Query("DELETE FROM sync_queue WHERE assetId IN (:assetIds)")
    suspend fun deleteByAssetIds(assetIds: List<Long>)

    @Query(
        "UPDATE sync_queue SET retryCount = :retryCount, nextRetryAt = :nextRetryAt, lastError = :lastError, targetProvider = :targetProvider WHERE assetId = :assetId",
    )
    suspend fun scheduleRetry(
        assetId: Long,
        retryCount: Int,
        nextRetryAt: Long,
        lastError: String?,
        targetProvider: String,
    )

    @Query("DELETE FROM sync_queue WHERE assetId = :assetId")
    suspend fun deleteByAssetId(assetId: Long)

    @Query("UPDATE sync_queue SET nextRetryAt = 0, lastError = NULL WHERE assetId = :assetId")
    suspend fun resetRetryNow(assetId: Long)

    @Query("DELETE FROM sync_queue")
    suspend fun clearAll()
}
