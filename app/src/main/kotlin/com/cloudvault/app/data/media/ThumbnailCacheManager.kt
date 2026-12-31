package com.cloudvault.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.MediaCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates and caches lightweight WebP thumbnails locally (falling back to any legacy cached JPEG).
 * Thumbnails persist locally so the timeline stays fast and browsable even after freeing local originals.
 */
@Singleton
class ThumbnailCacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileRecordDao: FileRecordDao,
) {
    private val thumbDir: File by lazy {
        File(context.cacheDir, "thumbnails").apply { mkdirs() }
    }
    // Persistent thumbnail directory that Android will NOT purge on low cache — keeps Cloud-Only previews visible forever.
    private val persistentThumbDir: File by lazy {
        File(context.filesDir, "cloud_thumbs").apply { mkdirs() }
    }

    fun getCachedThumbnailFile(record: FileRecordEntity): File? {
        val persistent = File(persistentThumbDir, "${record.sha256}.webp")
        if (persistent.exists() && persistent.length() > 0L) return persistent
        record.thumbnailPath?.let { path ->
            val existing = File(path)
            if (existing.exists() && existing.length() > 0L) return existing
        }
        val webp = File(thumbDir, "${record.sha256}.webp")
        if (webp.exists() && webp.length() > 0L) return webp
        val legacyJpg = File(thumbDir, "${record.sha256}.jpg")
        return if (legacyJpg.exists() && legacyJpg.length() > 0L) legacyJpg else null
    }

    /**
     * Ensures a durable WebP thumbnail is saved under filesDir/cloud_thumbs/ BEFORE deleting a phone
     * original, so cloud-only items remain crisp and visible in CloudVault even after cache clears.
     */
    suspend fun persistThumbnailForCloudOnly(record: FileRecordEntity): File? = withContext(Dispatchers.IO) {
        if (record.category != MediaCategory.IMAGE && record.category != MediaCategory.VIDEO) {
            return@withContext null
        }
        val persistent = File(persistentThumbDir, "${record.sha256}.webp")
        if (persistent.exists() && persistent.length() > 0L) {
            if (record.thumbnailPath != persistent.absolutePath) {
                fileRecordDao.updateThumbnailPath(record.id, persistent.absolutePath)
            }
            return@withContext persistent
        }
        val source = ensureThumbnail(record) ?: return@withContext null
        runCatching {
            if (source.canonicalPath != persistent.canonicalPath) {
                source.copyTo(persistent, overwrite = true)
            }
            fileRecordDao.updateThumbnailPath(record.id, persistent.absolutePath)
            persistent
        }.getOrNull()
    }

    suspend fun ensureThumbnail(record: FileRecordEntity): File? = withContext(Dispatchers.IO) {
        getCachedThumbnailFile(record)?.let { return@withContext it }
        if (record.category != MediaCategory.IMAGE && record.category != MediaCategory.VIDEO) {
            return@withContext null
        }

        val target = File(thumbDir, "${record.sha256}.webp")
        val uri = Uri.parse(record.contentUri)

        val bitmap: Bitmap? = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
                context.contentResolver.loadThumbnail(uri, Size(360, 360), null)
            } else if (record.category == MediaCategory.VIDEO) {
                val retriever = MediaMetadataRetriever()
                try {
                    if (!record.localPath.isNullOrBlank() && File(record.localPath).exists()) {
                        retriever.setDataSource(record.localPath)
                    } else {
                        retriever.setDataSource(context, uri)
                    }
                    retriever.getFrameAtTime(1_000_000L) ?: retriever.frameAtTime
                } finally {
                    retriever.release()
                }
            } else {
                decodeSampledImage(uri, record.localPath)
            }
        }.getOrNull()

        if (bitmap == null) return@withContext null

        runCatching {
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            FileOutputStream(target).use { out ->
                bitmap.compress(format, 78, out)
            }
            bitmap.recycle()
            // Do NOT call fileRecordDao.update(...) here — rewriting a row inside a 15k-row table
            // triggers Room to re-emit the entire gallery Flow. getCachedThumbnailFile finds ${sha256}.webp directly.
            target
        }.getOrNull()
    }

    private fun decodeSampledImage(uri: Uri, localPath: String?): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(uri, localPath)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val maxDim = maxOf(opts.outWidth, opts.outHeight)
        var sample = 1
        while (maxDim / sample > 512) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return openStream(uri, localPath)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }

    private fun openStream(uri: Uri, localPath: String?) = runCatching {
        if (!localPath.isNullOrBlank() && File(localPath).exists()) {
            File(localPath).inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }
    }.getOrNull()
}
