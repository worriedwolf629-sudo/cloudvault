package com.cloudvault.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import kotlinx.coroutines.flow.Flow

@Dao
interface BackendAccountDao {
    @Query("SELECT * FROM backend_accounts ORDER BY priority ASC, id ASC")
    fun observeAll(): Flow<List<BackendAccountEntity>>

    @Query("SELECT * FROM backend_accounts ORDER BY priority ASC, id ASC")
    suspend fun getAll(): List<BackendAccountEntity>

    @Query("SELECT * FROM backend_accounts WHERE id = :id")
    suspend fun getById(id: Long): BackendAccountEntity?

    @Query("SELECT * FROM backend_accounts WHERE backendType = :type ORDER BY priority ASC, id ASC")
    suspend fun getByType(type: BackendType): List<BackendAccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: BackendAccountEntity): Long

    @Update
    suspend fun update(account: BackendAccountEntity)

    @Update
    suspend fun updateAll(accounts: List<BackendAccountEntity>)

    @Query("DELETE FROM backend_accounts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE backend_accounts SET usedBytes = :usedBytes, totalBytes = :totalBytes, appUsedBytes = :appUsedBytes, lastQuotaSyncAt = :syncedAt WHERE id = :id")
    suspend fun updateQuota(
        id: Long,
        usedBytes: Long,
        totalBytes: Long,
        appUsedBytes: Long,
        syncedAt: Long,
    )

    @Query("UPDATE backend_accounts SET appUsedBytes = appUsedBytes + :deltaBytes, usedBytes = usedBytes + :deltaBytes WHERE id = :id")
    suspend fun incrementUsage(id: Long, deltaBytes: Long)

    @Query("UPDATE backend_accounts SET status = :status, rateLimitedUntilMillis = :rateLimitedUntilMillis WHERE id = :id")
    suspend fun updateStatus(
        id: Long,
        status: AccountStatus,
        rateLimitedUntilMillis: Long? = null,
    )
}
