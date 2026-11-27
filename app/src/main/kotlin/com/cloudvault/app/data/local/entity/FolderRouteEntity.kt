package com.cloudvault.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cloudvault.app.domain.model.BackendType

@Entity(tableName = "folder_routes")
data class FolderRouteEntity(
    @PrimaryKey
    val folderKey: String,
    val displayName: String,
    val preferredBackendType: BackendType? = null,
    val preferredAccountId: Long? = null,
    val isEnabled: Boolean = true,
)

