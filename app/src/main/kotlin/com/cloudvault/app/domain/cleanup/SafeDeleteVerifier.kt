package com.cloudvault.app.domain.cleanup

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.util.Sha256Hasher
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DeleteVerificationResult {
    data class Verified(val record: FileRecordEntity) : DeleteVerificationResult
    data class Rejected(val record: FileRecordEntity, val reason: String) : DeleteVerificationResult
}

data class SafeDeletePlan(
    val verified: List<FileRecordEntity>,
    val rejected: List<DeleteVerificationResult.Rejected>,
) {
    val reclaimableBytes: Long get() = verified.sumOf { it.sizeBytes }
}

/**
 * Verifies that a local file has a matching, intact remote backup before local deletion
 * is ever permitted.
 */
@Singleton
class SafeDeleteVerifier @Inject constructor(
    private val backendAccountDao: BackendAccountDao,
    private val backendRegistry: BackendRegistry,
) {
    suspend fun verifyRecord(
        record: FileRecordEntity,
        strictMode: Boolean,
        tempDir: File,
    ): DeleteVerificationResult {
        if (record.localDeleted) {
            return DeleteVerificationResult.Rejected(record, "Local copy already deleted")
        }
        if (record.status != FileStatus.UPLOADED) {
            return DeleteVerificationResult.Rejected(
                record,
                "Upload status is ${record.status.name}; only UPLOADED files can be freed",
            )
        }
        val remoteId = record.remoteId
        if (remoteId.isNullOrBlank()) {
            return DeleteVerificationResult.Rejected(record, "Missing remote record ID")
        }
        val accountId = record.targetAccountId
            ?: return DeleteVerificationResult.Rejected(record, "Missing target backend account")
        if (record.sizeBytes <= 0L || record.remoteSizeBytes == null || record.remoteSizeBytes != record.sizeBytes) {
            return DeleteVerificationResult.Rejected(
                record,
                "Remote size (${record.remoteSizeBytes}) does not match local size (${record.sizeBytes})",
            )
        }

        val account = backendAccountDao.getById(accountId)
            ?: return DeleteVerificationResult.Rejected(record, "Backend account #$accountId not found")

        if (strictMode) {
            tempDir.mkdirs()
            val probeFile = File(tempDir, "verify_${record.id}_${System.nanoTime()}.tmp")
            try {
                val backend = backendRegistry.get(account.backendType)
                val downloadResult = backend.download(
                    account = account,
                    remoteId = remoteId,
                    remoteMetadata = record.remoteMetadata,
                    destination = probeFile,
                )
                val file = downloadResult.getOrElse { err ->
                    return DeleteVerificationResult.Rejected(
                        record,
                        "Strict mode download failed: ${err.message}",
                    )
                }
                if (file.length() != record.sizeBytes) {
                    return DeleteVerificationResult.Rejected(
                        record,
                        "Strict mode size mismatch: remote=${file.length()}, expected=${record.sizeBytes}",
                    )
                }
                val remoteSha = Sha256Hasher.hash(file)
                if (!remoteSha.equals(record.sha256, ignoreCase = true)) {
                    return DeleteVerificationResult.Rejected(
                        record,
                        "Strict mode SHA-256 mismatch",
                    )
                }
            } finally {
                probeFile.delete()
            }
        }

        return DeleteVerificationResult.Verified(record)
    }

    suspend fun buildSafeDeletePlan(
        candidates: List<FileRecordEntity>,
        strictMode: Boolean,
        tempDir: File,
    ): SafeDeletePlan {
        val verified = mutableListOf<FileRecordEntity>()
        val rejected = mutableListOf<DeleteVerificationResult.Rejected>()

        for (candidate in candidates) {
            when (val result = verifyRecord(candidate, strictMode, tempDir)) {
                is DeleteVerificationResult.Verified -> verified += result.record
                is DeleteVerificationResult.Rejected -> rejected += result
            }
        }
        return SafeDeletePlan(verified = verified, rejected = rejected)
    }

    /**
     * Guards deletion execution so [deleteHandler] NEVER receives an unverified record.
     */
    suspend fun executeVerifiedDeletes(
        candidates: List<FileRecordEntity>,
        strictMode: Boolean,
        tempDir: File,
        deleteHandler: suspend (List<FileRecordEntity>) -> Int,
    ): Pair<SafeDeletePlan, Int> {
        val plan = buildSafeDeletePlan(candidates, strictMode, tempDir)
        if (plan.verified.isEmpty()) {
            return plan to 0
        }
        val deletedCount = deleteHandler(plan.verified)
        return plan to deletedCount
    }
}

