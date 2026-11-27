package com.cloudvault.app.di

import com.cloudvault.app.data.remote.drive.GoogleDriveStorageBackend
import com.cloudvault.app.data.remote.telegram.TelegramStorageBackend
import com.cloudvault.app.domain.backend.FakeStorageBackend
import com.cloudvault.app.domain.backend.StorageBackend
import com.cloudvault.app.domain.model.BackendType
import dagger.Binds
import dagger.MapKey
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap

@MapKey
annotation class BackendTypeKey(val value: BackendType)

@Module
@InstallIn(SingletonComponent::class)
abstract class BackendModule {

    @Binds
    @IntoMap
    @BackendTypeKey(BackendType.FAKE)
    abstract fun bindFakeStorageBackend(impl: FakeStorageBackend): StorageBackend

    @Binds
    @IntoMap
    @BackendTypeKey(BackendType.TELEGRAM)
    abstract fun bindTelegramStorageBackend(impl: TelegramStorageBackend): StorageBackend

    @Binds
    @IntoMap
    @BackendTypeKey(BackendType.GOOGLE_DRIVE)
    abstract fun bindGoogleDriveStorageBackend(impl: GoogleDriveStorageBackend): StorageBackend
}
