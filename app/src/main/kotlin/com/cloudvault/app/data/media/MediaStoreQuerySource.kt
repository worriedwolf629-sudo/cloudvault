package com.cloudvault.app.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.cloudvault.app.domain.model.MediaCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreQuerySource @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val resolver: ContentResolver = context.contentResolver

    fun queryAllMedia(): List<DiscoveredMediaItem> {
        val results = LinkedHashMap<String, DiscoveredMediaItem>()

        queryCollection(
            collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            category = MediaCategory.IMAGE,
            selection = null,
            selectionArgs = null,
        ).forEach { results[it.contentUri] = it }

        queryCollection(
            collectionUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            category = MediaCategory.VIDEO,
            selection = null,
            selectionArgs = null,
        ).forEach { results[it.contentUri] = it }

        queryCollection(
            collectionUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            category = MediaCategory.AUDIO,
            selection = null,
            selectionArgs = null,
        ).forEach { results[it.contentUri] = it }

        queryDocumentsAndWhatsAppFromFiles().forEach {
            results.putIfAbsent(it.contentUri, it)
        }

        queryWhatsAppFilesystemFallback().forEach {
            results.putIfAbsent(it.contentUri, it)
        }

        return results.values.toList()
    }

    fun openInputStream(item: DiscoveredMediaItem): InputStream? {
        val uri = Uri.parse(item.contentUri)
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = uri.path?.let(::File) ?: return null
            return if (file.exists() && file.canRead()) FileInputStream(file) else null
        }
        return runCatching { resolver.openInputStream(uri) }.getOrNull()
    }

    private fun queryCollection(
        collectionUri: Uri,
        category: MediaCategory,
        selection: String?,
        selectionArgs: Array<String>?,
    ): List<DiscoveredMediaItem> {
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_ADDED)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.MediaColumns.DATA)
            }
        }.toTypedArray()

        val items = mutableListOf<DiscoveredMediaItem>()
        runCatching {
            resolver.query(
                collectionUri,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val addedCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
                val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    -1
                }
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue

                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "file_$id" else "file_$id"
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null)
                        ?: guessMimeType(name, category)
                    val added = if (addedCol >= 0) cursor.getLong(addedCol) else 0L
                    val modified = if (modCol >= 0) cursor.getLong(modCol) else added
                    val localPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol) else {
                        localPath?.let { File(it).parent }
                    }
                    val bucketName = if (bucketCol >= 0) cursor.getString(bucketCol) else {
                        localPath?.let { File(it).parentFile?.name }
                    }

                    val uri = ContentUris.withAppendedId(collectionUri, id)
                    items += DiscoveredMediaItem(
                        contentUri = uri.toString(),
                        localPath = localPath,
                        fileName = name,
                        mimeType = mime,
                        category = category,
                        bucketName = bucketName,
                        relativePath = relativePath,
                        sizeBytes = size,
                        dateAddedSeconds = added,
                        dateModifiedSeconds = modified,
                    )
                }
            }
        }
        return items
    }

    private fun queryDocumentsAndWhatsAppFromFiles(): List<DiscoveredMediaItem> {
        val filesUri = MediaStore.Files.getContentUri("external")
        val projection = buildList {
            add(MediaStore.Files.FileColumns._ID)
            add(MediaStore.Files.FileColumns.DISPLAY_NAME)
            add(MediaStore.Files.FileColumns.MIME_TYPE)
            add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            add(MediaStore.Files.FileColumns.SIZE)
            add(MediaStore.Files.FileColumns.DATE_ADDED)
            add(MediaStore.Files.FileColumns.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.MediaColumns.DATA)
            }
        }.toTypedArray()

        val items = mutableListOf<DiscoveredMediaItem>()
        runCatching {
            resolver.query(
                filesUri,
                projection,
                "${MediaStore.MediaColumns.SIZE} > 0",
                null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val mediaTypeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val sizeCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val addedCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED)
                val modCol = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    -1
                }
                val bucketCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                } else {
                    -1
                }
                @Suppress("DEPRECATION")
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue

                    val name = (if (nameCol >= 0) cursor.getString(nameCol) else null) ?: continue
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null).orEmpty()
                    val mediaType = if (mediaTypeCol >= 0) cursor.getInt(mediaTypeCol) else 0
                    val localPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol) else {
                        localPath?.let { File(it).parent }
                    }
                    val bucketName = if (bucketCol >= 0) cursor.getString(bucketCol) else {
                        localPath?.let { File(it).parentFile?.name }
                    }

                    val isDocument = isDocumentFile(name, mime)
                    val isWhatsAppMedia = isWhatsAppPath(relativePath, localPath, bucketName)
                    if (!isDocument && !isWhatsAppMedia) continue

                    val category = resolveCategory(mediaType, mime, name) ?: continue
                    val uri = ContentUris.withAppendedId(filesUri, id)
                    val added = if (addedCol >= 0) cursor.getLong(addedCol) else 0L
                    val modified = if (modCol >= 0) cursor.getLong(modCol) else added

                    items += DiscoveredMediaItem(
                        contentUri = uri.toString(),
                        localPath = localPath,
                        fileName = name,
                        mimeType = mime.ifBlank { guessMimeType(name, category) },
                        category = category,
                        bucketName = bucketName,
                        relativePath = relativePath,
                        sizeBytes = size,
                        dateAddedSeconds = added,
                        dateModifiedSeconds = modified,
                    )
                }
            }
        }
        return items
    }

    private fun queryWhatsAppFilesystemFallback(): List<DiscoveredMediaItem> {
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: return emptyList()
        val whatsappRoots = listOf(
            File(extRoot, "WhatsApp/Media"),
            File(extRoot, "Android/media/com.whatsapp/WhatsApp/Media"),
            File(extRoot, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media"),
        )
        val items = mutableListOf<DiscoveredMediaItem>()
        whatsappRoots.filter { it.exists() && it.canRead() }.forEach { root ->
            root.walkTopDown()
                .maxDepth(4)
                .filter { it.isFile && !it.name.startsWith(".") && it.length() > 0L }
                .forEach { file ->
                    val category = resolveCategoryFromName(file.name) ?: return@forEach
                    val modifiedSec = file.lastModified() / 1000L
                    items += DiscoveredMediaItem(
                        contentUri = Uri.fromFile(file).toString(),
                        localPath = file.absolutePath,
                        fileName = file.name,
                        mimeType = guessMimeType(file.name, category),
                        category = category,
                        bucketName = file.parentFile?.name ?: "WhatsApp",
                        relativePath = file.parentFile?.relativeToOrSelf(extRoot)?.path,
                        sizeBytes = file.length(),
                        dateAddedSeconds = modifiedSec,
                        dateModifiedSeconds = modifiedSec,
                    )
                }
        }
        return items
    }

    private fun isWhatsAppPath(relativePath: String?, localPath: String?, bucketName: String?): Boolean {
        val combined = listOfNotNull(relativePath, localPath, bucketName).joinToString(" ").lowercase()
        return combined.contains("whatsapp")
    }

    private fun isDocumentFile(name: String, mime: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in DOCUMENT_EXTENSIONS ||
            mime.startsWith("application/pdf") ||
            mime.startsWith("application/msword") ||
            mime.startsWith("application/vnd.") ||
            mime.startsWith("text/")
    }

    private fun resolveCategory(mediaType: Int, mime: String, name: String): MediaCategory? {
        return when (mediaType) {
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaCategory.IMAGE
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaCategory.VIDEO
            MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> MediaCategory.AUDIO
            else -> when {
                mime.startsWith("image/") -> MediaCategory.IMAGE
                mime.startsWith("video/") -> MediaCategory.VIDEO
                mime.startsWith("audio/") || name.endsWith(".opus", ignoreCase = true) -> MediaCategory.AUDIO
                isDocumentFile(name, mime) -> MediaCategory.DOCUMENT
                else -> resolveCategoryFromName(name)
            }
        }
    }

    private fun resolveCategoryFromName(name: String): MediaCategory? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext in IMAGE_EXTENSIONS -> MediaCategory.IMAGE
            ext in VIDEO_EXTENSIONS -> MediaCategory.VIDEO
            ext in AUDIO_EXTENSIONS -> MediaCategory.AUDIO
            ext in DOCUMENT_EXTENSIONS -> MediaCategory.DOCUMENT
            else -> null
        }
    }

    private fun guessMimeType(name: String, category: MediaCategory): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "opus", "ogg" -> "audio/ogg"
            "pdf" -> "application/pdf"
            else -> when (category) {
                MediaCategory.IMAGE -> "image/*"
                MediaCategory.VIDEO -> "video/*"
                MediaCategory.AUDIO -> "audio/*"
                MediaCategory.DOCUMENT -> "application/octet-stream"
            }
        }
    }

    private companion object {
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif")
        val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "3gp", "webm")
        val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
        val DOCUMENT_EXTENSIONS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "zip")
    }
}

