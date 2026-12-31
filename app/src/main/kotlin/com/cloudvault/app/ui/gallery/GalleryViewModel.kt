package com.cloudvault.app.ui.gallery

import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderCountRow
import com.cloudvault.app.data.local.dao.ScreenshotIndexDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.media.AudioId3Metadata
import com.cloudvault.app.data.media.RichPreviewCacheManager
import com.cloudvault.app.domain.gallery.AudioFilterPill
import com.cloudvault.app.domain.gallery.AudioSortMode
import com.cloudvault.app.domain.screenshots.ScreenshotCategory
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.media.MediaPlaybackResolver
import com.cloudvault.app.data.media.MediaStoreDeleteHelper
import com.cloudvault.app.data.media.MediaStoreDeleteOutcome
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.media.ResolvedMediaSource
import com.cloudvault.app.data.media.ThumbnailCacheManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.RangeStreamCapable
import com.cloudvault.app.domain.gallery.AlbumCardModel
import com.cloudvault.app.domain.gallery.AlbumGrouping
import com.cloudvault.app.domain.gallery.AlbumSortMode
import com.cloudvault.app.domain.gallery.FileCategoryFilter
import com.cloudvault.app.domain.gallery.FileSortMode
import com.cloudvault.app.domain.gallery.IntelligentClassificationMode
import com.cloudvault.app.domain.gallery.ScreenshotSubFilter
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.playback.AudioPlayerController
import com.cloudvault.app.util.Sha256Hasher
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class GalleryDateGroup(
    val dateLabel: String,
    val items: List<FileRecordEntity>,
    val itemIds: List<Long> = items.map { it.id },
)

data class PendingSingleDelete(
    val record: FileRecordEntity,
    val pendingIntent: PendingIntent,
    val keepCloudRecord: Boolean,
)

data class PendingBatchDelete(
    val records: List<FileRecordEntity>,
    val pendingIntent: PendingIntent,
    val keepCloudRecord: Boolean,
)

data class AlbumsUiState(
    val albums: List<AlbumCardModel> = emptyList(),
    val coversById: Map<Long, FileRecordEntity> = emptyMap(),
    val sortMode: AlbumSortMode = AlbumSortMode.MOST_ITEMS,
    val classificationMode: IntelligentClassificationMode = IntelligentClassificationMode.OFF,
)

data class PagedFilesUiState(
    val items: List<FileRecordEntity> = emptyList(),
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val filter: FileCategoryFilter = FileCategoryFilter.ALL,
    val sortMode: FileSortMode = FileSortMode.DATE_DESC,
    val searchQuery: String = "",
    val activeAlbum: AlbumCardModel? = null,
    val screenshotSubFilter: ScreenshotSubFilter = ScreenshotSubFilter.ALL,
)

data class GalleryUiState(
    val visualGroups: List<GalleryDateGroup> = emptyList(),
    val visualItems: List<FileRecordEntity> = emptyList(),
    val audioItems: List<FileRecordEntity> = emptyList(),
    val totalFileCount: Int = 0,
    val accountsById: Map<Long, BackendAccountEntity> = emptyMap(),
    val timelineGrouping: String = "DAY",
    val audioPlayback: AudioPlaybackState = AudioPlaybackState(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class GalleryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val fileRecordDao: FileRecordDao,
    private val screenshotIndexDao: ScreenshotIndexDao,
    private val backendAccountDao: BackendAccountDao,
    private val syncQueueDao: SyncQueueDao,
    private val uploadScheduler: UploadScheduler,
    private val backendRegistry: BackendRegistry,
    private val thumbnailCacheManager: ThumbnailCacheManager,
    private val richPreviewCacheManager: RichPreviewCacheManager,
    private val mediaPlaybackResolver: MediaPlaybackResolver,
    private val audioPlayerController: AudioPlayerController,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val mediaStoreDeleteHelper: MediaStoreDeleteHelper,
    private val appPreferences: AppPreferences,
) : ViewModel() {

    private val _viewerState = MutableStateFlow<ViewerState>(ViewerState.Closed)
    val viewerState: StateFlow<ViewerState> = _viewerState.asStateFlow()

    private val _fileActionMessage = MutableStateFlow<String?>(null)
    val fileActionMessage: StateFlow<String?> = _fileActionMessage.asStateFlow()

    private val _pendingDeleteConsent = MutableStateFlow<PendingSingleDelete?>(null)
    val pendingDeleteConsent: StateFlow<PendingSingleDelete?> = _pendingDeleteConsent.asStateFlow()

    private val _pendingBatchDeleteConsent = MutableStateFlow<PendingBatchDelete?>(null)
    val pendingBatchDeleteConsent: StateFlow<PendingBatchDelete?> = _pendingBatchDeleteConsent.asStateFlow()

    private val _showLargeFilesPrompt = MutableStateFlow(false)
    val showLargeFilesPrompt: StateFlow<Boolean> = _showLargeFilesPrompt.asStateFlow()

    val largePendingFiles: StateFlow<List<FileRecordEntity>> =
        fileRecordDao.observeLargePendingApproval()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectionController = SelectionController()

    val audioPlayback: StateFlow<AudioPlaybackState> = audioPlayerController.state

    val uiState: StateFlow<GalleryUiState> = combine(
        fileRecordDao.observeByCategories(listOf(MediaCategory.IMAGE, MediaCategory.VIDEO)),
        fileRecordDao.observeByCategories(listOf(MediaCategory.AUDIO)),
        fileRecordDao.observeTotalCount(),
        backendAccountDao.observeAll(),
        appPreferences.settings,
    ) { visuals, audio, totalCount, accounts, settings ->
        val groupedVisuals = groupByDate(visuals, settings.timelineGrouping)
        GalleryUiState(
            visualGroups = groupedVisuals,
            visualItems = visuals,
            audioItems = audio,
            totalFileCount = totalCount,
            accountsById = accounts.associateBy { it.id },
            timelineGrouping = settings.timelineGrouping,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = GalleryUiState(),
        )

    private val _albumSortMode = MutableStateFlow(AlbumSortMode.MOST_ITEMS)
    private val _activeAlbum = MutableStateFlow<AlbumCardModel?>(null)
    private val _filesFilter = MutableStateFlow(FileCategoryFilter.ALL)
    private val _filesFolder = MutableStateFlow<String?>(null)
    val filesFolder: StateFlow<String?> = _filesFolder.asStateFlow()
    private val _filesSortMode = MutableStateFlow(FileSortMode.DATE_DESC)
    private val _filesSearchInput = MutableStateFlow("")
    private val _screenshotSubFilter = MutableStateFlow(ScreenshotSubFilter.ALL)
    private val _pagedFiles = MutableStateFlow(PagedFilesUiState())
    val pagedFilesState: StateFlow<PagedFilesUiState> = _pagedFiles.asStateFlow()

    val documentFolders: StateFlow<List<FolderCountRow>> = fileRecordDao.observeDocumentFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val audioFolders: StateFlow<List<FolderCountRow>> = fileRecordDao.observeAudioFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val searchQuery: StateFlow<String> = _filesSearchInput.asStateFlow()

    val albumsUiState: StateFlow<AlbumsUiState> = combine(
        fileRecordDao.observeAlbumBuckets(),
        fileRecordDao.observeCloudOnlyCount(),
        _albumSortMode,
        appPreferences.settings,
    ) { rows, cloudOnlyCount, sortMode, settings ->
        val cloudCoverId = if (cloudOnlyCount > 0) fileRecordDao.getLatestCloudOnlyCoverId() else null
        val (cards, _) = AlbumGrouping.buildAlbumGrid(
            rows = rows,
            cloudOnlyCount = cloudOnlyCount,
            cloudOnlyCoverId = cloudCoverId,
            sortMode = sortMode,
        )
        val neededIds = cards.flatMap { it.coverIds }.distinct()
        val covers = if (neededIds.isNotEmpty()) {
            fileRecordDao.getByIds(neededIds).associateBy { it.id }
        } else {
            emptyMap()
        }
        val mode = runCatching {
            IntelligentClassificationMode.valueOf(settings.intelligentClassificationMode)
        }.getOrDefault(IntelligentClassificationMode.OFF)
        AlbumsUiState(
            albums = cards,
            coversById = covers,
            sortMode = sortMode,
            classificationMode = mode,
        )
    }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AlbumsUiState(),
        )

    private val _albumDetailState = MutableStateFlow(PagedFilesUiState())
    val albumDetailState: StateFlow<PagedFilesUiState> = _albumDetailState.asStateFlow()

    init {
        // Indexed paginated query with 150ms debounced search for Docs & Files tab
        viewModelScope.launch {
            combine(
                _filesFilter,
                _filesFolder,
                _filesSortMode,
                _filesSearchInput.debounce(150L),
            ) { filter, folder, sort, search -> listOf(filter, folder, sort, search) }
                .collect { tuple ->
                    val filter = tuple[0] as FileCategoryFilter
                    val folder = tuple[1] as String?
                    val sort = tuple[2] as FileSortMode
                    val search = tuple[3] as String
                    loadFilesPageInternal(filter = filter, folder = folder, sort = sort, search = search, append = false)
                }
        }
        // Indexed paginated query for Album Detail / Screenshot Organizer
        viewModelScope.launch {
            combine(
                _activeAlbum,
                _filesSortMode,
                _screenshotSubFilter,
            ) { album, sort, sub -> Triple(album, sort, sub) }
                .collect { (album, sort, sub) ->
                    if (album == null) {
                        _albumDetailState.value = PagedFilesUiState()
                    } else {
                        loadAlbumPageInternal(album = album, sort = sort, subFilter = sub, append = false)
                    }
                }
        }
    }

    fun setAlbumSortMode(mode: AlbumSortMode) {
        _albumSortMode.value = mode
    }

    fun setFilesFilter(filter: FileCategoryFilter) {
        _filesFilter.value = filter
    }

    fun setFilesFolder(folder: String?) {
        _filesFolder.value = folder
    }

    fun setFilesSortMode(mode: FileSortMode) {
        _filesSortMode.value = mode
    }

    fun setFilesSearchQuery(query: String) {
        _filesSearchInput.value = query
    }

    fun openAlbum(album: AlbumCardModel) {
        _screenshotSubFilter.value = ScreenshotSubFilter.ALL
        _activeAlbum.value = album
    }

    fun closeAlbum() {
        _activeAlbum.value = null
    }

    fun setScreenshotSubFilter(filter: ScreenshotSubFilter) {
        _screenshotSubFilter.value = filter
    }

    fun loadNextFilesPage() {
        val current = _pagedFiles.value
        if (current.isLoadingMore || !current.hasMore) return
        viewModelScope.launch {
            loadFilesPageInternal(
                filter = _filesFilter.value,
                folder = _filesFolder.value,
                sort = _filesSortMode.value,
                search = _filesSearchInput.value,
                append = true,
            )
        }
    }

    fun loadNextAlbumPage() {
        val album = _activeAlbum.value ?: return
        val current = _albumDetailState.value
        if (current.isLoadingMore || !current.hasMore) return
        viewModelScope.launch {
            loadAlbumPageInternal(
                album = album,
                sort = _filesSortMode.value,
                subFilter = _screenshotSubFilter.value,
                append = true,
            )
        }
    }

    private suspend fun loadFilesPageInternal(
        filter: FileCategoryFilter,
        folder: String?,
        sort: FileSortMode,
        search: String,
        append: Boolean,
    ) {
        val existing = if (append) _pagedFiles.value.items else emptyList()
        if (append) {
            _pagedFiles.value = _pagedFiles.value.copy(isLoadingMore = true)
        }
        val buckets = folder?.let { listOf(it) }
        val (pageItems, total) = withContext(Dispatchers.IO) {
            val q = AlbumGrouping.buildPagedQuery(
                filter = filter,
                sortMode = sort,
                searchQuery = search,
                rawBucketNames = buckets,
                limit = PAGE_SIZE,
                offset = existing.size,
            )
            val c = AlbumGrouping.buildCountQuery(
                filter = filter,
                searchQuery = search,
                rawBucketNames = buckets,
            )
            fileRecordDao.queryRaw(q) to fileRecordDao.countRaw(c)
        }
        val combined = if (append) (existing + pageItems).distinctBy { it.id } else pageItems
        _pagedFiles.value = PagedFilesUiState(
            items = combined,
            totalCount = total,
            hasMore = combined.size < total && pageItems.isNotEmpty(),
            isLoadingMore = false,
            filter = filter,
            sortMode = sort,
            searchQuery = search,
        )
    }

    private suspend fun loadAlbumPageInternal(
        album: AlbumCardModel,
        sort: FileSortMode,
        subFilter: ScreenshotSubFilter,
        append: Boolean,
    ) {
        val existing = if (append) _albumDetailState.value.items else emptyList()
        if (append) {
            _albumDetailState.value = _albumDetailState.value.copy(isLoadingMore = true)
        }
        val (pageItems, total) = withContext(Dispatchers.IO) {
            val q = AlbumGrouping.buildPagedQuery(
                sortMode = sort,
                rawBucketNames = if (album.isCloudOnly) null else album.rawBucketNames,
                cloudOnlyOnly = album.isCloudOnly,
                screenshotSubFilter = if (album.isScreenshots) subFilter else ScreenshotSubFilter.ALL,
                mediaOnly = true,
                limit = PAGE_SIZE,
                offset = existing.size,
            )
            val c = AlbumGrouping.buildCountQuery(
                rawBucketNames = if (album.isCloudOnly) null else album.rawBucketNames,
                cloudOnlyOnly = album.isCloudOnly,
                screenshotSubFilter = if (album.isScreenshots) subFilter else ScreenshotSubFilter.ALL,
                mediaOnly = true,
            )
            fileRecordDao.queryRaw(q) to fileRecordDao.countRaw(c)
        }
        val combined = if (append) (existing + pageItems).distinctBy { it.id } else pageItems
        _albumDetailState.value = PagedFilesUiState(
            items = combined,
            totalCount = total,
            hasMore = combined.size < total && pageItems.isNotEmpty(),
            isLoadingMore = false,
            sortMode = sort,
            activeAlbum = album,
            screenshotSubFilter = subFilter,
        )
    }

    fun archiveOldScreenshotsToTelegram(album: AlbumCardModel) {
        if (!album.isScreenshots) return
        viewModelScope.launch {
            val (oldShots, telegramAccount) = withContext(Dispatchers.IO) {
                val q = AlbumGrouping.buildPagedQuery(
                    rawBucketNames = album.rawBucketNames,
                    screenshotSubFilter = ScreenshotSubFilter.OLD,
                    mediaOnly = true,
                    limit = 200,
                    offset = 0,
                )
                val rows = fileRecordDao.queryRaw(q).filter { it.status == FileStatus.LOCAL_ONLY && !it.localDeleted }
                val tg = backendAccountDao.getAll().firstOrNull {
                    it.backendType == BackendType.TELEGRAM && it.isEnabled && it.isAuthenticated
                }
                rows to tg
            }
            if (oldShots.isEmpty()) {
                _fileActionMessage.value = "No un-backed-up screenshots older than 30 days found."
                return@launch
            }
            withContext(Dispatchers.IO) {
                val ids = oldShots.map { it.id }
                ids.chunked(500).forEach { chunk ->
                    fileRecordDao.bulkEnqueueForUpload(
                        ids = chunk,
                        accountId = telegramAccount?.id,
                        primaryProvider = "TELEGRAM",
                    )
                    syncQueueDao.upsertAll(
                        chunk.map { id ->
                            SyncQueueEntity(
                                assetId = id,
                                targetProvider = "TELEGRAM",
                                retryCount = 0,
                                nextRetryAt = 0L,
                                priority = 0,
                            )
                        },
                    )
                }
            }
            uploadScheduler.enqueueUploads(ignorePause = false)
            _fileActionMessage.value = if (telegramAccount != null) {
                "Queued ${oldShots.size} old screenshot(s) for Telegram Vault! Free up space after upload verifies."
            } else {
                "Queued ${oldShots.size} old screenshot(s) for Telegram. Connect Telegram in Dashboard → Setup Guide to start."
            }
            loadAlbumPageInternal(album, _filesSortMode.value, _screenshotSubFilter.value, append = false)
        }
    }

    fun refreshPagedLists() {
        viewModelScope.launch {
            loadFilesPageInternal(_filesFilter.value, _filesFolder.value, _filesSortMode.value, _filesSearchInput.value, append = false)
            _activeAlbum.value?.let { loadAlbumPageInternal(it, _filesSortMode.value, _screenshotSubFilter.value, append = false) }
        }
    }

    fun openExternalWithSystemApp(record: FileRecordEntity) {
        viewModelScope.launch {
            _fileActionMessage.value = "Opening ${record.fileName}..."
            when (val resolved = mediaPlaybackResolver.resolveForPlayback(record)) {
                is ResolvedMediaSource.Error -> _fileActionMessage.value = resolved.message
                is ResolvedMediaSource.Ready -> {
                    val uri = toShareableUri(resolved.uri)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, record.mimeType.ifBlank { "*/*" })
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(intent, "Open with"))
                        _fileActionMessage.value = null
                    }.onFailure {
                        _fileActionMessage.value = "No app installed to open ${record.fileName}"
                    }
                }
            }
        }
    }

    fun renameRecord(record: FileRecordEntity, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { fileRecordDao.renameFile(record.id, clean) }
            _fileActionMessage.value = "Renamed to $clean"
            refreshPagedLists()
        }
    }

    fun playAudioTracks(tracks: List<FileRecordEntity>, startIndex: Int) {
        audioPlayerController.playQueue(tracks, startIndex)
    }

    fun playNextAudio(track: FileRecordEntity) {
        audioPlayerController.playNext(track)
        _fileActionMessage.value = "Playing next: ${track.fileName}"
    }

    fun addAudioToQueue(track: FileRecordEntity) {
        audioPlayerController.addToQueue(track)
        _fileActionMessage.value = "Added to Up Next: ${track.fileName}"
    }

    suspend fun loadPdfPreview(record: FileRecordEntity): File? =
        richPreviewCacheManager.getOrRenderPdfPage1(record)

    suspend fun loadAudioArtAndTags(record: FileRecordEntity): Pair<File?, AudioId3Metadata> =
        richPreviewCacheManager.getOrExtractAudioArtAndTags(record)

    fun peekPreviewFile(record: FileRecordEntity): File? =
        richPreviewCacheManager.peekCachedPreviewFile(record)

    fun peekAudioTags(record: FileRecordEntity): AudioId3Metadata? =
        richPreviewCacheManager.peekId3(record)

    fun sourceBadgeFor(record: FileRecordEntity): String {
        val acc = record.targetAccountId?.let { uiState.value.accountsById[it] }
        if (!record.localDeleted && record.status != FileStatus.UPLOADED) return "Local"
        if (record.status == FileStatus.UPLOADED && acc != null) {
            return when (acc.backendType) {
                BackendType.GOOGLE_DRIVE -> "GDrive #${acc.priority + 1}"
                BackendType.TELEGRAM -> "Telegram"
                BackendType.FAKE -> "Cloud"
            }
        }
        return when (record.primaryProvider) {
            "GDRIVE_POOL" -> "GDrive Pool"
            "TELEGRAM" -> "Telegram"
            else -> if (record.localDeleted) "Cloud" else "Local"
        }
    }

    fun setTimelineGrouping(grouping: String) {
        viewModelScope.launch {
            appPreferences.setTimelineGrouping(grouping)
        }
    }

    fun cachedThumbnailFor(record: FileRecordEntity): File? {
        return thumbnailCacheManager.getCachedThumbnailFile(record)
    }

    fun prefetchThumbnail(record: FileRecordEntity) {
        if (thumbnailCacheManager.getCachedThumbnailFile(record) != null) return
        viewModelScope.launch {
            thumbnailCacheManager.ensureThumbnail(record)
        }
    }

    fun openAnyRecord(record: FileRecordEntity) {
        when (record.category) {
            MediaCategory.IMAGE, MediaCategory.VIDEO -> openMediaItem(record)
            MediaCategory.AUDIO -> {
                val idx = uiState.value.audioItems.indexOfFirst { it.id == record.id }
                if (idx >= 0) {
                    playAudioTrack(idx)
                } else {
                    audioPlayerController.playQueue(listOf(record), 0)
                }
            }
            MediaCategory.DOCUMENT -> openDocumentFile(record)
        }
    }

    fun openMediaItem(record: FileRecordEntity) {
        viewModelScope.launch {
            val badge = sourceBadgeFor(record)
            // Use direct HTTP Range streaming for unencrypted cloud videos on Google Drive
            val acc = record.targetAccountId?.let { uiState.value.accountsById[it] }
            if (record.category == MediaCategory.VIDEO &&
                record.localDeleted &&
                record.encryptionMetadata.isNullOrBlank() &&
                record.remoteId != null &&
                acc != null &&
                acc.backendType == BackendType.GOOGLE_DRIVE
            ) {
                val backend = backendRegistry.getOrNull(acc.backendType)
                if (backend is RangeStreamCapable) {
                    val streamProvider: suspend (ByteRange) -> Result<InputStream> = { range ->
                        backend.openRangeStream(acc, record.remoteId, record.remoteMetadata, range)
                    }
                    _viewerState.value = ViewerState.Open(
                        record = record,
                        uri = Uri.parse("cloudvault://drive/${record.remoteId}"),
                        fromCloudCache = true,
                        sourceBadge = badge,
                        rangeStreamProvider = streamProvider,
                    )
                    return@launch
                }
            }

            _viewerState.value = ViewerState.Downloading(record, 0f)
            val resolved = mediaPlaybackResolver.resolveForPlayback(record) { done, total ->
                val fraction = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                _viewerState.value = ViewerState.Downloading(record, fraction)
            }
            _viewerState.value = when (resolved) {
                is ResolvedMediaSource.Ready -> ViewerState.Open(
                    record = record,
                    uri = resolved.uri,
                    fromCloudCache = resolved.isFromCloudCache,
                    sourceBadge = if (resolved.isFromCloudCache) badge else "Local",
                )
                is ResolvedMediaSource.Error -> ViewerState.Error(record, resolved.message)
            }
        }
    }

    private fun openDocumentFile(record: FileRecordEntity) {
        viewModelScope.launch {
            _fileActionMessage.value = "Opening ${record.fileName}..."
            when (val resolved = mediaPlaybackResolver.resolveForPlayback(record)) {
                is ResolvedMediaSource.Error -> {
                    _fileActionMessage.value = resolved.message
                }
                is ResolvedMediaSource.Ready -> {
                    val shareableUri = toShareableUri(resolved.uri)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(shareableUri, record.mimeType)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching {
                        context.startActivity(intent)
                        _fileActionMessage.value = null
                    }.onFailure {
                        _fileActionMessage.value = "No app installed on device to open ${record.fileName} (${record.mimeType})"
                    }
                }
            }
        }
    }

    private fun toShareableUri(uri: Uri): Uri {
        if (uri.scheme != "file") return uri
        val file = uri.path?.let(::File) ?: return uri
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrDefault(uri)
    }

    fun clearFileMessage() {
        _fileActionMessage.value = null
    }

    fun openLargeFilesPrompt() {
        _showLargeFilesPrompt.value = true
    }

    fun dismissLargeFilesPrompt() {
        _showLargeFilesPrompt.value = false
    }

    fun queueApprovedLargeFiles(ids: Set<Long>, backendType: BackendType?) {
        if (ids.isEmpty()) return
        batchQueueSelected(ids, backendType)
        _showLargeFilesPrompt.value = false
    }

    fun shareSelected(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _fileActionMessage.value = "Preparing ${ids.size} item(s) to share..."
            val records = withContext(Dispatchers.IO) { fileRecordDao.getByIds(ids.toList()) }
            val uris = ArrayList<Uri>(records.size)
            var lastMime = "*/*"
            var failed = 0
            for (rec in records) {
                when (val resolved = mediaPlaybackResolver.resolveForPlayback(rec)) {
                    is ResolvedMediaSource.Ready -> {
                        uris += toShareableUri(resolved.uri)
                        lastMime = rec.mimeType.ifBlank { "*/*" }
                    }
                    is ResolvedMediaSource.Error -> failed++
                }
            }
            if (uris.isEmpty()) {
                _fileActionMessage.value = "Could not prepare selected files for sharing."
                return@launch
            }
            val shareIntent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = lastMime
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            runCatching {
                val chooser = Intent.createChooser(shareIntent, "Share ${uris.size} item(s)").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
                _fileActionMessage.value = if (failed > 0) "Shared ${uris.size} item(s) ($failed unavailable)." else null
            }.onFailure {
                _fileActionMessage.value = "Could not open Share Sheet: ${it.message}"
            }
        }
    }

    fun batchQueueSelected(ids: Set<Long>, backendType: BackendType?) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val (accounts, targetIds) = withContext(Dispatchers.IO) {
                backendAccountDao.getAll() to ids.toList()
            }
            val matched = backendType?.let { type ->
                accounts.firstOrNull { it.backendType == type && it.isEnabled && it.isAuthenticated }
            }
            val providerLabel = when (backendType) {
                BackendType.TELEGRAM -> "TELEGRAM"
                BackendType.GOOGLE_DRIVE -> "GDRIVE_POOL"
                BackendType.FAKE -> "FAKE"
                null -> "AUTO"
            }
            withContext(Dispatchers.IO) {
                targetIds.chunked(500).forEach { chunk ->
                    fileRecordDao.bulkEnqueueForUpload(
                        ids = chunk,
                        accountId = matched?.id,
                        primaryProvider = if (providerLabel == "AUTO") null else providerLabel,
                    )
                    syncQueueDao.upsertAll(
                        chunk.map { id ->
                            SyncQueueEntity(assetId = id, targetProvider = providerLabel, retryCount = 0, nextRetryAt = 0L, priority = 0)
                        },
                    )
                }
            }
            uploadScheduler.enqueueUploads(ignorePause = false)
            selectionController.clear()
            val label = when (backendType) {
                BackendType.TELEGRAM -> "Telegram Vault"
                BackendType.GOOGLE_DRIVE -> "Google Drive Pool"
                else -> "Auto Router"
            }
            _fileActionMessage.value = "Queued ${targetIds.size} item(s) for $label!"
            refreshPagedLists()
        }
    }

    fun batchDownloadSelected(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _fileActionMessage.value = "Downloading ${ids.size} item(s) to device cache..."
            val records = withContext(Dispatchers.IO) { fileRecordDao.getByIds(ids.toList()) }
            var readyCount = 0
            var failCount = 0
            for (rec in records) {
                when (mediaPlaybackResolver.resolveForPlayback(rec)) {
                    is ResolvedMediaSource.Ready -> readyCount++
                    is ResolvedMediaSource.Error -> failCount++
                }
            }
            selectionController.clear()
            _fileActionMessage.value = if (failCount > 0) {
                "Cached $readyCount item(s) locally ($failCount unavailable)."
            } else {
                "All $readyCount item(s) ready locally on device!"
            }
        }
    }

    fun batchRecategorizeScreenshots(ids: Set<Long>, category: ScreenshotCategory) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ids.forEach { id ->
                    screenshotIndexDao.updateCategory(id, category.id, manualOverride = true)
                }
            }
            selectionController.clear()
            _fileActionMessage.value = "Moved ${ids.size} screenshot(s) to ${category.label}."
        }
    }

    fun copyOcrTextForSelected(ids: Set<Long>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val combined = withContext(Dispatchers.IO) {
                ids.mapNotNull { id ->
                    screenshotIndexDao.getJoinedById(id)?.ocrText?.takeIf { it.isNotBlank() }
                }.joinToString("\n\n---\n\n")
            }
            if (combined.isBlank()) {
                _fileActionMessage.value = "No text found in selected screenshots yet."
            } else {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Screenshots Text", combined))
                _fileActionMessage.value = "Copied extracted text from selected screenshots."
            }
        }
    }

    fun requestBatchDelete(ids: Set<Long>, deletePhone: Boolean, deleteCloud: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val records = withContext(Dispatchers.IO) { fileRecordDao.getByIds(ids.toList()) }
            if (records.isEmpty()) return@launch
            var cloudFailed = 0
            val eligibleForPhone = mutableListOf<FileRecordEntity>()
            val cloudOnlyDeleted = mutableListOf<Long>()

            if (deleteCloud) {
                for (rec in records) {
                    if (rec.status == FileStatus.UPLOADED && !rec.remoteId.isNullOrBlank()) {
                        val acc = rec.targetAccountId?.let { backendAccountDao.getById(it) }
                        val backend = acc?.let { backendRegistry.getOrNull(it.backendType) }
                        if (acc == null || backend == null) {
                            cloudFailed++
                            continue
                        }
                        val res = backend.delete(acc, rec.remoteId, rec.remoteMetadata)
                        if (res.isFailure) {
                            cloudFailed++
                            continue
                        }
                        val delta = (rec.remoteSizeBytes ?: rec.sizeBytes).coerceAtLeast(0L)
                        runCatching {
                            backendAccountDao.update(
                                acc.copy(
                                    appUsedBytes = (acc.appUsedBytes - delta).coerceAtLeast(0L),
                                    usedBytes = (acc.usedBytes - delta).coerceAtLeast(0L),
                                ),
                            )
                        }
                    }
                    if (deletePhone) {
                        if (rec.localDeleted) {
                            cloudOnlyDeleted += rec.id
                        } else {
                            eligibleForPhone += rec
                        }
                    } else if (rec.localDeleted) {
                        cloudOnlyDeleted += rec.id
                    } else {
                        // Cloud-only delete while keeping phone copy -> clear remote link, keep LOCAL_ONLY
                        fileRecordDao.removeFromQueue(rec.id)
                    }
                }
                withContext(Dispatchers.IO) {
                    cloudOnlyDeleted.forEach { fileRecordDao.deleteById(it) }
                }
            } else if (deletePhone) {
                eligibleForPhone += records.filter { !it.localDeleted }
            }

            selectionController.clear()
            if (deletePhone && eligibleForPhone.isNotEmpty()) {
                if (!deleteCloud) {
                    withContext(Dispatchers.IO) {
                        eligibleForPhone.forEach { rec ->
                            if (rec.status == FileStatus.UPLOADED) {
                                persistCloudPreview(rec)
                            }
                        }
                    }
                }
                when (
                    val outcome = mediaStoreDeleteHelper.requestBatchDeleteFromGallery(
                        records = eligibleForPhone,
                        keepCloudRecord = !deleteCloud,
                    )
                ) {
                    is MediaStoreDeleteOutcome.NeedsUserConsent -> {
                        _pendingBatchDeleteConsent.value = PendingBatchDelete(
                            records = outcome.recordsPendingDeletion,
                            pendingIntent = outcome.pendingIntent,
                            keepCloudRecord = !deleteCloud,
                        )
                    }
                    is MediaStoreDeleteOutcome.Completed -> {
                        _fileActionMessage.value = "Deleted ${outcome.deletedCount} item(s)${if (cloudFailed > 0) " ($cloudFailed cloud failed — kept safe)" else ""}."
                        refreshPagedLists()
                    }
                }
            } else {
                _fileActionMessage.value = when {
                    cloudFailed > 0 -> "Done ($cloudFailed cloud delete(s) failed — local copy kept safe)."
                    deleteCloud && !deletePhone -> "Removed cloud backups for selected items."
                    else -> "Updated selected items."
                }
                refreshPagedLists()
            }
        }
    }

    fun onBatchDeleteConsentResult(pending: PendingBatchDelete, approved: Boolean) {
        _pendingBatchDeleteConsent.value = null
        if (!approved) {
            _fileActionMessage.value = "Batch phone delete cancelled."
            return
        }
        viewModelScope.launch {
            val count = mediaStoreDeleteHelper.confirmBatchGalleryDeletion(pending.records, pending.keepCloudRecord)
            _fileActionMessage.value = if (pending.keepCloudRecord) {
                "Deleted $count item(s) from phone — backed-up copies stay safe in the cloud!"
            } else {
                "Deleted $count item(s)."
            }
            refreshPagedLists()
        }
    }

    fun requestDeleteFromPhoneOnly(record: FileRecordEntity) {
        viewModelScope.launch {
            val keepCloudRecord = record.status == FileStatus.UPLOADED && !record.remoteId.isNullOrBlank()
            if (keepCloudRecord) {
                withContext(Dispatchers.IO) {
                    persistCloudPreview(record)
                }
            }
            startLocalDelete(record = record, keepCloudRecord = keepCloudRecord)
        }
    }

    private suspend fun persistCloudPreview(record: FileRecordEntity) {
        when (record.category) {
            MediaCategory.IMAGE, MediaCategory.VIDEO -> thumbnailCacheManager.persistThumbnailForCloudOnly(record)
            MediaCategory.AUDIO, MediaCategory.DOCUMENT -> richPreviewCacheManager.persistPreviewForCloudOnly(record)
        }
    }

    fun requestDeleteFromBothCloudAndPhone(record: FileRecordEntity) {
        viewModelScope.launch {
            val remoteId = record.remoteId
            val accountId = record.targetAccountId
            if (record.status == FileStatus.UPLOADED && !remoteId.isNullOrBlank()) {
                val account = accountId?.let { backendAccountDao.getById(it) }
                val backend = account?.let { backendRegistry.getOrNull(it.backendType) }
                if (account == null || backend == null) {
                    _fileActionMessage.value = "Reconnect the cloud account for ${record.fileName} before deleting from cloud."
                    return@launch
                }
                _fileActionMessage.value = "Deleting ${record.fileName} from cloud..."
                val cloudRes = backend.delete(account, remoteId, record.remoteMetadata)
                if (cloudRes.isFailure) {
                    _fileActionMessage.value = "Cloud delete failed (${cloudRes.exceptionOrNull()?.message}). Local copy was kept safe."
                    return@launch
                }
                val usedDelta = (record.remoteSizeBytes ?: record.sizeBytes).coerceAtLeast(0L)
                runCatching {
                    val updatedApp = (account.appUsedBytes - usedDelta).coerceAtLeast(0L)
                    val updatedUsed = (account.usedBytes - usedDelta).coerceAtLeast(0L)
                    backendAccountDao.update(account.copy(appUsedBytes = updatedApp, usedBytes = updatedUsed))
                }
            }

            if (record.localDeleted) {
                fileRecordDao.deleteById(record.id)
                onDeletedFromPhoneSuccess(record, keepCloudRecord = false, deletedBoth = true)
            } else {
                startLocalDelete(record = record, keepCloudRecord = false, deletedBoth = record.status == FileStatus.UPLOADED)
            }
        }
    }

    private suspend fun startLocalDelete(
        record: FileRecordEntity,
        keepCloudRecord: Boolean,
        deletedBoth: Boolean = false,
    ) {
        when (
            val outcome = mediaStoreDeleteHelper.requestDeleteSingleFromGallery(
                record = record,
                keepCloudRecord = keepCloudRecord,
            )
        ) {
            is MediaStoreDeleteOutcome.NeedsUserConsent -> {
                _pendingDeleteConsent.value = PendingSingleDelete(
                    record = record,
                    pendingIntent = outcome.pendingIntent,
                    keepCloudRecord = keepCloudRecord,
                )
            }
            is MediaStoreDeleteOutcome.Completed -> {
                if (outcome.deletedCount > 0) {
                    onDeletedFromPhoneSuccess(record, keepCloudRecord, deletedBoth = deletedBoth)
                } else {
                    _fileActionMessage.value = if (deletedBoth) {
                        fileRecordDao.deleteById(record.id)
                        onDeletedFromPhoneSuccess(record, keepCloudRecord = false, deletedBoth = true)
                        "Deleted ${record.fileName} from cloud (phone file was already missing or locked)."
                    } else {
                        "Could not delete ${record.fileName} from phone storage."
                    }
                }
            }
        }
    }

    fun onSingleDeleteConsentResult(
        record: FileRecordEntity,
        keepCloudRecord: Boolean,
        approved: Boolean,
    ) {
        _pendingDeleteConsent.value = null
        if (!approved) {
            _fileActionMessage.value = if (!keepCloudRecord && record.status == FileStatus.UPLOADED) {
                "Cloud copy deleted. Phone delete was cancelled."
            } else {
                "Delete cancelled."
            }
            return
        }
        viewModelScope.launch {
            val ok = mediaStoreDeleteHelper.confirmSingleGalleryDeletion(record, keepCloudRecord)
            if (ok) {
                onDeletedFromPhoneSuccess(
                    record = record,
                    keepCloudRecord = keepCloudRecord,
                    deletedBoth = !keepCloudRecord && record.status == FileStatus.UPLOADED,
                )
            } else {
                _fileActionMessage.value = "Could not confirm deletion of ${record.fileName}."
            }
        }
    }

    private suspend fun onDeletedFromPhoneSuccess(
        record: FileRecordEntity,
        keepCloudRecord: Boolean,
        deletedBoth: Boolean = false,
    ) {
        if (!keepCloudRecord) {
            syncQueueDao.deleteByAssetId(record.id)
            runCatching { thumbnailCacheManager.getCachedThumbnailFile(record)?.delete() }
        }
        val currentOpen = _viewerState.value as? ViewerState.Open
        if (currentOpen != null && currentOpen.record.id == record.id) {
            if (keepCloudRecord) {
                val refreshed = withContext(Dispatchers.IO) { fileRecordDao.getById(record.id) }
                    ?: record.copy(localDeleted = true)
                _viewerState.value = currentOpen.copy(
                    record = refreshed,
                    fromCloudCache = true,
                    sourceBadge = sourceBadgeFor(refreshed),
                )
            } else {
                _viewerState.value = ViewerState.Closed
            }
        }
        _fileActionMessage.value = when {
            deletedBoth && record.localDeleted -> "Deleted ${record.fileName} from cloud."
            deletedBoth -> "Deleted ${record.fileName} from both cloud and phone."
            keepCloudRecord -> "Deleted ${record.fileName} from phone — still safe in the cloud!"
            else -> "Deleted ${record.fileName} from phone storage."
        }
        refreshPagedLists()
    }

    fun queueFileForDestination(record: FileRecordEntity, backendType: BackendType?) {
        viewModelScope.launch {
            val accounts = backendAccountDao.getAll()
            val matchedAccount = backendType?.let { type ->
                accounts.firstOrNull { it.backendType == type && it.isEnabled && it.isAuthenticated }
            }
            val providerLabel = when (backendType) {
                BackendType.TELEGRAM -> "TELEGRAM"
                BackendType.GOOGLE_DRIVE -> "GDRIVE_POOL"
                BackendType.FAKE -> "FAKE"
                null -> "AUTO"
            }
            fileRecordDao.enqueueForUpload(
                id = record.id,
                accountId = matchedAccount?.id,
                primaryProvider = if (providerLabel == "AUTO") null else providerLabel,
            )
            syncQueueDao.upsert(
                SyncQueueEntity(
                    assetId = record.id,
                    targetProvider = providerLabel,
                    retryCount = 0,
                    nextRetryAt = 0L,
                    priority = 0,
                ),
            )
            uploadScheduler.enqueueUploads(ignorePause = false)
            val destLabel = when (backendType) {
                BackendType.TELEGRAM -> "Telegram"
                BackendType.GOOGLE_DRIVE -> "Google Drive"
                else -> "Auto Router"
            }
            _fileActionMessage.value = if (backendType != null && matchedAccount == null) {
                "Queued ${record.fileName} for $destLabel. Connect $destLabel in Dashboard -> Accounts to start."
            } else {
                "Queued ${record.fileName} for $destLabel!"
            }
            refreshPagedLists()
        }
    }

    fun removeFromQueue(record: FileRecordEntity) {
        viewModelScope.launch {
            fileRecordDao.removeFromQueue(record.id)
            syncQueueDao.deleteByAssetId(record.id)
            _fileActionMessage.value = "Removed ${record.fileName} from queue (kept on phone)."
            refreshPagedLists()
        }
    }

    fun scanNow() {
        mediaStoreObserverManager.triggerImmediateScan(forceFullScan = true)
        _fileActionMessage.value = "Scanning phone folders for new photos, videos & files..."
    }

    fun onPermissionsUpdated(granted: Boolean) {
        if (granted) {
            mediaStoreObserverManager.scheduleContentUriWatch()
            mediaStoreObserverManager.triggerImmediateScan()
            _fileActionMessage.value = "Access granted! Auto-sync is ON — scanning your phone now."
        } else {
            _fileActionMessage.value = "Allow Photos & Media access so Camera auto-sync can work."
        }
    }

    fun importPickedFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _fileActionMessage.value = "Adding ${uris.size} file(s)..."
            var added = 0
            var largeNeedsApproval = 0
            var duplicates = 0
            var failed = 0
            val importDir = File(context.filesDir, "picked_imports").apply { mkdirs() }

            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                    val ok = runCatching {
                        val (displayName, reportedSize) = queryDisplayNameAndSize(uri)
                        val mime = context.contentResolver.getType(uri) ?: guessMimeFromName(displayName)
                        val category = inferCategory(mime, displayName)
                        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_").takeLast(90)
                        val tempFile = File.createTempFile("pick_", "_$safeName", importDir)
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Cannot read selected file")

                        val actualSize = tempFile.length().takeIf { it > 0L } ?: reportedSize
                        val sha256 = Sha256Hasher.hash(tempFile)
                        if (fileRecordDao.findBySha256(sha256) != null) {
                            tempFile.delete()
                            duplicates++
                            return@runCatching
                        }

                        val finalFile = File(importDir, "${sha256.take(12)}_$safeName")
                        if (!tempFile.renameTo(finalFile)) {
                            tempFile.copyTo(finalFile, overwrite = true)
                            tempFile.delete()
                        }

                        val nowSec = System.currentTimeMillis() / 1000L
                        val needsApproval = com.cloudvault.app.data.media.MediaIndexer.isLargeFile(actualSize)
                        val rowId = fileRecordDao.insertIgnore(
                            FileRecordEntity(
                                contentUri = Uri.fromFile(finalFile).toString(),
                                localPath = finalFile.absolutePath,
                                fileName = displayName,
                                mimeType = mime,
                                category = category,
                                bucketName = "Picked",
                                relativePath = "Picked/",
                                sizeBytes = actualSize,
                                sha256 = sha256,
                                dateAddedSeconds = nowSec,
                                dateModifiedSeconds = nowSec,
                                status = if (needsApproval) FileStatus.LOCAL_ONLY else FileStatus.PENDING,
                            ),
                        )
                        if (rowId > 0L) {
                            added++
                            if (needsApproval) {
                                largeNeedsApproval++
                            } else {
                                syncQueueDao.insertIgnore(
                                    SyncQueueEntity(
                                        assetId = rowId,
                                        targetProvider = "AUTO",
                                        retryCount = 0,
                                        nextRetryAt = 0L,
                                        priority = 0,
                                    ),
                                )
                            }
                        } else {
                            finalFile.delete()
                            duplicates++
                        }
                    }
                    if (ok.isFailure) failed++
                }
            }

            if (added - largeNeedsApproval > 0) {
                uploadScheduler.enqueueUploads(ignorePause = false)
            }
            if (largeNeedsApproval > 0) {
                _showLargeFilesPrompt.value = true
            }

            _fileActionMessage.value = buildString {
                val queuedCount = added - largeNeedsApproval
                if (queuedCount > 0) append("Added $queuedCount file(s) to Gallery & upload queue!")
                if (largeNeedsApproval > 0) {
                    append("${if (isNotEmpty()) " • " else ""}$largeNeedsApproval file(s) > 1 GB awaiting your approval")
                }
                if (duplicates > 0) append("${if (isNotEmpty()) " • " else ""}$duplicates duplicate skipped")
                if (failed > 0) append("${if (isNotEmpty()) " • " else ""}$failed failed to read")
                if (isEmpty()) append("No new files added.")
            }
        }
    }

    private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file_${System.currentTimeMillis()}"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
        }
        return name to size
    }

    private fun guessMimeFromName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "dng" -> "image/x-adobe-dng"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "m4a" -> "audio/mp4"
            "pdf" -> "application/pdf"
            else -> "application/octet-stream"
        }
    }

    private fun inferCategory(mime: String, name: String): MediaCategory {
        val m = mime.lowercase()
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "dng", "raw", "heic") -> MediaCategory.IMAGE
            m.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm") -> MediaCategory.VIDEO
            m.startsWith("audio/") || ext in setOf("mp3", "m4a", "flac", "wav", "ogg", "opus") -> MediaCategory.AUDIO
            else -> MediaCategory.DOCUMENT
        }
    }

    fun closeViewer() {
        _viewerState.value = ViewerState.Closed
    }

    fun saveCroppedImage(sourceRecord: FileRecordEntity, croppedUri: Uri) {
        viewModelScope.launch {
            _fileActionMessage.value = "Saving edited copy..."
            val savedRecord = withContext(Dispatchers.IO) {
                runCatching {
                    val base = sourceRecord.fileName.substringBeforeLast('.').take(60)
                    val newName = "${base}_edit_${System.currentTimeMillis() % 100_000}.jpg"
                    val tempDir = File(context.filesDir, "edited_imports").apply { mkdirs() }
                    val tempFile = File.createTempFile("edit_", ".jpg", tempDir)
                    context.contentResolver.openInputStream(croppedUri)?.use { input ->
                        FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Cannot read cropped image")

                    val actualSize = tempFile.length()
                    val sha256 = Sha256Hasher.hash(tempFile)
                    var finalContentUri = Uri.fromFile(tempFile).toString()
                    var finalLocalPath: String? = tempFile.absolutePath

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, newName)
                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CloudVault")
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val insertedUri = runCatching {
                            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        }.getOrNull()
                        if (insertedUri != null) {
                            val copied = runCatching {
                                context.contentResolver.openOutputStream(insertedUri)?.use { out ->
                                    tempFile.inputStream().use { inp -> inp.copyTo(out) }
                                }
                                values.clear()
                                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                                context.contentResolver.update(insertedUri, values, null, null)
                            }.isSuccess
                            if (copied) {
                                finalContentUri = insertedUri.toString()
                                finalLocalPath = null
                                tempFile.delete()
                            }
                        }
                    }

                    val nowSec = System.currentTimeMillis() / 1000L
                    val record = FileRecordEntity(
                        contentUri = finalContentUri,
                        localPath = finalLocalPath,
                        fileName = newName,
                        mimeType = "image/jpeg",
                        category = MediaCategory.IMAGE,
                        bucketName = "CloudVault",
                        relativePath = "Pictures/CloudVault/",
                        sizeBytes = actualSize,
                        sha256 = sha256,
                        dateAddedSeconds = nowSec,
                        dateModifiedSeconds = nowSec,
                        status = FileStatus.PENDING,
                    )
                    val newId = fileRecordDao.insertIgnore(record)
                    if (newId > 0L) {
                        syncQueueDao.insertIgnore(
                            SyncQueueEntity(
                                assetId = newId,
                                targetProvider = "AUTO",
                                retryCount = 0,
                                nextRetryAt = 0L,
                                priority = 0,
                            ),
                        )
                        uploadScheduler.enqueueUploads(ignorePause = false)
                        record.copy(id = newId) to true
                    } else {
                        fileRecordDao.findBySha256(sha256) to false
                    }
                }.getOrNull()
            }

            val rec = savedRecord?.first
            if (rec != null) {
                val wasQueued = savedRecord.second
                _fileActionMessage.value = if (wasQueued) {
                    "Saved edited copy & added to queue: ${rec.fileName}"
                } else {
                    "Saved edited copy: ${rec.fileName}"
                }
                openMediaItem(rec)
            } else {
                _fileActionMessage.value = "Could not save cropped image."
            }
        }
    }

    fun playAudioTrack(index: Int) {
        audioPlayerController.playQueue(uiState.value.audioItems, index)
    }

    fun toggleAudioPlayPause() = audioPlayerController.togglePlayPause()
    fun seekAudio(positionMs: Long) = audioPlayerController.seekTo(positionMs)
    fun skipNextAudio() = audioPlayerController.skipNext()
    fun skipPreviousAudio() = audioPlayerController.skipPrevious()

    private fun groupByDate(items: List<FileRecordEntity>, grouping: String): List<GalleryDateGroup> {
        val zone = ZoneId.systemDefault()
        val pattern = if (grouping == "MONTH") "MMMM yyyy" else "MMM d, yyyy"
        val formatter = DateTimeFormatter.ofPattern(pattern)
        return items.groupBy { item ->
            val takenMs = item.exifTakenAt?.takeIf { it > 0L }
                ?: (item.dateAddedSeconds.takeIf { it > 0L }?.times(1000L) ?: item.createdAtMillis)
            val date = Instant.ofEpochMilli(takenMs).atZone(zone).toLocalDate()
            if (grouping == "MONTH") date.withDayOfMonth(1) else date
        }
            .entries
            .sortedByDescending { it.key }
            .map { (date, list) ->
                GalleryDateGroup(
                    dateLabel = date.format(formatter),
                    items = list,
                    itemIds = list.map { it.id },
                )
            }
    }

    companion object {
        const val PAGE_SIZE = 50
    }
}
