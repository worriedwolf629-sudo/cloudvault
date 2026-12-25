package com.cloudvault.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.cloudvault.app.domain.model.AccountStatus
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
    val status: AccountStatus = AccountStatus.ACTIVE,
    val rateLimitedUntilMillis: Long? = null,
    val authMode: String = "CREDENTIAL_MANAGER",
) {
    companion object {
        // Default 13 GB cap per Google Drive / Gmail account (leaves 2 GB free on 15 GB accounts; 10 accounts = 130 GB).
        const val DEFAULT_DRIVE_CAP_BYTES: Long = 13L * 1024L * 1024L * 1024L
        const val AUTH_MODE_CREDENTIAL_MANAGER = "CREDENTIAL_MANAGER"
        const val AUTH_MODE_BYO_REFRESH_TOKEN = "BYO_REFRESH_TOKEN"
        const val AUTH_MODE_TDLIB_SESSION = "TDLIB_SESSION"
    }
}
