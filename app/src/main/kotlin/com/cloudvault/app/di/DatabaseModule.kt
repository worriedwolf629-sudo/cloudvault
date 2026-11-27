package com.cloudvault.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cloudvault.app.data.local.CloudVaultDatabase
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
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

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CloudVaultDatabase {
        return Room.databaseBuilder(
            context,
            CloudVaultDatabase::class.java,
            "cloudvault.db",
        )
            .addMigrations(MIGRATION_1_2)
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
}
