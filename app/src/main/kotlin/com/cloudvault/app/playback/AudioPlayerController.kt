package com.cloudvault.app.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.MediaPlaybackResolver
import com.cloudvault.app.data.media.ResolvedMediaSource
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

data class AudioPlaybackState(
    val queue: List<FileRecordEntity> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val errorMessage: String? = null,
) {
    val currentTrack: FileRecordEntity?
        get() = queue.getOrNull(currentIndex)
}

@Singleton
class AudioPlayerController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaPlaybackResolver: MediaPlaybackResolver,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var tickerJob: Job? = null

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

    private var queueSnapshot: List<FileRecordEntity> = emptyList()
    private var activeIndex: Int = -1
    private var loadJob: Job? = null

    fun playQueue(tracks: List<FileRecordEntity>, startIndex: Int) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        queueSnapshot = tracks
        playIndexInternal(startIndex)
    }

    /**
     * Resolves ONLY the requested track immediately instead of scanning/downloading the entire
     * audio library before playback starts. Local files begin playing in <200ms.
     */
    private fun playIndexInternal(index: Int) {
        val track = queueSnapshot.getOrNull(index) ?: return
        activeIndex = index
        loadJob?.cancel()
        loadJob = scope.launch {
            _state.update {
                it.copy(
                    queue = queueSnapshot,
                    currentIndex = index,
                    isLoading = true,
                    positionMs = 0L,
                    durationMs = 0L,
                    errorMessage = null,
                )
            }
            runCatching {
                val resolved = mediaPlaybackResolver.resolveForPlayback(track)
                val ready = resolved as? ResolvedMediaSource.Ready
                    ?: throw IllegalStateException((resolved as? ResolvedMediaSource.Error)?.message ?: "Audio unavailable")
                val item = MediaItem.Builder()
                    .setMediaId(track.id.toString())
                    .setUri(ready.uri)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(track.fileName)
                            .setArtist(track.bucketName ?: "CloudVault Audio")
                            .build(),
                    )
                    .build()
                val ctrl = ensureController()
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

    fun skipNext() {
        if (queueSnapshot.isEmpty()) return
        val next = (activeIndex + 1).takeIf { it < queueSnapshot.size } ?: return
        playIndexInternal(next)
    }

    fun skipPrevious() {
        if (queueSnapshot.isEmpty()) return
        val ctrl = controller
        if (ctrl != null && ctrl.currentPosition > 3_000L) {
            ctrl.seekTo(0L)
            return
        }
        val prev = (activeIndex - 1).takeIf { it >= 0 } ?: 0
        playIndexInternal(prev)
    }

    fun stopAndDismiss() {
        loadJob?.cancel()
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
                    if (playbackState == Player.STATE_ENDED && activeIndex + 1 < queueSnapshot.size) {
                        playIndexInternal(activeIndex + 1)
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

