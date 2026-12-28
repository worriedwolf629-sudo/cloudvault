package com.cloudvault.app.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.MediaPlaybackResolver
import com.cloudvault.app.data.media.ResolvedMediaSource
import com.cloudvault.app.data.media.RichPreviewCacheManager
import com.cloudvault.app.domain.gallery.MediaRowFormatting
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random

enum class AudioRepeatMode { OFF, ALL, ONE }

data class AudioPlaybackState(
    val queue: List<FileRecordEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: AudioRepeatMode = AudioRepeatMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val sleepMinutes: Int? = null,
    val sleepRemainingSec: Int? = null,
    val currentArtPath: String? = null,
    val currentTitle: String? = null,
    val currentArtist: String? = null,
    val errorMessage: String? = null,
) {
    val currentTrack: FileRecordEntity?
        get() = queue.getOrNull(currentIndex)
}

@Singleton
class AudioPlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaPlaybackResolver: MediaPlaybackResolver,
    private val richPreviewCacheManager: RichPreviewCacheManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var tickerJob: Job? = null
    private var sleepJob: Job? = null
    private var queueSnapshot: List<FileRecordEntity> = emptyList()
    private var activeIndex: Int = -1
    private var loadJob: Job? = null

    private suspend fun ensureController(): MediaController {
        controller?.let { return it }
        val token = SessionToken(context, ComponentName(context, CloudVaultAudioService::class.java))
        val future = controllerFuture ?: MediaController.Builder(context, token).buildAsync().also {
            controllerFuture = it
        }
        val built = awaitListenableFuture(future)
        controller = built
        attachListener(built)
        startPositionTicker()
        return built
    }

    fun playQueue(tracks: List<FileRecordEntity>, startIndex: Int) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        queueSnapshot = tracks
        playIndexInternal(startIndex)
    }

    fun playQueueAt(index: Int) {
        if (index in queueSnapshot.indices) {
            playIndexInternal(index)
        }
    }

    fun playNext(track: FileRecordEntity) {
        if (queueSnapshot.isEmpty() || activeIndex < 0) {
            playQueue(listOf(track), 0)
            return
        }
        val mutable = queueSnapshot.toMutableList()
        val insertPos = (activeIndex + 1).coerceIn(0, mutable.size)
        mutable.add(insertPos, track)
        queueSnapshot = mutable
        _state.update { it.copy(queue = queueSnapshot, currentIndex = activeIndex) }
    }

    fun addToQueue(track: FileRecordEntity) {
        if (queueSnapshot.isEmpty() || activeIndex < 0) {
            playQueue(listOf(track), 0)
            return
        }
        queueSnapshot = queueSnapshot + track
        _state.update { it.copy(queue = queueSnapshot, currentIndex = activeIndex) }
    }

    /**
     * Resolves ONLY the requested track immediately for instant local playback (<200ms).
     * Extracts album art + ID3 tags asynchronously without delaying audio start.
     */
    private fun playIndexInternal(index: Int) {
        val track = queueSnapshot.getOrNull(index) ?: return
        activeIndex = index
        loadJob?.cancel()
        loadJob = scope.launch {
            val cachedArt = richPreviewCacheManager.peekCachedPreviewFile(track)?.absolutePath
            val cachedTags = richPreviewCacheManager.peekId3(track)
            _state.update {
                it.copy(
                    queue = queueSnapshot,
                    currentIndex = index,
                    isLoading = true,
                    positionMs = 0L,
                    durationMs = 0L,
                    currentArtPath = cachedArt,
                    currentTitle = cachedTags?.title ?: MediaRowFormatting.cleanTrackTitle(track.fileName),
                    currentArtist = cachedTags?.artist ?: track.bucketName ?: "Audio",
                    errorMessage = null,
                )
            }
            // Extract album art & ID3 metadata concurrently without delaying playback
            launch {
                val (artFile, tags) = richPreviewCacheManager.getOrExtractAudioArtAndTags(track)
                if (activeIndex == index) {
                    _state.update {
                        it.copy(
                            currentArtPath = artFile?.absolutePath ?: it.currentArtPath,
                            currentTitle = tags.title ?: it.currentTitle,
                            currentArtist = tags.artist ?: it.currentArtist,
                        )
                    }
                }
            }
            runCatching {
                val resolved = mediaPlaybackResolver.resolveForPlayback(track)
                val ready = resolved as? ResolvedMediaSource.Ready
                    ?: throw IllegalStateException((resolved as? ResolvedMediaSource.Error)?.message ?: "Audio unavailable")
                val metaBuilder = MediaMetadata.Builder()
                    .setTitle(cachedTags?.title ?: MediaRowFormatting.cleanTrackTitle(track.fileName))
                    .setArtist(cachedTags?.artist ?: track.bucketName ?: "CloudVault Audio")
                cachedArt?.let { metaBuilder.setArtworkUri(Uri.parse("file://$it")) }
                val item = MediaItem.Builder()
                    .setMediaId(track.id.toString())
                    .setUri(ready.uri)
                    .setMediaMetadata(metaBuilder.build())
                    .build()
                val ctrl = ensureController()
                ctrl.setPlaybackSpeed(_state.value.playbackSpeed)
                ctrl.setMediaItem(item, 0L)
                ctrl.prepare()
                ctrl.play()
            }.onFailure { err ->
                _state.update { it.copy(isLoading = false, errorMessage = err.message) }
            }
        }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) ctrl.pause() else ctrl.play()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeatMode() {
        val next = when (_state.value.repeatMode) {
            AudioRepeatMode.OFF -> AudioRepeatMode.ALL
            AudioRepeatMode.ALL -> AudioRepeatMode.ONE
            AudioRepeatMode.ONE -> AudioRepeatMode.OFF
        }
        _state.update { it.copy(repeatMode = next) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val safe = speed.coerceIn(0.75f, 2.0f)
        controller?.setPlaybackSpeed(safe)
        _state.update { it.copy(playbackSpeed = safe) }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        if (minutes == null || minutes <= 0) {
            _state.update { it.copy(sleepMinutes = null, sleepRemainingSec = null) }
            return
        }
        var remaining = minutes * 60
        _state.update { it.copy(sleepMinutes = minutes, sleepRemainingSec = remaining) }
        sleepJob = scope.launch {
            while (remaining > 0) {
                delay(1_000L)
                remaining--
                _state.update { it.copy(sleepRemainingSec = remaining) }
            }
            controller?.pause()
            _state.update { it.copy(sleepMinutes = null, sleepRemainingSec = null) }
        }
    }

    fun skipNext() {
        if (queueSnapshot.isEmpty()) return
        val next = when {
            _state.value.shuffleEnabled && queueSnapshot.size > 1 -> {
                var candidate = Random.nextInt(queueSnapshot.size)
                if (candidate == activeIndex) candidate = (candidate + 1) % queueSnapshot.size
                candidate
            }
            activeIndex + 1 < queueSnapshot.size -> activeIndex + 1
            _state.value.repeatMode == AudioRepeatMode.ALL -> 0
            else -> return
        }
        playIndexInternal(next)
    }

    fun skipPrevious() {
        if (queueSnapshot.isEmpty()) return
        val ctrl = controller
        if (ctrl != null && ctrl.currentPosition > 3_000L) {
            ctrl.seekTo(0L)
            return
        }
        val prev = when {
            activeIndex - 1 >= 0 -> activeIndex - 1
            _state.value.repeatMode == AudioRepeatMode.ALL -> queueSnapshot.lastIndex
            else -> 0
        }
        playIndexInternal(prev)
    }

    fun stopAndDismiss() {
        loadJob?.cancel()
        sleepJob?.cancel()
        controller?.stop()
        controller?.clearMediaItems()
        queueSnapshot = emptyList()
        activeIndex = -1
        _state.value = AudioPlaybackState()
    }

    private fun attachListener(ctrl: MediaController) {
        ctrl.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.update { it.copy(isPlaying = isPlaying, isLoading = false) }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    _state.update {
                        it.copy(
                            isLoading = playbackState == Player.STATE_BUFFERING,
                            durationMs = ctrl.duration.coerceAtLeast(0L),
                        )
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        if (_state.value.repeatMode == AudioRepeatMode.ONE) {
                            ctrl.seekTo(0L)
                            ctrl.play()
                        } else {
                            skipNext()
                        }
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    _state.update {
                        it.copy(
                            currentIndex = activeIndex,
                            durationMs = ctrl.duration.coerceAtLeast(0L),
                            positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                        )
                    }
                }
            },
        )
    }

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (true) {
                val ctrl = controller
                if (ctrl != null && ctrl.isPlaying) {
                    _state.update {
                        it.copy(
                            positionMs = ctrl.currentPosition.coerceAtLeast(0L),
                            durationMs = ctrl.duration.coerceAtLeast(0L),
                            currentIndex = activeIndex,
                        )
                    }
                }
                delay(500L)
            }
        }
    }

    private suspend fun <T> awaitListenableFuture(future: ListenableFuture<T>): T {
        return suspendCancellableCoroutine { cont ->
            future.addListener(
                {
                    try {
                        cont.resume(future.get())
                    } catch (e: Exception) {
                        cont.resumeWithException(e)
                    }
                },
                MoreExecutors.directExecutor(),
            )
        }
    }
}
