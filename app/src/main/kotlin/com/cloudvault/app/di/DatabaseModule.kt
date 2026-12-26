package com.cloudvault.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cloudvault.app.data.local.CloudVaultDatabase
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.ScreenshotIndexDao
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

    fun createScreenshotFtsAndTriggers(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS `screenshot_fts` USING fts4(
                `assetId`,
                `ocrText`,
                `userNote`,
                `fileName`,
                `category`,
                notindexed=`assetId`
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trg_screenshot_ai` AFTER INSERT ON `screenshot_index` BEGIN
                INSERT INTO `screenshot_fts`(`assetId`, `ocrText`, `userNote`, `fileName`, `category`)
                SELECT NEW.`assetId`, NEW.`ocrText`, NEW.`userNote`, COALESCE(f.`fileName`, ''), NEW.`category`
                FROM `file_records` f WHERE f.`id` = NEW.`assetId`;
            END
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trg_screenshot_au` AFTER UPDATE OF `ocrText`, `userNote`, `category` ON `screenshot_index` BEGIN
                DELETE FROM `screenshot_fts` WHERE `assetId` = OLD.`assetId`;
                INSERT INTO `screenshot_fts`(`assetId`, `ocrText`, `userNote`, `fileName`, `category`)
                SELECT NEW.`assetId`, NEW.`ocrText`, NEW.`userNote`, COALESCE(f.`fileName`, ''), NEW.`category`
                FROM `file_records` f WHERE f.`id` = NEW.`assetId`;
            END
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trg_screenshot_ad` AFTER DELETE ON `screenshot_index` BEGIN
                DELETE FROM `screenshot_fts` WHERE `assetId` = OLD.`assetId`;
            END
            """.trimIndent(),
        )
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `screenshot_index` (
                    `assetId` INTEGER NOT NULL,
                    `category` TEXT NOT NULL DEFAULT 'other',
                    `manualOverride` INTEGER NOT NULL DEFAULT 0,
                    `ocrText` TEXT NOT NULL DEFAULT '',
                    `userNote` TEXT NOT NULL DEFAULT '',
                    `ocrStatus` TEXT NOT NULL DEFAULT 'PENDING',
                    `capturedAtMillis` INTEGER NOT NULL,
                    `indexedAtMillis` INTEGER,
                    PRIMARY KEY(`assetId`),
                    FOREIGN KEY(`assetId`) REFERENCES `file_records`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_screenshot_index_category` ON `screenshot_index` (`category`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_screenshot_index_capturedAtMillis` ON `screenshot_index` (`capturedAtMillis`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_screenshot_index_ocrStatus` ON `screenshot_index` (`ocrStatus`)")
            createScreenshotFtsAndTriggers(db)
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
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        createScreenshotFtsAndTriggers(db)
                    }
                },
            )
            .build()
    }

    @Provides
    fun provideScreenshotIndexDao(database: CloudVaultDatabase): ScreenshotIndexDao {
        return database.screenshotIndexDao()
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
