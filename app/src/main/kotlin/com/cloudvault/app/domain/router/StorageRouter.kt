package com.cloudvault.app.domain.router

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Selects a destination [BackendAccountEntity] according to user priority or most free space,
 * skipping disabled/unauthenticated accounts and any account whose provider quota or user cap
 * would be exceeded by [fileSizeBytes].
 */
@Singleton
class StorageRouter @Inject constructor() {

    fun selectDestination(
        accounts: List<BackendAccountEntity>,
        fileSizeBytes: Long,
        strategy: RoutingStrategy,
        preferredAccountId: Long? = null,
        preferredBackendType: BackendType? = null,
        requireAuthenticated: Boolean = true,
    ): BackendAccountEntity? {
        if (fileSizeBytes < 0L) return null

        val eligible = accounts.filter { account ->
            isEligible(
                account = account,
                fileSizeBytes = fileSizeBytes,
                requireAuthenticated = requireAuthenticated,
            )
        }
        if (eligible.isEmpty()) return null

        if (preferredAccountId != null) {
            eligible.firstOrNull { it.id == preferredAccountId }?.let { return it }
        }

        val candidates = if (preferredBackendType != null) {
            eligible.filter { it.backendType == preferredBackendType }.ifEmpty { eligible }
        } else {
            eligible
        }

        return when (strategy) {
            RoutingStrategy.PRIORITY -> candidates.sortedWith(
                compareBy<BackendAccountEntity> { it.priority }
                    .thenByDescending { remainingEffectiveBytes(it) }
                    .thenBy { it.id },
            ).firstOrNull()

            RoutingStrategy.MOST_FREE_SPACE,
            RoutingStrategy.SMART_TIERED -> candidates.sortedWith(
                compareByDescending<BackendAccountEntity> { remainingEffectiveBytes(it) }
                    .thenBy { it.priority }
                    .thenBy { it.id },
            ).firstOrNull()
        }
    }

    fun isEligible(
        account: BackendAccountEntity,
        fileSizeBytes: Long,
        requireAuthenticated: Boolean = true,
    ): Boolean {
        if (!account.isEnabled) return false
        if (requireAuthenticated && !account.isAuthenticated) return false
        if (fileSizeBytes < 0L) return false

        return fileSizeBytes <= remainingEffectiveBytes(account)
    }

    fun remainingEffectiveBytes(account: BackendAccountEntity): Long {
        val quotaRemaining = if (account.totalBytes == Long.MAX_VALUE) {
            Long.MAX_VALUE
        } else {
            (account.totalBytes - account.usedBytes).coerceAtLeast(0L)
        }

        val capRemaining = account.capBytes?.let { cap ->
            val effectiveUsed = maxOf(account.usedBytes, account.appUsedBytes)
            (cap - effectiveUsed).coerceAtLeast(0L)
        } ?: Long.MAX_VALUE

        return minOf(quotaRemaining, capRemaining)
    }
}

