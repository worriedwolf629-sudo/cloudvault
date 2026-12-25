package com.cloudvault.app.ui.gallery

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.MediaPlaybackResolver
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.media.ResolvedMediaSource
import com.cloudvault.app.data.media.ThumbnailCacheManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.RangeStreamCapable
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.playback.AudioPlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class GalleryDateGroup(
    val dateLabel: String,
    val items: List<FileRecordEntity>,
)

data class GalleryUiState(
    val visualGroups: List<GalleryDateGroup> = emptyList(),
    val audioItems: List<FileRecordEntity> = emptyList(),
    val documentItems: List<FileRecordEntity> = emptyList(),
    val allFiles: List<FileRecordEntity> = emptyList(),
    val accountsById: Map<Long, BackendAccountEntity> = emptyMap(),
    val timelineGrouping: String = "DAY",
    val audioPlayback: AudioPlaybackState = AudioPlaybackState(),
)

@HiltViewModel
class GalleryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    fileRecordDao: FileRecordDao,
    backendAccountDao: BackendAccountDao,
    private val backendRegistry: BackendRegistry,
    private val thumbnailCacheManager: ThumbnailCacheManager,
    private val mediaPlaybackResolver: MediaPlaybackResolver,
    private val audioPlayerController: AudioPlayerController,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val appPreferences: AppPreferences,
) : ViewModel() {

    private val _viewerState = MutableStateFlow<ViewerState>(ViewerState.Closed)
    val viewerState: StateFlow<ViewerState> = _viewerState.asStateFlow()

    private val _fileActionMessage = MutableStateFlow<String?>(null)
    val fileActionMessage: StateFlow<String?> = _fileActionMessage.asStateFlow()

    val uiState: StateFlow<GalleryUiState> = combine(
        fileRecordDao.observeByCategories(
            listOf(
                MediaCategory.IMAGE,
                MediaCategory.VIDEO,
                MediaCategory.AUDIO,
                MediaCategory.DOCUMENT,
            ),
        ),
        backendAccountDao.observeAll(),
        appPreferences.settings,
        audioPlayerController.state,
    ) { items, accounts, settings, playback ->
        val visuals = items.filter { it.category == MediaCategory.IMAGE || it.category == MediaCategory.VIDEO }
        val audio = items.filter { it.category == MediaCategory.AUDIO }
        val docs = items.filter { it.category == MediaCategory.DOCUMENT }
        GalleryUiState(
            visualGroups = groupByDate(visuals, settings.timelineGrouping),
            audioItems = audio,
            documentItems = docs,
            allFiles = items,
            accountsById = accounts.associateBy { it.id },
            timelineGrouping = settings.timelineGrouping,
            audioPlayback = playback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState(),
    )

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

    fun scanNow() {
        mediaStoreObserverManager.triggerImmediateScan()
    }

    fun closeViewer() {
        _viewerState.value = ViewerState.Closed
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
                )
            }
    }
}
