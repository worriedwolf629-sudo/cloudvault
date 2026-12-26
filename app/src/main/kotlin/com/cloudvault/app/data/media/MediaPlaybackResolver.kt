package com.cloudvault.app.data.media

import android.content.Context
import android.net.Uri
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.data.security.PayloadKeyStore
import com.cloudvault.app.domain.backend.BackendRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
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
    private val appPreferences: AppPreferences,
) {
    private val cacheRoot = File(context.cacheDir, "media_cache")

    private val core = MediaFileFetcher(
        cacheRoot = cacheRoot,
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
    ): ResolvedMediaSource = withContext(Dispatchers.IO) {
        val maxCacheMb = runCatching { appPreferences.settings.first().audioCacheMaxMb }.getOrDefault(200)
        when (val result = core.resolveFile(record, onDownloadProgress, maxCacheBytes = maxCacheMb * 1024L * 1024L)) {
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
        maxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES,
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
            cachedFile.setLastModified(System.currentTimeMillis())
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
                        cachedFile.setLastModified(System.currentTimeMillis())
                        enforceCacheLruLimit(cacheRoot, maxCacheBytes, keepFile = cachedFile)
                        ResolvedFileResult.Ready(cachedFile, null, isFromCloudCache = true)
                    }.getOrElse { err ->
                        downloadedFile.delete()
                        ResolvedFileResult.Error("Decryption failed: ${err.message}")
                    }
                } else {
                    downloadedFile.setLastModified(System.currentTimeMillis())
                    enforceCacheLruLimit(cacheRoot, maxCacheBytes, keepFile = downloadedFile)
                    ResolvedFileResult.Ready(downloadedFile, null, isFromCloudCache = true)
                }
            },
            onFailure = { err ->
                downloadTarget.delete()
                ResolvedFileResult.Error(err.message ?: "Failed to download from ${account.backendType}")
            },
        )
    }

    companion object {
        const val DEFAULT_MAX_CACHE_BYTES = 200L * 1024L * 1024L

        fun enforceCacheLruLimit(cacheDir: File, maxBytes: Long, keepFile: File? = null) {
            if (maxBytes <= 0L || !cacheDir.exists()) return
            val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes <= maxBytes) return
            val oldestFirst = files.sortedBy { it.lastModified() }
            for (file in oldestFirst) {
                if (totalBytes <= maxBytes) break
                if (keepFile != null && file.canonicalPath == keepFile.canonicalPath) continue
                val size = file.length()
                if (file.delete()) {
                    totalBytes -= size
                }
            }
        }
    }
}
