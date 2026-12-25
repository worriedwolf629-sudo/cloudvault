package com.cloudvault.app.data.remote.telegram

import android.content.Context
import android.net.Uri
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.backend.RangeStreamCapable
import com.cloudvault.app.domain.backend.StorageBackend
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.ProviderHealthStatus
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.model.UploadProgress
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.model.UploadResult
import com.cloudvault.app.util.BackoffPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Telegram [StorageBackend] powered by TDLib.
 * Splits files over ~1.9 GiB into sequential parts, checkpoints completed parts for resume,
 * throttles calls, retries transient/FLOOD_WAIT errors with exponential backoff, and supports
 * byte-range streaming downloads.
 */
@Singleton
class TelegramStorageBackend @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tdLib: TdLibClientManager,
    private val chunker: FileChunker,
) : StorageBackend, RangeStreamCapable {

    override val backendType: BackendType = BackendType.TELEGRAM

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun upload(
        account: BackendAccountEntity,
        request: UploadRequest,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<UploadResult> = runCatching {
        val channelId = account.channelId
            ?: tdLib.createPrivateBackupChannel().getOrThrow()

        val slices = chunker.computeSlices(request.sizeBytes)
        val resumeState = request.existingResumeState?.let { raw ->
            runCatching { json.decodeFromString<TelegramUploadResumeState>(raw) }.getOrNull()
        }
        val completedByIndex = resumeState?.completedParts
            ?.associateBy { it.partIndex }
            ?.toMutableMap()
            ?: mutableMapOf()

        var uploadedOffsetBase = completedByIndex.values.sumOf { it.lengthBytes }
        onProgress(UploadProgress(uploadedOffsetBase, request.sizeBytes))

        val stagingDir = File(context.cacheDir, "tg_staging/${request.localFileId}").apply { mkdirs() }
        try {
            for (slice in slices) {
                if (completedByIndex.containsKey(slice.partIndex)) {
                    continue
                }

                val partName = if (slice.totalParts == 1) {
                    request.fileName
                } else {
                    "${request.fileName}.part${slice.partIndex + 1}of${slice.totalParts}"
                }
                val partFile = File(stagingDir, partName)

                val partSha = openSourceStream(request)?.use { input ->
                    chunker.writePartToTempFile(
                        sourceStream = input,
                        offsetBytes = slice.offsetBytes,
                        lengthBytes = slice.lengthBytes,
                        destinationFile = partFile,
                    )
                } ?: throw IllegalStateException("Cannot open source stream for ${request.fileName}")

                val caption = when {
                    request.isMetadataBackup -> "CloudVault_Snapshot | ${request.fileName}"
                    !request.encryptionMetadata.isNullOrBlank() -> "CloudVault | ${request.fileName} | part ${slice.partIndex + 1}/${slice.totalParts} | enc"
                    else -> "CloudVault | ${request.fileName} | part ${slice.partIndex + 1}/${slice.totalParts} | sha256:${request.sha256}"
                }

                val (messageId, remoteFileId) = BackoffPolicy.retryWithBackoff(maxAttempts = 4) {
                    tdLib.sendDocument(
                        chatId = channelId,
                        localFile = partFile,
                        caption = caption,
                        onProgress = { partTransferred, _ ->
                            val overall = (uploadedOffsetBase + partTransferred).coerceAtMost(request.sizeBytes)
                            onProgress(UploadProgress(overall, request.sizeBytes))
                        },
                    ).getOrThrow()
                }

                partFile.delete()
                uploadedOffsetBase += slice.lengthBytes

                val splitPart = SplitPart(
                    partIndex = slice.partIndex,
                    totalParts = slice.totalParts,
                    offsetBytes = slice.offsetBytes,
                    lengthBytes = slice.lengthBytes,
                    partSha256 = partSha,
                    remoteMessageId = messageId,
                    remoteFileId = remoteFileId,
                )
                completedByIndex[slice.partIndex] = splitPart

                val checkpoint = json.encodeToString(
                    TelegramUploadResumeState(
                        channelId = channelId,
                        completedParts = completedByIndex.values.sortedBy { it.partIndex },
                    ),
                )
                request.onCheckpoint(checkpoint)
                onProgress(UploadProgress(uploadedOffsetBase, request.sizeBytes))

                if (slice.partIndex < slice.totalParts - 1) {
                    delay(INTER_PART_THROTTLE_MS)
                }
            }
        } finally {
            stagingDir.deleteRecursively()
        }

        val orderedParts = completedByIndex.values.sortedBy { it.partIndex }
        val manifest = SplitManifest(
            originalFileName = request.fileName,
            mimeType = request.mimeType,
            totalSizeBytes = request.sizeBytes,
            sha256 = request.sha256,
            channelId = channelId,
            parts = orderedParts,
        )
        val manifestJson = json.encodeToString(manifest)
        val primaryRemoteId = orderedParts.joinToString(",") { "${channelId}:${it.remoteMessageId}" }

        UploadResult(
            remoteId = primaryRemoteId,
            remoteMetadata = manifestJson,
            uploadedBytes = request.sizeBytes,
            verifiedRemoteSizeBytes = orderedParts.sumOf { it.lengthBytes },
        )
    }

    override suspend fun download(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        destination: File,
        onProgress: suspend (UploadProgress) -> Unit,
    ): Result<File> = runCatching {
        val manifest = remoteMetadata?.let {
            runCatching { json.decodeFromString<SplitManifest>(it) }.getOrNull()
        }

        if (manifest == null) {
            val (chatId, msgId) = parseSingleRemoteRef(remoteId, account.channelId)
            return@runCatching tdLib.downloadMessageDocument(
                chatId = chatId,
                messageId = msgId,
                destination = destination,
                onProgress = { done, total -> onProgress(UploadProgress(done, total)) },
            ).getOrThrow()
        }

        val partFiles = mutableListOf<File>()
        val tempDir = File(context.cacheDir, "tg_dl_${manifest.sha256.take(12)}").apply { mkdirs() }
        try {
            var accumulated = 0L
            for (part in manifest.parts.sortedBy { it.partIndex }) {
                val partTarget = File(tempDir, "part_${part.partIndex}")
                tdLib.downloadMessageDocument(
                    chatId = manifest.channelId,
                    messageId = part.remoteMessageId,
                    destination = partTarget,
                    onProgress = { partDone, _ ->
                        onProgress(UploadProgress(accumulated + partDone, manifest.totalSizeBytes))
                    },
                ).getOrThrow()
                accumulated += part.lengthBytes
                partFiles += partTarget
            }
            chunker.reassembleParts(partFiles, destination)
            onProgress(UploadProgress(manifest.totalSizeBytes, manifest.totalSizeBytes))
            destination
        } finally {
            tempDir.deleteRecursively()
        }
    }

    override suspend fun openRangeStream(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
        byteRange: ByteRange?,
    ): Result<InputStream> = runCatching {
        val tempFile = File.createTempFile("tg_range_", ".bin", context.cacheDir)
        download(account, remoteId, remoteMetadata, tempFile).getOrThrow()
        if (byteRange == null) {
            return@runCatching object : FileInputStream(tempFile) {
                override fun close() {
                    try {
                        super.close()
                    } finally {
                        tempFile.delete()
                    }
                }
            }
        }
        val raf = RandomAccessFile(tempFile, "r")
        raf.seek(byteRange.start.coerceAtMost(tempFile.length()))
        val maxBytes = byteRange.endInclusive?.let { (it - byteRange.start + 1L).coerceAtLeast(0L) } ?: Long.MAX_VALUE
        var remaining = maxBytes
        object : InputStream() {
            override fun read(): Int {
                if (remaining <= 0L) return -1
                val b = raf.read()
                if (b != -1) remaining--
                return b
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining <= 0L) return -1
                val toRead = minOf(len.toLong(), remaining).toInt()
                val n = raf.read(b, off, toRead)
                if (n > 0) remaining -= n.toLong()
                return n
            }

            override fun close() {
                try {
                    raf.close()
                } finally {
                    tempFile.delete()
                }
            }
        }
    }

    override suspend fun checkHealth(account: BackendAccountEntity): Result<ProviderHealthStatus> {
        val auth = tdLib.authState.value
        val healthy = auth is TelegramAuthState.Ready && account.channelId != null
        val status = when {
            auth is TelegramAuthState.NeedsApiKeys || auth is TelegramAuthState.WaitPhoneNumber -> AccountStatus.AUTH_EXPIRED
            auth is TelegramAuthState.Error && auth.message.contains("FLOOD_WAIT", ignoreCase = true) -> AccountStatus.RATE_LIMITED
            healthy -> AccountStatus.ACTIVE
            else -> account.status
        }
        return Result.success(
            ProviderHealthStatus(
                isHealthy = healthy,
                status = status,
                message = auth::class.simpleName,
            ),
        )
    }

    override suspend fun delete(
        account: BackendAccountEntity,
        remoteId: String,
        remoteMetadata: String?,
    ): Result<Unit> = runCatching {
        val manifest = remoteMetadata?.let {
            runCatching { json.decodeFromString<SplitManifest>(it) }.getOrNull()
        }
        if (manifest != null) {
            val messageIds = manifest.parts.map { it.remoteMessageId }
            tdLib.deleteMessages(manifest.channelId, messageIds).getOrThrow()
        } else {
            val (chatId, msgId) = parseSingleRemoteRef(remoteId, account.channelId)
            tdLib.deleteMessages(chatId, listOf(msgId)).getOrThrow()
        }
    }

    override suspend fun getQuota(account: BackendAccountEntity): Result<StorageQuota> {
        return Result.success(
            StorageQuota(
                usedBytes = account.appUsedBytes,
                totalBytes = Long.MAX_VALUE,
                appUsedBytes = account.appUsedBytes,
                isUnlimited = true,
            ),
        )
    }

    private fun openSourceStream(request: UploadRequest): InputStream? {
        request.localPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.canRead()) return FileInputStream(f)
        }
        return runCatching {
            context.contentResolver.openInputStream(Uri.parse(request.contentUri))
        }.getOrNull()
    }

    private fun parseSingleRemoteRef(remoteId: String, fallbackChannelId: Long?): Pair<Long, Long> {
        val first = remoteId.split(",").first().trim()
        val parts = first.split(":")
        return if (parts.size == 2) {
            parts[0].toLong() to parts[1].toLong()
        } else {
            val chatId = fallbackChannelId ?: throw IllegalStateException("Missing Telegram channelId")
            chatId to first.toLong()
        }
    }

    private companion object {
        const val INTER_PART_THROTTLE_MS = 500L
    }
}
