package com.cloudvault.app.di

import android.content.Context
import androidx.room.Room
import com.cloudvault.app.data.local.CloudVaultDatabase
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): CloudVaultDatabase {
        return Room.databaseBuilder(
            context,
            CloudVaultDatabase::class.java,
            "cloudvault.db",
        ).build()
    }

    @Provides
    fun provideBackendAccountDao(database: CloudVaultDatabase): BackendAccountDao {
        return database.backendAccountDao()
    }

    @Provides
    fun provideFileRecordDao(database: CloudVaultDatabase): FileRecordDao {
        return database.fileRecordDao()
    }
}

