package com.cloudvault.app.data.local

import androidx.room.TypeConverter
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory

class Converters {
    @TypeConverter
    fun fromBackendType(value: BackendType): String = value.name

    @TypeConverter
    fun toBackendType(value: String): BackendType = BackendType.valueOf(value)

    @TypeConverter
    fun fromAccountStatus(value: AccountStatus): String = value.name

    @TypeConverter
    fun toAccountStatus(value: String): AccountStatus = runCatching { AccountStatus.valueOf(value) }
        .getOrDefault(AccountStatus.ACTIVE)

    @TypeConverter
    fun fromFileStatus(value: FileStatus): String = value.name

    @TypeConverter
    fun toFileStatus(value: String): FileStatus = FileStatus.valueOf(value)

    @TypeConverter
    fun fromMediaCategory(value: MediaCategory): String = value.name

    @TypeConverter
    fun toMediaCategory(value: String): MediaCategory = MediaCategory.valueOf(value)
}
