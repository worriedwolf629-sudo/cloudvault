package com.cloudvault.app.data.screenshots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.ScreenshotIndexDao
import com.cloudvault.app.data.local.dao.ScreenshotJoinedRow
import com.cloudvault.app.data.local.entity.ScreenshotIndexEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.CryptoManager
import com.cloudvault.app.domain.screenshots.ScreenshotCategory
import com.cloudvault.app.domain.screenshots.ScreenshotClassifier
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface ScreenshotOcrProvider {
    suspend fun extractText(row: ScreenshotJoinedRow): String
}

data class ScreenshotWorkerStatus(
    val running: Boolean = false,
    val paused: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val lastError: String? = null,
)

@Singleton
class MlKitScreenshotOcrProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) : ScreenshotOcrProvider {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    override suspend fun extractText(row: ScreenshotJoinedRow): String = withContext(Dispatchers.IO) {
        val bitmap = decodeDownscaledBitmap(row, maxWidthPx = 1280) ?: return@withContext ""
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        cont.resume(result.text.trim())
                    }
                    .addOnFailureListener { err ->
                        cont.resumeWithException(err)
                    }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeDownscaledBitmap(row: ScreenshotJoinedRow, maxWidthPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val localFile = row.localPath?.let(::File)?.takeIf { it.exists() && it.canRead() }
        val uri = Uri.parse(row.contentUri)

        if (localFile != null) {
            BitmapFactory.decodeFile(localFile.absolutePath, bounds)
        } else {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
            }
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxWidthPx) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return if (localFile != null) {
            BitmapFactory.decodeFile(localFile.absolutePath, opts)
        } else {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }.getOrNull()
        }
    }
}

@Singleton
class ScreenshotIndexerManager @Inject constructor(
    private val fileRecordDao: FileRecordDao,
    private val screenshotIndexDao: ScreenshotIndexDao,
    private val ocrProvider: MlKitScreenshotOcrProvider,
    private val appPreferences: AppPreferences,
    private val cryptoManager: CryptoManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _workerStatus = MutableStateFlow(ScreenshotWorkerStatus())
    val workerStatus: StateFlow<ScreenshotWorkerStatus> = _workerStatus.asStateFlow()

    private var activeJob: Job? = null
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    suspend fun syncNewScreenshots(): Int = withContext(Dispatchers.IO) {
        val existingIds = screenshotIndexDao.getAllIndexedAssetIds().toHashSet()
        val images = fileRecordDao.getAllImages()
        val toInsert = ArrayList<ScreenshotIndexEntity>()

        for (img in images) {
            if (img.id in existingIds) continue
            if (!ScreenshotClassifier.isScreenshot(img.fileName, img.mimeType, img.bucketName, img.relativePath, img.localPath)) {
                continue
            }
            val initialCat = ScreenshotClassifier.classify("", img.fileName).id
            val capturedMs = img.exifTakenAt?.takeIf { it > 0L }
                ?: img.dateAddedSeconds.takeIf { it > 0L }?.times(1000L)
                ?: img.createdAtMillis
            toInsert += ScreenshotIndexEntity(
                assetId = img.id,
                category = initialCat,
                manualOverride = false,
                ocrText = "",
                userNote = "",
                ocrStatus = "PENDING",
                capturedAtMillis = capturedMs,
            )
        }
        toInsert.chunked(500).forEach { chunk ->
            screenshotIndexDao.insertAllIgnore(chunk)
        }
        toInsert.size
    }

    fun scanAndStartIndexing() {
        scope.launch {
            syncNewScreenshots()
            startPendingLoopIfNeeded()
        }
    }

    fun pause() {
        _workerStatus.update { it.copy(paused = true) }
    }

    fun resume() {
        _workerStatus.update { it.copy(paused = false) }
        startPendingLoopIfNeeded()
    }

    private fun startPendingLoopIfNeeded() {
        if (activeJob?.isActive == true) return
        if (_workerStatus.value.paused) return

        activeJob = scope.launch {
            try {
                while (!_workerStatus.value.paused) {
                    val batch = screenshotIndexDao.getPendingBatch(limit = 200)
                    if (batch.isEmpty()) break
                    _workerStatus.update { it.copy(running = true, done = 0, total = batch.size, lastError = null) }
                    for (item in batch) {
                        if (_workerStatus.value.paused) break
                        try {
                            val ocrText = ocrProvider.extractText(item)
                            val cat = ScreenshotClassifier.classify(ocrText, item.fileName).id
                            screenshotIndexDao.saveOcrResult(
                                assetId = item.assetId,
                                ocrText = ocrText,
                                status = "INDEXED",
                                category = cat,
                            )
                        } catch (err: Throwable) {
                            val fallbackCat = ScreenshotClassifier.classify("", item.fileName).id
                            screenshotIndexDao.saveOcrResult(
                                assetId = item.assetId,
                                ocrText = "",
                                status = "FAILED",
                                category = fallbackCat,
                            )
                        }
                        _workerStatus.update { it.copy(done = it.done + 1) }
                        // Throttle concurrency = 1 with short yield so scrolling stays 60fps & phone stays cool
                        delay(120L)
                    }
                }
            } finally {
                _workerStatus.update { it.copy(running = false) }
            }
        }
    }

    suspend fun recategorizeAllNonManual(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val rows = screenshotIndexDao.getAllNonManual()
        var updated = 0
        for (row in rows) {
            val file = fileRecordDao.getById(row.assetId) ?: continue
            val next = ScreenshotClassifier.classify(row.ocrText, file.fileName).id
            if (next != row.category) {
                screenshotIndexDao.updateCategory(row.assetId, next, manualOverride = false)
                updated++
            }
        }
        rows.size to updated
    }

    suspend fun saveGeminiApiKey(rawKey: String): Boolean {
        val clean = rawKey.trim()
        val encrypted = if (clean.isEmpty()) "" else cryptoManager.encrypt(clean)
        appPreferences.setCustomGeminiApiKeyEncrypted(encrypted)
        return clean.isNotEmpty()
    }

    suspend fun hasGeminiApiKey(): Boolean {
        return appPreferences.settings.first().customGeminiApiKeyEncrypted.isNotBlank()
    }

    suspend fun smartSortOtherWithGemini(): Result<Pair<Int, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            val enc = appPreferences.settings.first().customGeminiApiKeyEncrypted
            if (enc.isBlank()) throw IllegalStateException("Save your Gemini API key in AI Settings first.")
            val apiKey = cryptoManager.decrypt(enc)
            val candidates = screenshotIndexDao.getOtherNonManual(limit = 25)
            val allowed = ScreenshotCategory.entries.joinToString(", ") { it.id }
            var updated = 0

            for (item in candidates) {
                val file = fileRecordDao.getById(item.assetId) ?: continue
                val prompt = "Classify this screenshot into exactly one category ID from [$allowed]. Reply with ONLY the single category ID.\nFilename: ${file.fileName}\nOCR text: ${item.ocrText.take(700)}"
                val payload = JSONObject().put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt)),
                        ),
                    ),
                ).put(
                    "generationConfig",
                    JSONObject().put("temperature", 0).put("maxOutputTokens", 12),
                )
                val req = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val text = runCatching {
                        JSONObject(body)
                            .getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text")
                    }.getOrNull().orEmpty().trim().lowercase().replace(Regex("[^a-z_]"), "")
                    val cat = ScreenshotCategory.fromId(text)
                    if (cat != ScreenshotCategory.OTHER && text == cat.id) {
                        screenshotIndexDao.updateCategory(item.assetId, cat.id, manualOverride = false)
                        updated++
                    }
                }
            }
            candidates.size to updated
        }
    }
}
