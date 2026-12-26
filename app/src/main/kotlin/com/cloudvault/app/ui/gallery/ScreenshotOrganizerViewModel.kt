package com.cloudvault.app.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.sqlite.db.SimpleSQLiteQuery
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.ScreenshotIndexDao
import com.cloudvault.app.data.local.dao.ScreenshotJoinedRow
import com.cloudvault.app.data.local.dao.ScreenshotSummaryRow
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.screenshots.ScreenshotIndexerManager
import com.cloudvault.app.data.screenshots.ScreenshotWorkerStatus
import com.cloudvault.app.domain.gallery.ScreenshotSubFilter
import com.cloudvault.app.domain.screenshots.ScreenshotCategory
import com.cloudvault.app.domain.screenshots.ScreenshotCategoryCount
import com.cloudvault.app.domain.screenshots.ScreenshotClassifier
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class ScreenshotOrganizerMode {
    HOME,
    CATEGORY,
    ALL,
    SEARCH,
}

data class ScreenshotOrganizerUiState(
    val summary: ScreenshotSummaryRow = ScreenshotSummaryRow(0, 0, 0, 0),
    val categories: List<ScreenshotCategoryCount> = ScreenshotClassifier.buildSortedCounts(emptyMap()),
    val monthCount: Int = 0,
    val monthPreview: List<ScreenshotJoinedRow> = emptyList(),
    val workerStatus: ScreenshotWorkerStatus = ScreenshotWorkerStatus(),
    val geminiConfigured: Boolean = false,
)

data class ScreenshotGridState(
    val mode: ScreenshotOrganizerMode = ScreenshotOrganizerMode.HOME,
    val activeCategory: ScreenshotCategory? = null,
    val subFilter: ScreenshotSubFilter = ScreenshotSubFilter.ALL,
    val items: List<ScreenshotJoinedRow> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class ScreenshotOrganizerViewModel @Inject constructor(
    private val screenshotIndexDao: ScreenshotIndexDao,
    private val fileRecordDao: FileRecordDao,
    private val indexerManager: ScreenshotIndexerManager,
    private val appPreferences: AppPreferences,
) : ViewModel() {

    private val monthStartMillis: Long
        get() = LocalDate.now()
            .withDayOfMonth(1)
            .atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()

    private val _searchInput = MutableStateFlow("")
    val searchInput: StateFlow<String> = _searchInput.asStateFlow()

    private val _gridState = MutableStateFlow(ScreenshotGridState())
    val gridState: StateFlow<ScreenshotGridState> = _gridState.asStateFlow()

    private val _detailRow = MutableStateFlow<ScreenshotJoinedRow?>(null)
    val detailRow: StateFlow<ScreenshotJoinedRow?> = _detailRow.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    val uiState: StateFlow<ScreenshotOrganizerUiState> = combine(
        screenshotIndexDao.observeSummary(),
        screenshotIndexDao.observeCategoryCounts(),
        screenshotIndexDao.observeMonthCount(monthStartMillis),
        screenshotIndexDao.observeMonthPreview(monthStartMillis, limit = 3),
        indexerManager.workerStatus,
    ) { summary, catRows, monthCount, preview, worker ->
        val rawMap = catRows.associate { it.category to it.itemCount }
        ScreenshotOrganizerUiState(
            summary = summary,
            categories = ScreenshotClassifier.buildSortedCounts(rawMap),
            monthCount = monthCount,
            monthPreview = preview,
            workerStatus = worker,
        )
    }.combine(appPreferences.settings.map { it.customGeminiApiKeyEncrypted.isNotBlank() }) { st, hasGemini ->
        st.copy(geminiConfigured = hasGemini)
    }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ScreenshotOrganizerUiState(),
        )

    init {
        // Trigger delta sync + single-threaded throttled OCR once when Screenshots organizer opens
        indexerManager.scanAndStartIndexing()

        // 100ms debounced FTS4 search
        viewModelScope.launch {
            _searchInput.debounce(100L).collect { raw ->
                val q = raw.trim()
                if (q.isNotEmpty()) {
                    _gridState.value = _gridState.value.copy(
                        mode = ScreenshotOrganizerMode.SEARCH,
                        activeCategory = null,
                    )
                    loadGridPage(append = false, searchText = q)
                } else if (_gridState.value.mode == ScreenshotOrganizerMode.SEARCH) {
                    _gridState.value = ScreenshotGridState(mode = ScreenshotOrganizerMode.HOME)
                }
            }
        }
    }

    fun setSearchQuery(q: String) {
        _searchInput.value = q
    }

    fun clearSearch() {
        _searchInput.value = ""
        _gridState.value = ScreenshotGridState(mode = ScreenshotOrganizerMode.HOME)
    }

    fun openCategory(category: ScreenshotCategory) {
        _gridState.value = ScreenshotGridState(
            mode = ScreenshotOrganizerMode.CATEGORY,
            activeCategory = category,
        )
        viewModelScope.launch { loadGridPage(append = false) }
    }

    fun openAll() {
        _gridState.value = ScreenshotGridState(mode = ScreenshotOrganizerMode.ALL)
        viewModelScope.launch { loadGridPage(append = false) }
    }

    fun setSubFilter(subFilter: ScreenshotSubFilter) {
        _gridState.value = _gridState.value.copy(subFilter = subFilter)
        viewModelScope.launch { loadGridPage(append = false) }
    }

    fun backToHome() {
        _searchInput.value = ""
        _gridState.value = ScreenshotGridState(mode = ScreenshotOrganizerMode.HOME)
    }

    fun loadMore() {
        val cur = _gridState.value
        if (cur.isLoadingMore || !cur.hasMore) return
        viewModelScope.launch { loadGridPage(append = true, searchText = _searchInput.value.trim()) }
    }

    private suspend fun loadGridPage(append: Boolean, searchText: String = "") {
        val cur = _gridState.value
        if (cur.mode == ScreenshotOrganizerMode.HOME) return
        val existing = if (append) cur.items else emptyList()
        if (append) _gridState.value = cur.copy(isLoadingMore = true)

        val nowMs = System.currentTimeMillis()
        val (pageRows, total) = withContext(Dispatchers.IO) {
            if (cur.mode == ScreenshotOrganizerMode.SEARCH && searchText.isNotBlank()) {
                val matchExpr = ScreenshotClassifier.buildFtsMatchQuery(searchText)
                if (matchExpr.isBlank()) {
                    emptyList<ScreenshotJoinedRow>() to 0
                } else {
                    val countSql = SimpleSQLiteQuery(
                        "SELECT COUNT(*) FROM screenshot_fts WHERE screenshot_fts MATCH ?",
                        arrayOf(matchExpr),
                    )
                    val dataSql = SimpleSQLiteQuery(
                        """
                        SELECT s.assetId, f.fileName, f.mimeType, f.contentUri, f.localPath, f.thumbnailPath,
                               f.sha256, f.bucketName, f.sizeBytes, f.status, f.remoteId, f.localDeleted,
                               f.primaryProvider, f.targetAccountId, f.encryptionMetadata,
                               s.category, s.manualOverride, s.ocrText, s.userNote, s.ocrStatus,
                               s.capturedAtMillis, s.indexedAtMillis
                        FROM screenshot_fts fts
                        INNER JOIN screenshot_index s ON s.assetId = fts.assetId
                        INNER JOIN file_records f ON f.id = s.assetId
                        WHERE screenshot_fts MATCH ?
                        ORDER BY s.capturedAtMillis DESC, s.assetId DESC
                        LIMIT ? OFFSET ?
                        """.trimIndent(),
                        arrayOf<Any>(matchExpr, PAGE_SIZE, existing.size),
                    )
                    runCatching {
                        screenshotIndexDao.searchOrListRaw(dataSql) to screenshotIndexDao.countRaw(countSql)
                    }.getOrElse {
                        // Safe LIKE fallback if OEM SQLite rejects query syntax
                        val like = "%${searchText.lowercase()}%"
                        val fallbackCount = SimpleSQLiteQuery(
                            """
                            SELECT COUNT(*) FROM screenshot_index s
                            INNER JOIN file_records f ON f.id = s.assetId
                            WHERE LOWER(s.ocrText) LIKE ? OR LOWER(s.userNote) LIKE ? OR LOWER(f.fileName) LIKE ? OR LOWER(s.category) LIKE ?
                            """.trimIndent(),
                            arrayOf(like, like, like, like),
                        )
                        val fallbackData = SimpleSQLiteQuery(
                            """
                            SELECT s.assetId, f.fileName, f.mimeType, f.contentUri, f.localPath, f.thumbnailPath,
                                   f.sha256, f.bucketName, f.sizeBytes, f.status, f.remoteId, f.localDeleted,
                                   f.primaryProvider, f.targetAccountId, f.encryptionMetadata,
                                   s.category, s.manualOverride, s.ocrText, s.userNote, s.ocrStatus,
                                   s.capturedAtMillis, s.indexedAtMillis
                            FROM screenshot_index s
                            INNER JOIN file_records f ON f.id = s.assetId
                            WHERE LOWER(s.ocrText) LIKE ? OR LOWER(s.userNote) LIKE ? OR LOWER(f.fileName) LIKE ? OR LOWER(s.category) LIKE ?
                            ORDER BY s.capturedAtMillis DESC, s.assetId DESC
                            LIMIT ? OFFSET ?
                            """.trimIndent(),
                            arrayOf<Any>(like, like, like, like, PAGE_SIZE, existing.size),
                        )
                        screenshotIndexDao.searchOrListRaw(fallbackData) to screenshotIndexDao.countRaw(fallbackCount)
                    }
                }
            } else {
                val clauses = mutableListOf<String>()
                val args = mutableListOf<Any>()
                if (cur.mode == ScreenshotOrganizerMode.CATEGORY && cur.activeCategory != null) {
                    clauses += "s.category = ?"
                    args += cur.activeCategory.id
                }
                if (cur.mode == ScreenshotOrganizerMode.ALL) {
                    when (cur.subFilter) {
                        ScreenshotSubFilter.ALL, ScreenshotSubFilter.BY_MONTH -> Unit
                        ScreenshotSubFilter.LARGE -> {
                            clauses += "f.sizeBytes > ?"
                            args += 2L * 1024L * 1024L
                        }
                        ScreenshotSubFilter.OLD -> {
                            clauses += "s.capturedAtMillis > 0 AND s.capturedAtMillis < ?"
                            args += (nowMs - 30L * 24L * 60L * 60L * 1000L).coerceAtLeast(0L)
                        }
                    }
                }
                val where = if (clauses.isNotEmpty()) "WHERE ${clauses.joinToString(" AND ")}" else ""
                val countSql = SimpleSQLiteQuery(
                    "SELECT COUNT(*) FROM screenshot_index s INNER JOIN file_records f ON f.id = s.assetId $where",
                    args.toTypedArray(),
                )
                val dataArgs = ArrayList<Any>(args).apply {
                    add(PAGE_SIZE)
                    add(existing.size)
                }
                val dataSql = SimpleSQLiteQuery(
                    """
                    SELECT s.assetId, f.fileName, f.mimeType, f.contentUri, f.localPath, f.thumbnailPath,
                           f.sha256, f.bucketName, f.sizeBytes, f.status, f.remoteId, f.localDeleted,
                           f.primaryProvider, f.targetAccountId, f.encryptionMetadata,
                           s.category, s.manualOverride, s.ocrText, s.userNote, s.ocrStatus,
                           s.capturedAtMillis, s.indexedAtMillis
                    FROM screenshot_index s
                    INNER JOIN file_records f ON f.id = s.assetId
                    $where
                    ORDER BY s.capturedAtMillis DESC, s.assetId DESC
                    LIMIT ? OFFSET ?
                    """.trimIndent(),
                    dataArgs.toTypedArray(),
                )
                screenshotIndexDao.searchOrListRaw(dataSql) to screenshotIndexDao.countRaw(countSql)
            }
        }

        val combined = if (append) (existing + pageRows).distinctBy { it.assetId } else pageRows
        _gridState.value = _gridState.value.copy(
            items = combined,
            totalCount = total,
            hasMore = combined.size < total && pageRows.isNotEmpty(),
            isLoadingMore = false,
        )
    }

    fun openDetail(assetId: Long) {
        viewModelScope.launch {
            _detailRow.value = withContext(Dispatchers.IO) {
                screenshotIndexDao.getJoinedById(assetId)
            }
        }
    }

    fun closeDetail() {
        _detailRow.value = null
    }

    fun updateCategory(assetId: Long, category: ScreenshotCategory) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                screenshotIndexDao.updateCategory(assetId, category.id, manualOverride = true)
            }
            _detailRow.value = withContext(Dispatchers.IO) { screenshotIndexDao.getJoinedById(assetId) }
            _statusToast.value = "Moved to ${category.label} (pinned manually)."
            if (_gridState.value.mode != ScreenshotOrganizerMode.HOME) {
                loadGridPage(append = false, searchText = _searchInput.value.trim())
            }
        }
    }

    fun updateNote(assetId: Long, note: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                screenshotIndexDao.updateNote(assetId, note.trim())
            }
            _detailRow.value = withContext(Dispatchers.IO) { screenshotIndexDao.getJoinedById(assetId) }
            _statusToast.value = "Note saved & searchable!"
        }
    }

    fun scanNewScreenshots() {
        viewModelScope.launch {
            val added = indexerManager.syncNewScreenshots()
            indexerManager.resume()
            _statusToast.value = if (added > 0) "Found $added new screenshot(s) — indexing..." else "No new screenshots found."
        }
    }

    fun togglePauseResume() {
        if (uiState.value.workerStatus.paused) {
            indexerManager.resume()
        } else {
            indexerManager.pause()
        }
    }

    fun recategorizeAll() {
        viewModelScope.launch {
            val (checked, updated) = indexerManager.recategorizeAllNonManual()
            _statusToast.value = "Re-categorized $updated of $checked screenshots."
            if (_gridState.value.mode != ScreenshotOrganizerMode.HOME) {
                loadGridPage(append = false, searchText = _searchInput.value.trim())
            }
        }
    }

    fun saveGeminiApiKey(key: String) {
        viewModelScope.launch {
            val saved = indexerManager.saveGeminiApiKey(key)
            _statusToast.value = if (saved) "Gemini API key saved encrypted." else "Gemini API key removed."
        }
    }

    fun smartSortOtherWithGemini() {
        viewModelScope.launch {
            _statusToast.value = "Sorting 'Other' screenshots with Gemini API..."
            val res = indexerManager.smartSortOtherWithGemini()
            _statusToast.value = res.fold(
                onSuccess = { (checked, updated) -> "Gemini updated $updated of $checked screenshot(s)." },
                onFailure = { err -> "Gemini sort failed: ${err.message}" },
            )
            if (_gridState.value.mode != ScreenshotOrganizerMode.HOME) {
                loadGridPage(append = false, searchText = _searchInput.value.trim())
            }
        }
    }

    suspend fun getFileRecord(assetId: Long): FileRecordEntity? = withContext(Dispatchers.IO) {
        fileRecordDao.getById(assetId)
    }

    fun clearToast() {
        _statusToast.value = null
    }

    fun refreshAfterExternalDelete() {
        _detailRow.value = null
        viewModelScope.launch {
            if (_gridState.value.mode != ScreenshotOrganizerMode.HOME) {
                loadGridPage(append = false, searchText = _searchInput.value.trim())
            }
        }
    }

    companion object {
        const val PAGE_SIZE = 40
    }
}
