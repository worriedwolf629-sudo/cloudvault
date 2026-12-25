package com.cloudvault.app.data.media

import android.content.Context
import android.net.Uri
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.data.security.PayloadKeyStore
import com.cloudvault.app.domain.backend.BackendRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ResolvedMediaSource {
    data class Ready(val uri: Uri, val isFromCloudCache: Boolean) : ResolvedMediaSource
    data class Error(val message: String) : ResolvedMediaSource
}

sealed interface ResolvedFileResult {
    data class Ready(val file: File?, val contentUriString: String?, val isFromCloudCache: Boolean) : ResolvedFileResult
    data class Error(val message: String) : ResolvedFileResult
}

@Singleton
class MediaPlaybackResolver @Inject constructor(
    @ApplicationContext private val context: Context,
    backendAccountDao: BackendAccountDao,
    backendRegistry: BackendRegistry,
    payloadKeyStore: PayloadKeyStore,
) {
    private val core = MediaFileFetcher(
        cacheRoot = File(context.cacheDir, "media_cache"),
        backendAccountDao = backendAccountDao,
        backendRegistry = backendRegistry,
        isContentUriReadable = { uriString ->
            runCatching {
                val uri = Uri.parse(uriString)
                if (uri.scheme == "file") {
                    val f = uri.path?.let(::File)
                    f != null && f.exists() && f.canRead()
                } else {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                }
            }.getOrDefault(false)
        },
        cryptoEngine = payloadKeyStore.engine,
    )

    suspend fun resolveForPlayback(
        record: FileRecordEntity,
        onDownloadProgress: suspend (bytesDone: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): ResolvedMediaSource {
        return when (val result = core.resolveFile(record, onDownloadProgress)) {
            is ResolvedFileResult.Error -> ResolvedMediaSource.Error(result.message)
            is ResolvedFileResult.Ready -> {
                val uri = result.file?.let { Uri.fromFile(it) }
                    ?: Uri.parse(result.contentUriString!!)
                ResolvedMediaSource.Ready(uri, result.isFromCloudCache)
            }
        }
    }
}

/**
 * Pure JVM-testable media resolution, remote download fetcher, and transparent AES-256-GCM decryptor.
 */
class MediaFileFetcher(
    private val cacheRoot: File,
    private val backendAccountDao: BackendAccountDao,
    private val backendRegistry: BackendRegistry,
    private val isContentUriReadable: (String) -> Boolean = { false },
    private val cryptoEngine: PayloadCryptoEngine? = null,
) {
    suspend fun resolveFile(
        record: FileRecordEntity,
        onDownloadProgress: suspend (bytesDone: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): ResolvedFileResult {
        if (!record.localDeleted) {
            record.localPath?.let { path ->
                val localFile = File(path)
                if (localFile.exists() && localFile.canRead() && localFile.length() > 0L) {
                    return ResolvedFileResult.Ready(localFile, null, isFromCloudCache = false)
                }
            }
            if (isContentUriReadable(record.contentUri)) {
                return ResolvedFileResult.Ready(null, record.contentUri, isFromCloudCache = false)
            }
        }

        cacheRoot.mkdirs()
        val safeName = record.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val cachedFile = File(cacheRoot, "${record.sha256.take(16)}_$safeName")
        if (cachedFile.exists() && cachedFile.length() == record.sizeBytes && record.sizeBytes > 0L) {
            return ResolvedFileResult.Ready(cachedFile, null, isFromCloudCache = true)
        }

        val remoteId = record.remoteId
            ?: return ResolvedFileResult.Error("Local file unavailable and no remote backup exists")
        val accountId = record.targetAccountId
            ?: return ResolvedFileResult.Error("Missing target storage account for remote file")
        val account = backendAccountDao.getById(accountId)
            ?: return ResolvedFileResult.Error("Storage account #$accountId no longer exists")

        val backend = backendRegistry.get(account.backendType)
        val isEncrypted = !record.encryptionMetadata.isNullOrBlank()
        val downloadTarget = if (isEncrypted) {
            File(cacheRoot, "${record.sha256.take(16)}_$safeName.enc.tmp")
        } else {
            cachedFile
        }

        val result = backend.download(
            account = account,
            remoteId = remoteId,
            remoteMetadata = record.remoteMetadata,
            destination = downloadTarget,
            onProgress = { p -> onDownloadProgress(p.bytesTransferred, p.totalBytes) },
        )

        return result.fold(
            onSuccess = { downloadedFile ->
                if (isEncrypted) {
                    val engine = cryptoEngine
                        ?: return ResolvedFileResult.Error("File is encrypted but no decryption key engine is available")
                    runCatching {
                        engine.decryptFile(downloadedFile, cachedFile, record.encryptionMetadata!!)
                        downloadedFile.delete()
                        ResolvedFileResult.Ready(cachedFile, null, isFromCloudCache = true)
                    }.getOrElse { err ->
                        downloadedFile.delete()
                        ResolvedFileResult.Error("Decryption failed: ${err.message}")
                    }
                } else {
                    ResolvedFileResult.Ready(downloadedFile, null, isFromCloudCache = true)
                }
            },
            onFailure = { err ->
                downloadTarget.delete()
                ResolvedFileResult.Error(err.message ?: "Failed to download from ${account.backendType}")
            },
        )
    }
}
