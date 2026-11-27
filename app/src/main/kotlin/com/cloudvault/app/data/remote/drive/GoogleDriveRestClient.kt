package com.cloudvault.app.data.remote.drive

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class DriveAboutResponse(
    val storageQuota: DriveStorageQuota? = null,
    val user: DriveUser? = null,
)

@Serializable
data class DriveStorageQuota(
    val limit: String? = null,
    val usage: String? = null,
    val usageInDrive: String? = null,
    val usageInDriveTrash: String? = null,
)

@Serializable
data class DriveUser(
    val displayName: String? = null,
    val emailAddress: String? = null,
)

@Serializable
data class DriveFileMetadata(
    val id: String,
    val name: String? = null,
    val size: String? = null,
    val md5Checksum: String? = null,
)

@Serializable
data class DriveFileListResponse(
    val files: List<DriveFileMetadata> = emptyList(),
)

@Serializable
data class DriveUploadResumeState(
    val sessionUri: String,
    val uploadedBytes: Long,
    val folderId: String? = null,
)

@Singleton
class GoogleDriveRestClient @Inject constructor() {

    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    fun parseAboutQuota(jsonBody: String): DriveAboutResponse {
        return json.decodeFromString(jsonBody)
    }

    fun parseFileMetadata(jsonBody: String): DriveFileMetadata {
        return json.decodeFromString(jsonBody)
    }

    fun getAboutQuota(accessToken: String): DriveAboutResponse {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/about?fields=storageQuota,user")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Drive about.get failed (${response.code}): $body")
            }
            return parseAboutQuota(body)
        }
    }

    fun ensureAppFolder(accessToken: String, folderName: String = "CloudVault"): String {
        val query = "name='$folderName' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val listReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=${java.net.URLEncoder.encode(query, "UTF-8")}&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(listReq).execute().use { response ->
            if (response.isSuccessful) {
                val parsed = json.decodeFromString<DriveFileListResponse>(response.body?.string().orEmpty())
                parsed.files.firstOrNull()?.let { return it.id }
            }
        }

        val createBody = """{"name":"$folderName","mimeType":"application/vnd.google-apps.folder"}"""
            .toRequestBody(JSON_MEDIA_TYPE)
        val createReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id,name")
            .header("Authorization", "Bearer $accessToken")
            .post(createBody)
            .build()

        httpClient.newCall(createReq).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException("Failed to create CloudVault Drive folder (${response.code}): $body")
            }
            return parseFileMetadata(body).id
        }
    }

    fun startResumableSession(
        accessToken: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        parentFolderId: String?,
    ): String {
        val escapedName = fileName.replace("\\", "\\\\").replace("\"", "\\\"")
        val parentsField = if (parentFolderId != null) ""","parents":["$parentFolderId"]""" else ""
        val metaJson = """{"name":"$escapedName"$parentsField}"""

        val request = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,name,size,md5Checksum")
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", mimeType)
            .header("X-Upload-Content-Length", totalBytes.toString())
            .post(metaJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val body = response.body?.string().orEmpty()
                throw IllegalStateException("Drive resumable session init failed (${response.code}): $body")
            }
            return response.header("Location")
                ?: throw IllegalStateException("Drive resumable upload missing Location header")
        }
    }

    fun uploadChunk(
        sessionUri: String,
        mimeType: String,
        chunkBytes: ByteArray,
        offsetBytes: Long,
        totalBytes: Long,
    ): DriveChunkUploadOutcome {
        val endByte = offsetBytes + chunkBytes.size - 1L
        val contentRange = "bytes $offsetBytes-$endByte/$totalBytes"
        val request = Request.Builder()
            .url(sessionUri)
            .header("Content-Range", contentRange)
            .put(chunkBytes.toRequestBody(mimeType.toMediaType()))
            .build()

        httpClient.newCall(request).execute().use { response ->
            return when (response.code) {
                308 -> {
                    val rangeHeader = response.header("Range")
                    val confirmedEnd = parseRangeEnd(rangeHeader) ?: endByte
                    DriveChunkUploadOutcome.Incomplete(nextOffsetBytes = confirmedEnd + 1L)
                }
                in 200..299 -> {
                    val body = response.body?.string().orEmpty()
                    DriveChunkUploadOutcome.Complete(parseFileMetadata(body))
                }
                else -> {
                    val body = response.body?.string().orEmpty()
                    throw IllegalStateException("Drive chunk upload failed (${response.code}): $body")
                }
            }
        }
    }

    fun downloadFile(
        accessToken: String,
        fileId: String,
        destination: File,
        onProgress: (Long, Long) -> Unit,
    ): File {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val err = response.body?.string().orEmpty()
                throw IllegalStateException("Drive download failed (${response.code}): $err")
            }
            val body = response.body ?: throw IllegalStateException("Empty Drive download body")
            val total = body.contentLength().coerceAtLeast(0L)
            destination.parentFile?.mkdirs()
            val stream: InputStream = body.byteStream()
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L
            FileOutputStream(destination).use { out ->
                var read: Int
                while (stream.read(buffer).also { read = it } != -1) {
                    if (read > 0) {
                        out.write(buffer, 0, read)
                        downloaded += read.toLong()
                        onProgress(downloaded, total)
                    }
                }
            }
            return destination
        }
    }

    fun deleteFile(accessToken: String, fileId: String) {
        val request = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId")
            .header("Authorization", "Bearer $accessToken")
            .delete()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful && response.code != 404) {
                val err = response.body?.string().orEmpty()
                throw IllegalStateException("Drive delete failed (${response.code}): $err")
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val CHUNK_SIZE_BYTES = 4 * 1024 * 1024 // 4 MiB (multiple of 256 KiB as required by Drive)

        fun parseRangeEnd(rangeHeader: String?): Long? {
            if (rangeHeader.isNullOrBlank()) return null
            val match = Regex("bytes=\\d+-(\\d+)").find(rangeHeader)
            return match?.groupValues?.getOrNull(1)?.toLongOrNull()
        }
    }
}

sealed interface DriveChunkUploadOutcome {
    data class Incomplete(val nextOffsetBytes: Long) : DriveChunkUploadOutcome
    data class Complete(val metadata: DriveFileMetadata) : DriveChunkUploadOutcome
}

