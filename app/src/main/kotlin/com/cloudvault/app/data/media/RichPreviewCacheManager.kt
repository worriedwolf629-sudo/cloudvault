package com.cloudvault.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.cloudvault.app.data.local.entity.FileRecordEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class AudioId3Metadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val bitrateKbps: Int? = null,
    val durationMs: Long? = null,
)

/**
 * Low-priority background extractor & disk/memory LRU cache keyed by (assetId, modifiedAt)
 * for PDF Page-1 previews and Audio embedded album art + ID3 tags.
 */
@Singleton
class RichPreviewCacheManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val cacheDir = File(context.cacheDir, "rich_previews").apply { mkdirs() }
    private val persistentDir = File(context.filesDir, "cloud_rich_previews").apply { mkdirs() }
    private val extractionSemaphore = Semaphore(2)
    private val artMemoryCache = LruCache<String, String>(200) // cacheKey -> filePath ("" if none)
    private val id3Cache = LruCache<String, AudioId3Metadata>(400)

    private fun keyFor(record: FileRecordEntity): String =
        "${record.id}_${record.dateModifiedSeconds}"

    fun peekCachedPreviewFile(record: FileRecordEntity): File? {
        val k = keyFor(record)
        val cached = artMemoryCache.get(k)
        if (cached != null) return cached.takeIf { it.isNotEmpty() }?.let(::File)?.takeIf { it.exists() }
        val persistent = File(persistentDir, "${k}.webp")
        if (persistent.exists() && persistent.length() > 0L) {
            artMemoryCache.put(k, persistent.absolutePath)
            return persistent
        }
        val f = File(cacheDir, "${k}.webp")
        return if (f.exists() && f.length() > 0L) {
            artMemoryCache.put(k, f.absolutePath)
            f
        } else {
            null
        }
    }

    suspend fun persistPreviewForCloudOnly(record: FileRecordEntity): File? = withContext(Dispatchers.IO) {
        val k = keyFor(record)
        val target = File(persistentDir, "${k}.webp")
        if (target.exists() && target.length() > 0L) return@withContext target
        val source = when {
            record.fileName.endsWith(".pdf", ignoreCase = true) -> getOrRenderPdfPage1(record)
            record.category == com.cloudvault.app.domain.model.MediaCategory.AUDIO -> getOrExtractAudioArtAndTags(record).first
            else -> peekCachedPreviewFile(record)
        } ?: return@withContext null
        runCatching {
            if (source.canonicalPath != target.canonicalPath) {
                source.copyTo(target, overwrite = true)
            }
            artMemoryCache.put(k, target.absolutePath)
            target
        }.getOrNull()
    }

    fun peekId3(record: FileRecordEntity): AudioId3Metadata? = id3Cache.get(keyFor(record))

    suspend fun getOrRenderPdfPage1(record: FileRecordEntity): File? = withContext(Dispatchers.IO) {
        if (!record.fileName.endsWith(".pdf", ignoreCase = true) || record.localDeleted) return@withContext null
        val key = keyFor(record)
        peekCachedPreviewFile(record)?.let { return@withContext it }
        if (artMemoryCache.get(key) == "") return@withContext null

        extractionSemaphore.withPermit {
            peekCachedPreviewFile(record)?.let { return@withPermit it }
            val outFile = File(cacheDir, "${key}.webp")
            val ok = runCatching {
                openReadDescriptor(record)?.use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount <= 0) return@use false
                        renderer.openPage(0).use { page ->
                            val targetW = 160
                            val targetH = ((page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)) * targetW)
                                .toInt()
                                .coerceIn(100, 220)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bmp)
                                canvas.drawColor(Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                saveAsWebp(bmp, outFile)
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                } ?: false
            }.getOrDefault(false)

            if (ok && outFile.exists() && outFile.length() > 0L) {
                artMemoryCache.put(key, outFile.absolutePath)
                trimDiskCacheIfNeeded()
                outFile
            } else {
                artMemoryCache.put(key, "")
                null
            }
        }
    }

    suspend fun getOrExtractAudioArtAndTags(record: FileRecordEntity): Pair<File?, AudioId3Metadata> =
        withContext(Dispatchers.IO) {
            val key = keyFor(record)
            val cachedArt = peekCachedPreviewFile(record)
            val cachedTags = id3Cache.get(key)
            if (cachedTags != null && (cachedArt != null || artMemoryCache.get(key) == "")) {
                return@withContext cachedArt to cachedTags
            }
            if (record.localDeleted) {
                return@withContext cachedArt to (cachedTags ?: AudioId3Metadata())
            }

            extractionSemaphore.withPermit {
                val outFile = File(cacheDir, "${key}.webp")
                val retriever = MediaMetadataRetriever()
                try {
                    val localFile = record.localPath?.let(::File)?.takeIf { it.exists() && it.canRead() }
                    if (localFile != null) {
                        retriever.setDataSource(localFile.absolutePath)
                    } else {
                        retriever.setDataSource(context, Uri.parse(record.contentUri))
                    }
                    val tags = AudioId3Metadata(
                        title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
                        artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() },
                        album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() },
                        bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.div(1000),
                        durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
                    )
                    id3Cache.put(key, tags)

                    val artBytes = retriever.embeddedPicture
                    val artFile = if (artBytes != null && artBytes.isNotEmpty()) {
                        val decoded = decodeDownscaled(artBytes, maxDim = 160)
                        if (decoded != null) {
                            try {
                                if (saveAsWebp(decoded, outFile)) {
                                    artMemoryCache.put(key, outFile.absolutePath)
                                    trimDiskCacheIfNeeded()
                                    outFile
                                } else {
                                    artMemoryCache.put(key, "")
                                    null
                                }
                            } finally {
                                decoded.recycle()
                            }
                        } else {
                            artMemoryCache.put(key, "")
                            null
                        }
                    } else {
                        artMemoryCache.put(key, "")
                        null
                    }
                    artFile to tags
                } catch (_: Throwable) {
                    val empty = AudioId3Metadata()
                    id3Cache.put(key, empty)
                    artMemoryCache.put(key, "")
                    null to empty
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }

    private fun openReadDescriptor(record: FileRecordEntity): ParcelFileDescriptor? {
        record.localPath?.let { path ->
            val f = File(path)
            if (f.exists() && f.canRead()) {
                return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        return runCatching {
            context.contentResolver.openFileDescriptor(Uri.parse(record.contentUri), "r")
        }.getOrNull()
    }

    private fun decodeDownscaled(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDim * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        if (maxOf(bmp.width, bmp.height) <= maxDim) return bmp
        val ratio = maxDim.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
        val scaled = Bitmap.createScaledBitmap(
            bmp,
            (bmp.width * ratio).toInt().coerceAtLeast(1),
            (bmp.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== bmp) bmp.recycle()
        return scaled
    }

    private fun saveAsWebp(bitmap: Bitmap, dest: File): Boolean {
        val tmp = File(dest.parentFile, "${dest.name}.tmp")
        return runCatching {
            FileOutputStream(tmp).use { out ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                bitmap.compress(format, 80, out)
            }
            tmp.renameTo(dest)
        }.getOrDefault(false).also { if (!it) tmp.delete() }
    }

    private fun trimDiskCacheIfNeeded() {
        val files = cacheDir.listFiles()?.filter { it.isFile && it.name.endsWith(".webp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_DISK_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    companion object {
        private const val MAX_DISK_BYTES = 60L * 1024L * 1024L
    }
}
