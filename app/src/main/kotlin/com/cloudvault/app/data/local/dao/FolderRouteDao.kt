package com.cloudvault.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderRouteDao {
    @Query("SELECT * FROM folder_routes ORDER BY displayName ASC")
    fun observeAll(): Flow<List<FolderRouteEntity>>

    @Query("SELECT * FROM folder_routes ORDER BY displayName ASC")
    suspend fun getAll(): List<FolderRouteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(route: FolderRouteEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(routes: List<FolderRouteEntity>)

    @Query("DELETE FROM folder_routes WHERE folderKey = :folderKey")
    suspend fun deleteByKey(folderKey: String)
}

