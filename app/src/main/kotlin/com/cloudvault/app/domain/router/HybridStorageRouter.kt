package com.cloudvault.app.domain.router

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import javax.inject.Inject
import javax.inject.Singleton

data class DrivePoolQuotaSummary(
    val accountCount: Int,
    val totalBytes: Long,
    val usedBytes: Long,
    val effectiveCapBytes: Long,
    val freeBytes: Long,
    val utilizationRatio: Double,
)

data class RoutingPolicyConfig(
    val strategy: RoutingStrategy = RoutingStrategy.SMART_TIERED,
    val tieredThresholdBytes: Long = DEFAULT_TIERED_THRESHOLD_BYTES,
    val driveOverflowRatio: Double = DEFAULT_DRIVE_OVERFLOW_RATIO,
    val nowMillis: Long = System.currentTimeMillis(),
) {
    companion object {
        const val DEFAULT_TIERED_THRESHOLD_BYTES: Long = 50L * 1024L * 1024L // 50 MB
        const val DEFAULT_DRIVE_OVERFLOW_RATIO: Double = 0.90 // 90%
    }
}

data class RoutingRequest(
    val fileName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val isThumbnail: Boolean = false,
    val isMetadataBackup: Boolean = false,
    val preferredAccountId: Long? = null,
    val preferredBackendType: BackendType? = null,
    val requireAuthenticated: Boolean = true,
)

data class RoutingDecision(
    val account: BackendAccountEntity,
    val reason: String,
    val primaryProviderLabel: String,
)

/**
 * Unified VFS router implementing Smart Tiered Routing across Google Drive Pool & Telegram:
 * 1. Thumbnails & metadata backups -> Pooled Google Drive account with most free space.
 * 2. Standard media <= threshold (default 50 MB) and non-RAW -> Google Drive pool when pool < 90% full.
 * 3. Large videos, RAW photos, or overflow when Drive pool >= 90% full -> Telegram.
 * Also supports legacy PRIORITY and MOST_FREE_SPACE strategies via [StorageRouter].
 */
@Singleton
class HybridStorageRouter @Inject constructor(
    private val storageRouter: StorageRouter,
) {

    fun computeDrivePoolSummary(
        accounts: List<BackendAccountEntity>,
        nowMillis: Long = System.currentTimeMillis(),
    ): DrivePoolQuotaSummary {
        val driveAccounts = accounts.filter {
            it.backendType == BackendType.GOOGLE_DRIVE &&
                it.isEnabled &&
                it.isAuthenticated &&
                it.status != AccountStatus.AUTH_EXPIRED &&
                !isCurrentlyRateLimited(it, nowMillis)
        }
        if (driveAccounts.isEmpty()) {
            return DrivePoolQuotaSummary(0, 0L, 0L, 0L, 0L, 1.0)
        }

        var totalLimit = 0L
        var totalUsed = 0L
        var totalCap = 0L
        var totalFree = 0L

        for (acc in driveAccounts) {
            val effectiveLimit = if (acc.totalBytes == Long.MAX_VALUE) acc.capBytes ?: Long.MAX_VALUE else acc.totalBytes
            val effectiveCap = minOf(acc.capBytes ?: effectiveLimit, effectiveLimit)
            val used = maxOf(acc.usedBytes, acc.appUsedBytes)
            val free = storageRouter.remainingEffectiveBytes(acc)

            if (effectiveLimit != Long.MAX_VALUE) {
                totalLimit += effectiveLimit
            }
            if (effectiveCap != Long.MAX_VALUE) {
                totalCap += effectiveCap
            }
            totalUsed += used
            if (free != Long.MAX_VALUE) {
                totalFree += free
            }
        }

        val denominator = if (totalCap > 0L) totalCap else totalLimit
        val ratio = if (denominator > 0L) (totalUsed.toDouble() / denominator.toDouble()).coerceIn(0.0, 1.0) else 0.0

        return DrivePoolQuotaSummary(
            accountCount = driveAccounts.size,
            totalBytes = totalLimit,
            usedBytes = totalUsed,
            effectiveCapBytes = denominator,
            freeBytes = totalFree,
            utilizationRatio = ratio,
        )
    }

    fun selectDestination(
        accounts: List<BackendAccountEntity>,
        request: RoutingRequest,
        policy: RoutingPolicyConfig = RoutingPolicyConfig(),
    ): RoutingDecision? {
        if (request.fileSizeBytes < 0L) return null

        val healthyAccounts = accounts.filter { acc ->
            acc.status != AccountStatus.AUTH_EXPIRED &&
                !isCurrentlyRateLimited(acc, policy.nowMillis) &&
                storageRouter.isEligible(acc, request.fileSizeBytes, request.requireAuthenticated)
        }
        if (healthyAccounts.isEmpty()) return null

        // Explicit per-folder account override wins when healthy & eligible
        if (request.preferredAccountId != null) {
            healthyAccounts.firstOrNull { it.id == request.preferredAccountId }?.let { acc ->
                return RoutingDecision(
                    account = acc,
                    reason = "Matched per-folder account preference",
                    primaryProviderLabel = providerLabelFor(acc.backendType),
                )
            }
        }

        // Explicit per-folder backend override (e.g. WhatsApp -> Telegram) wins when healthy & eligible
        if (request.preferredBackendType != null) {
            val preferredMatches = healthyAccounts.filter { it.backendType == request.preferredBackendType }
            if (preferredMatches.isNotEmpty()) {
                val chosen = storageRouter.selectDestination(
                    accounts = preferredMatches,
                    fileSizeBytes = request.fileSizeBytes,
                    strategy = if (policy.strategy == RoutingStrategy.PRIORITY) {
                        RoutingStrategy.PRIORITY
                    } else {
                        RoutingStrategy.MOST_FREE_SPACE
                    },
                    requireAuthenticated = request.requireAuthenticated,
                )
                if (chosen != null) {
                    return RoutingDecision(
                        account = chosen,
                        reason = "Matched per-folder rule (${request.preferredBackendType.name})",
                        primaryProviderLabel = providerLabelFor(chosen.backendType),
                    )
                }
            }
        }

        // Legacy explicit strategies
        if (policy.strategy != RoutingStrategy.SMART_TIERED) {
            val chosen = storageRouter.selectDestination(
                accounts = healthyAccounts,
                fileSizeBytes = request.fileSizeBytes,
                strategy = policy.strategy,
                requireAuthenticated = request.requireAuthenticated,
            ) ?: return null
            return RoutingDecision(
                account = chosen,
                reason = "Selected by ${policy.strategy.name}",
                primaryProviderLabel = providerLabelFor(chosen.backendType),
            )
        }

        // Smart Tiered Routing
        val driveCandidates = healthyAccounts.filter { it.backendType == BackendType.GOOGLE_DRIVE }
        val telegramCandidates = healthyAccounts.filter { it.backendType == BackendType.TELEGRAM }
        val fakeCandidates = healthyAccounts.filter { it.backendType == BackendType.FAKE }
        val drivePoolSummary = computeDrivePoolSummary(accounts, policy.nowMillis)

        // Rule 1: Thumbnails and metadata backups -> pooled Google Drive (most free space)
        if (request.isThumbnail || request.isMetadataBackup) {
            pickMostFree(driveCandidates)?.let { acc ->
                return RoutingDecision(acc, "Low-latency Google Drive pool for thumbnail/metadata", "GDRIVE_POOL")
            }
            pickMostFree(telegramCandidates)?.let { acc ->
                return RoutingDecision(acc, "Fallback to Telegram (no eligible Google Drive)", "TELEGRAM")
            }
            return pickMostFree(fakeCandidates)?.let {
                RoutingDecision(it, "Fallback to Fake backend", "FAKE")
            }
        }

        val isRaw = isRawMedia(request.fileName, request.mimeType)
        val exceedsThreshold = request.fileSizeBytes > policy.tieredThresholdBytes
        val drivePoolNearFull = drivePoolSummary.accountCount > 0 &&
            drivePoolSummary.utilizationRatio >= policy.driveOverflowRatio

        // Rule 3: Large videos, RAW files, or Drive pool >= 90% capacity -> Telegram
        if (isRaw || exceedsThreshold || drivePoolNearFull) {
            val reason = when {
                isRaw -> "RAW media routed to Telegram unlimited vault"
                exceedsThreshold -> "File exceeds tiered threshold (${policy.tieredThresholdBytes / (1024 * 1024)} MB) -> Telegram"
                else -> "Google Drive pool >= ${(policy.driveOverflowRatio * 100).toInt()}% full -> overflow to Telegram"
            }
            pickMostFree(telegramCandidates)?.let { acc ->
                return RoutingDecision(acc, reason, "TELEGRAM")
            }
            // Fallback to Drive pool if Telegram is unavailable
            pickMostFree(driveCandidates)?.let { acc ->
                return RoutingDecision(acc, "$reason (fallback to Drive pool)", "GDRIVE_POOL")
            }
            return pickMostFree(fakeCandidates)?.let {
                RoutingDecision(it, "$reason (fallback to Fake backend)", "FAKE")
            }
        }

        // Rule 2: Standard photos/videos under threshold -> Google Drive account with most free space
        pickMostFree(driveCandidates)?.let { acc ->
            return RoutingDecision(
                account = acc,
                reason = "Standard media <= ${policy.tieredThresholdBytes / (1024 * 1024)} MB -> most free Drive account",
                primaryProviderLabel = "GDRIVE_POOL",
            )
        }
        pickMostFree(telegramCandidates)?.let { acc ->
            return RoutingDecision(acc, "No Google Drive available -> Telegram", "TELEGRAM")
        }
        return pickMostFree(fakeCandidates)?.let {
            RoutingDecision(it, "No Google Drive/Telegram available -> Fake backend", "FAKE")
        }
    }

    private fun pickMostFree(accounts: List<BackendAccountEntity>): BackendAccountEntity? {
        return accounts.sortedWith(
            compareByDescending<BackendAccountEntity> { storageRouter.remainingEffectiveBytes(it) }
                .thenBy { it.priority }
                .thenBy { it.id },
        ).firstOrNull()
    }

    private fun isCurrentlyRateLimited(account: BackendAccountEntity, nowMillis: Long): Boolean {
        if (account.status != AccountStatus.RATE_LIMITED) return false
        val until = account.rateLimitedUntilMillis ?: return true
        return until > nowMillis
    }

    private fun providerLabelFor(type: BackendType): String = when (type) {
        BackendType.GOOGLE_DRIVE -> "GDRIVE_POOL"
        BackendType.TELEGRAM -> "TELEGRAM"
        BackendType.FAKE -> "FAKE"
    }

    companion object {
        private val RAW_EXTENSIONS = setOf("dng", "raw", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "srw")

        fun isRawMedia(fileName: String, mimeType: String): Boolean {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            if (ext in RAW_EXTENSIONS) return true
            val mime = mimeType.lowercase()
            return mime.contains("x-adobe-dng") || mime.contains("x-canon-cr") ||
                mime.contains("x-nikon-nef") || mime.contains("x-sony-arw") ||
                mime.contains("raw")
        }
    }
}
