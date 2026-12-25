package com.cloudvault.app.data.remote.drive

import com.cloudvault.app.domain.model.ByteRange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.pow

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

@Serializable
data class TokenRefreshResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSeconds: Long = 3600L,
    @SerialName("token_type") val tokenType: String = "Bearer",
)

class DriveApiException(
    val statusCode: Int,
    override val message: String,
    val retryAfterMs: Long? = null,
) : IllegalStateException(message) {
    val isRateLimited: Boolean
        get() = statusCode == 429 ||
            (statusCode == 403 && (
                message.contains("rateLimitExceeded", ignoreCase = true) ||
                    message.contains("userRateLimitExceeded", ignoreCase = true)
                ))

    val isAuthExpired: Boolean
        get() = statusCode == 401
}

@Singleton
class GoogleDriveRestClient @Inject constructor() {

    private var baseApiUrl: String = DEFAULT_DRIVE_API_BASE
    private var baseUploadUrl: String = DEFAULT_DRIVE_UPLOAD_BASE
    private var tokenUrl: String = DEFAULT_OAUTH_TOKEN_URL

    private val json = Json { ignoreUnknownKeys = true }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    /** Allows unit tests using MockWebServer to point this client at localhost. */
    internal constructor(
        baseApiUrl: String,
        baseUploadUrl: String,
        tokenUrl: String = DEFAULT_OAUTH_TOKEN_URL,
    ) : this() {
        this.baseApiUrl = baseApiUrl.trimEnd('/')
        this.baseUploadUrl = baseUploadUrl.trimEnd('/')
        this.tokenUrl = tokenUrl
    }

    fun parseAboutQuota(jsonBody: String): DriveAboutResponse {
        return json.decodeFromString(jsonBody)
    }

    fun parseFileMetadata(jsonBody: String): DriveFileMetadata {
        return json.decodeFromString(jsonBody)
    }

    fun refreshAccessToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String,
    ): TokenRefreshResponse {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("client_secret", clientSecret)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .build()

        val request = Request.Builder()
            .url(tokenUrl)
            .post(form)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw DriveApiException(
                    statusCode = response.code,
                    message = "OAuth token refresh failed (${response.code})",
                    retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                )
            }
            return json.decodeFromString(body)
        }
    }

    fun getAboutQuota(accessToken: String): DriveAboutResponse {
        return executeWithBackoff {
            val request = Request.Builder()
                .url("$baseApiUrl/about?fields=storageQuota,user")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw DriveApiException(
                        statusCode = response.code,
                        message = "Drive about.get failed (${response.code}): $body",
                        retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                    )
                }
                parseAboutQuota(body)
            }
        }
    }

    fun ensureAppFolder(accessToken: String, folderName: String = "CloudVault"): String {
        val segments = folderName.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        require(segments.isNotEmpty()) { "Folder name must not be blank" }
        var parentId: String? = null
        for (segment in segments) {
            parentId = ensureSingleFolder(accessToken, segment, parentId)
        }
        return parentId!!
    }

    private fun ensureSingleFolder(
        accessToken: String,
        segmentName: String,
        parentFolderId: String?,
    ): String {
        val queryName = segmentName.replace("\\", "\\\\").replace("'", "\\'")
        val parentClause = if (parentFolderId != null) " and '$parentFolderId' in parents" else ""
        val query = "name='$queryName' and mimeType='application/vnd.google-apps.folder'$parentClause and trashed=false"
        val listReq = Request.Builder()
            .url("$baseApiUrl/files?q=${java.net.URLEncoder.encode(query, "UTF-8")}&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        httpClient.newCall(listReq).execute().use { response ->
            if (response.isSuccessful) {
                val parsed = json.decodeFromString<DriveFileListResponse>(response.body?.string().orEmpty())
                parsed.files.firstOrNull()?.let { return it.id }
            }
        }

        val escapedJsonName = segmentName.replace("\\", "\\\\").replace("\"", "\\\"")
        val parentsField = if (parentFolderId != null) ""","parents":["$parentFolderId"]""" else ""
        val createBody = """{"name":"$escapedJsonName","mimeType":"application/vnd.google-apps.folder"$parentsField}"""
            .toRequestBody(JSON_MEDIA_TYPE)
        return executeWithBackoff {
            val createReq = Request.Builder()
                .url("$baseApiUrl/files?fields=id,name")
                .header("Authorization", "Bearer $accessToken")
                .post(createBody)
                .build()

            httpClient.newCall(createReq).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw DriveApiException(
                        statusCode = response.code,
                        message = "Failed to create CloudVault Drive folder (${response.code}): $body",
                        retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                    )
                }
                parseFileMetadata(body).id
            }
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

        return executeWithBackoff {
            val request = Request.Builder()
                .url("$baseUploadUrl/files?uploadType=resumable&fields=id,name,size,md5Checksum")
                .header("Authorization", "Bearer $accessToken")
                .header("X-Upload-Content-Type", mimeType)
                .header("X-Upload-Content-Length", totalBytes.toString())
                .post(metaJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    throw DriveApiException(
                        statusCode = response.code,
                        message = "Drive resumable session init failed (${response.code}): $body",
                        retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                    )
                }
                response.header("Location")
                    ?: throw IllegalStateException("Drive resumable upload missing Location header")
            }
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
        return executeWithBackoff {
            val request = Request.Builder()
                .url(sessionUri)
                .header("Content-Range", contentRange)
                .put(chunkBytes.toRequestBody(mimeType.toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                when (response.code) {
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
                        throw DriveApiException(
                            statusCode = response.code,
                            message = "Drive chunk upload failed (${response.code}): $body",
                            retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                        )
                    }
                }
            }
        }
    }

    fun openDownloadStream(
        accessToken: String,
        fileId: String,
        byteRange: ByteRange? = null,
    ): InputStream {
        val reqBuilder = Request.Builder()
            .url("$baseApiUrl/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
        if (byteRange != null) {
            reqBuilder.header("Range", byteRange.toHttpRangeHeader())
        }

        val response = httpClient.newCall(reqBuilder.build()).execute()
        if (!response.isSuccessful) {
            val err = response.body?.string().orEmpty()
            val retryAfter = parseRetryAfterMs(response.header("Retry-After"))
            val code = response.code
            response.close()
            throw DriveApiException(
                statusCode = code,
                message = "Drive range stream failed ($code): $err",
                retryAfterMs = retryAfter,
            )
        }
        val body = response.body ?: run {
            response.close()
            throw IllegalStateException("Empty Drive download body")
        }
        return object : FilterInputStream(body.byteStream()) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    response.close()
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
        return executeWithBackoff {
            val request = Request.Builder()
                .url("$baseApiUrl/files/$fileId?alt=media")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val err = response.body?.string().orEmpty()
                    throw DriveApiException(
                        statusCode = response.code,
                        message = "Drive download failed (${response.code}): $err",
                        retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                    )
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
                destination
            }
        }
    }

    fun deleteFile(accessToken: String, fileId: String) {
        executeWithBackoff {
            val request = Request.Builder()
                .url("$baseApiUrl/files/$fileId")
                .header("Authorization", "Bearer $accessToken")
                .delete()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful && response.code != 404) {
                    val err = response.body?.string().orEmpty()
                    throw DriveApiException(
                        statusCode = response.code,
                        message = "Drive delete failed (${response.code}): $err",
                        retryAfterMs = parseRetryAfterMs(response.header("Retry-After")),
                    )
                }
            }
        }
    }

    private fun <T> executeWithBackoff(
        maxAttempts: Int = 3,
        baseDelayMs: Long = 800L,
        block: () -> T,
    ): T {
        var lastError: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            try {
                return block()
            } catch (e: DriveApiException) {
                lastError = e
                val retryable = e.isRateLimited || e.statusCode in 500..504
                if (!retryable || attempt == maxAttempts - 1) throw e
                val waitMs = e.retryAfterMs?.coerceIn(500L, 60_000L)
                    ?: min(baseDelayMs * 2.0.pow(attempt).toLong(), 30_000L)
                Thread.sleep(waitMs)
            }
        }
        throw lastError ?: IllegalStateException("Drive API request failed")
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val DEFAULT_DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"
        const val DEFAULT_DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
        const val DEFAULT_OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val CHUNK_SIZE_BYTES = 4 * 1024 * 1024 // 4 MiB (multiple of 256 KiB as required by Drive)

        fun parseRangeEnd(rangeHeader: String?): Long? {
            if (rangeHeader.isNullOrBlank()) return null
            val match = Regex("bytes=\\d+-(\\d+)").find(rangeHeader)
            return match?.groupValues?.getOrNull(1)?.toLongOrNull()
        }

        fun parseRetryAfterMs(retryAfterHeader: String?): Long? {
            if (retryAfterHeader.isNullOrBlank()) return null
            val seconds = retryAfterHeader.trim().toLongOrNull() ?: return null
            return seconds.coerceAtLeast(1L) * 1_000L
        }
    }
}

sealed interface DriveChunkUploadOutcome {
    data class Incomplete(val nextOffsetBytes: Long) : DriveChunkUploadOutcome
    data class Complete(val metadata: DriveFileMetadata) : DriveChunkUploadOutcome
}
