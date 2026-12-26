package com.cloudvault.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cloudvault.app.data.local.CloudVaultDatabase
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `folder_routes` (
                    `folderKey` TEXT NOT NULL,
                    `displayName` TEXT NOT NULL,
                    `preferredBackendType` TEXT,
                    `preferredAccountId` INTEGER,
                    `isEnabled` INTEGER NOT NULL,
                    PRIMARY KEY(`folderKey`)
                )
                """.trimIndent(),
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Storage account health & auth mode fields
            db.execSQL("ALTER TABLE `backend_accounts` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'ACTIVE'")
            db.execSQL("ALTER TABLE `backend_accounts` ADD COLUMN `rateLimitedUntilMillis` INTEGER")
            db.execSQL("ALTER TABLE `backend_accounts` ADD COLUMN `authMode` TEXT NOT NULL DEFAULT 'CREDENTIAL_MANAGER'")

            // Media asset EXIF, cloud thumbnail, provider & encryption metadata fields
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `width` INTEGER")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `height` INTEGER")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `durationMs` INTEGER")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `exifTakenAt` INTEGER")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `exifLatitude` REAL")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `exifLongitude` REAL")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `thumbnailRemoteRef` TEXT")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `thumbnailAccountId` INTEGER")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `primaryProvider` TEXT")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `encryptionIv` TEXT")
            db.execSQL("ALTER TABLE `file_records` ADD COLUMN `encryptionMetadata` TEXT")

            // Persistent retry & scheduling queue
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `sync_queue` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `assetId` INTEGER NOT NULL,
                    `targetProvider` TEXT NOT NULL,
                    `retryCount` INTEGER NOT NULL,
                    `nextRetryAt` INTEGER NOT NULL,
                    `lastError` TEXT,
                    `priority` INTEGER NOT NULL,
                    `createdAtMillis` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_queue_assetId` ON `sync_queue` (`assetId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_queue_nextRetryAt` ON `sync_queue` (`nextRetryAt`)")
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_category` ON `file_records` (`category`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_bucketName` ON `file_records` (`bucketName`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_mimeType` ON `file_records` (`mimeType`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_dateAddedSeconds` ON `file_records` (`dateAddedSeconds`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_dateModifiedSeconds` ON `file_records` (`dateModifiedSeconds`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_sizeBytes` ON `file_records` (`sizeBytes`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_records_category_dateAddedSeconds` ON `file_records` (`category`, `dateAddedSeconds`)")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CloudVaultDatabase {
        return Room.databaseBuilder(
            context,
            CloudVaultDatabase::class.java,
            "cloudvault.db",
        )
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()
    }

    @Provides
    fun provideBackendAccountDao(database: CloudVaultDatabase): BackendAccountDao {
        return database.backendAccountDao()
    }

    @Provides
    fun provideFileRecordDao(database: CloudVaultDatabase): FileRecordDao {
        return database.fileRecordDao()
    }

    @Provides
    fun provideFolderRouteDao(database: CloudVaultDatabase): FolderRouteDao {
        return database.folderRouteDao()
    }

    @Provides
    fun provideSyncQueueDao(database: CloudVaultDatabase): SyncQueueDao {
        return database.syncQueueDao()
    }
}
