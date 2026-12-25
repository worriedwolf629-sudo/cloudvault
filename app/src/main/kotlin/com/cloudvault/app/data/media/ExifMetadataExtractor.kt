package com.cloudvault.app.data.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.cloudvault.app.domain.model.MediaCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ExtractedMediaMetadata(
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val exifTakenAt: Long? = null,
    val exifLatitude: Double? = null,
    val exifLongitude: Double? = null,
)

@Singleton
class ExifMetadataExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun extract(item: DiscoveredMediaItem): ExtractedMediaMetadata {
        return when (item.category) {
            MediaCategory.IMAGE -> extractImageExif(item)
            MediaCategory.VIDEO -> extractVideoMeta(item)
            MediaCategory.AUDIO -> extractAudioMeta(item)
            MediaCategory.DOCUMENT -> ExtractedMediaMetadata()
        }
    }

    private fun extractImageExif(item: DiscoveredMediaItem): ExtractedMediaMetadata {
        return runCatching {
            val stream = item.localPath?.let { path ->
                val f = File(path)
                if (f.exists() && f.canRead()) f.inputStream() else null
            } ?: context.contentResolver.openInputStream(Uri.parse(item.contentUri))
                ?: return@runCatching ExtractedMediaMetadata()

            stream.use { input ->
                val exif = ExifInterface(input)
                val w = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0).takeIf { it > 0 }
                val h = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0).takeIf { it > 0 }
                val rawDate = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                val takenAt = parseExifDateMillis(rawDate)
                val latLong = exif.latLong
                ExtractedMediaMetadata(
                    width = w,
                    height = h,
                    exifTakenAt = takenAt,
                    exifLatitude = latLong?.getOrNull(0),
                    exifLongitude = latLong?.getOrNull(1),
                )
            }
        }.getOrDefault(ExtractedMediaMetadata())
    }

    private fun extractVideoMeta(item: DiscoveredMediaItem): ExtractedMediaMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            if (!item.localPath.isNullOrBlank() && File(item.localPath).exists()) {
                retriever.setDataSource(item.localPath)
            } else {
                retriever.setDataSource(context, Uri.parse(item.contentUri))
            }
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ExtractedMediaMetadata(width = w, height = h, durationMs = dur)
        } catch (_: Throwable) {
            ExtractedMediaMetadata()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractAudioMeta(item: DiscoveredMediaItem): ExtractedMediaMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            if (!item.localPath.isNullOrBlank() && File(item.localPath).exists()) {
                retriever.setDataSource(item.localPath)
            } else {
                retriever.setDataSource(context, Uri.parse(item.contentUri))
            }
            val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ExtractedMediaMetadata(durationMs = dur)
        } catch (_: Throwable) {
            ExtractedMediaMetadata()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun parseExifDateMillis(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(raw)?.time
        }.getOrNull()
    }
}
