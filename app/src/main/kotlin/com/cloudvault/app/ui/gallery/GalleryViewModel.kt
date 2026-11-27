package com.cloudvault.app.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.MediaPlaybackResolver
import com.cloudvault.app.data.media.ResolvedMediaSource
import com.cloudvault.app.data.media.ThumbnailCacheManager
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.playback.AudioPlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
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
    val audioPlayback: AudioPlaybackState = AudioPlaybackState(),
)

@HiltViewModel
class GalleryViewModel @Inject constructor(
    fileRecordDao: FileRecordDao,
    private val thumbnailCacheManager: ThumbnailCacheManager,
    private val mediaPlaybackResolver: MediaPlaybackResolver,
    private val audioPlayerController: AudioPlayerController,
) : ViewModel() {

    private val _viewerState = MutableStateFlow<ViewerState>(ViewerState.Closed)
    val viewerState: StateFlow<ViewerState> = _viewerState.asStateFlow()

    val uiState: StateFlow<GalleryUiState> = combine(
        fileRecordDao.observeByCategories(
            listOf(MediaCategory.IMAGE, MediaCategory.VIDEO, MediaCategory.AUDIO),
        ),
        audioPlayerController.state,
    ) { items, playback ->
        val visuals = items.filter { it.category == MediaCategory.IMAGE || it.category == MediaCategory.VIDEO }
        val audio = items.filter { it.category == MediaCategory.AUDIO }
        GalleryUiState(
            visualGroups = groupByDate(visuals),
            audioItems = audio,
            audioPlayback = playback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GalleryUiState(),
    )

    fun cachedThumbnailFor(record: FileRecordEntity): File? {
        return thumbnailCacheManager.getCachedThumbnailFile(record)
    }

    fun prefetchThumbnail(record: FileRecordEntity) {
        if (thumbnailCacheManager.getCachedThumbnailFile(record) != null) return
        viewModelScope.launch {
            thumbnailCacheManager.ensureThumbnail(record)
        }
    }

    fun openMediaItem(record: FileRecordEntity) {
        viewModelScope.launch {
            _viewerState.value = ViewerState.Downloading(record, 0f)
            val resolved = mediaPlaybackResolver.resolveForPlayback(record) { done, total ->
                val fraction = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                _viewerState.value = ViewerState.Downloading(record, fraction)
            }
            _viewerState.value = when (resolved) {
                is ResolvedMediaSource.Ready -> ViewerState.Open(record, resolved.uri, resolved.isFromCloudCache)
                is ResolvedMediaSource.Error -> ViewerState.Error(record, resolved.message)
            }
        }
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

    private fun groupByDate(items: List<FileRecordEntity>): List<GalleryDateGroup> {
        val zone = ZoneId.systemDefault()
        val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy")
        return items.groupBy { item ->
            val epochSec = item.dateAddedSeconds.takeIf { it > 0L } ?: (item.createdAtMillis / 1000L)
            Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate()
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
