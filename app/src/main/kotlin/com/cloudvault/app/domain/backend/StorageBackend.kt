package com.cloudvault.app.domain.backend

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import java.io.File

/**
 * Stable abstraction across cloud storage providers (Telegram, Google Drive, Fake).
 */
interface StorageBackend {
    val backendType: BackendType

    suspend fun upload(
        account: BackendAccountEntity,
        request: UploadRequest,
        onProgress: suspend (UploadProgress) -> Unit = {},
    ): Result<UploadResult>

    suspend fun download(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        destination: File,
        onProgress: suspend (UploadProgress) -> Unit = {},
    ): Result<File>

    suspend fun delete(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
    ): Result<Unit>

    suspend fun getQuota(
        account: BackendAccountEntity,
    ): Result<StorageQuota>
}

