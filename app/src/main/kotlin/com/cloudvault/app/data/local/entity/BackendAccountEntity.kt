package com.cloudvault.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cloudvault.app.domain.model.BackendType

@Entity(tableName = "backend_accounts")
data class BackendAccountEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val backendType: BackendType,
    val displayName: String,
    val accountIdentifier: String,
    val priority: Int = 0,
    val isEnabled: Boolean = true,
    val isAuthenticated: Boolean = false,
    val capBytes: Long? = null,
    val usedBytes: Long = 0L,
    val totalBytes: Long = Long.MAX_VALUE,
    val appUsedBytes: Long = 0L,
    val encryptedCredentials: String? = null,
    val channelId: Long? = null,
    val lastQuotaSyncAt: Long? = null,
) {
    companion object {
        const val DEFAULT_DRIVE_CAP_BYTES: Long = 14L * 1024L * 1024L * 1024L
    }
}

