package com.cloudvault.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.ScreenshotIndexDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.local.entity.ScreenshotIndexEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity

@Database(
    entities = [
        BackendAccountEntity::class,
        FileRecordEntity::class,
        FolderRouteEntity::class,
        SyncQueueEntity::class,
        ScreenshotIndexEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class CloudVaultDatabase : RoomDatabase() {
    abstract fun backendAccountDao(): BackendAccountDao
    abstract fun fileRecordDao(): FileRecordDao
    abstract fun folderRouteDao(): FolderRouteDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun screenshotIndexDao(): ScreenshotIndexDao
}
