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

    fun playQueue(tracks: List<FileRecordEntity>, startIndex: Int) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        scope.launch {
            _state.update {
                it.copy(
                    queue = tracks,
                    currentIndex = startIndex,
                    isLoading = true,
                    errorMessage = null,
                )
            }
            runCatching {
                val mediaItems = mutableListOf<MediaItem>()
                for (track in tracks) {
                    val resolved = mediaPlaybackResolver.resolveForPlayback(track)
                    if (resolved is ResolvedMediaSource.Ready) {
                        mediaItems += MediaItem.Builder()
                            .setMediaId(track.id.toString())
                            .setUri(resolved.uri)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(track.fileName)
                                    .setArtist(track.bucketName ?: "CloudVault Audio")
                                    .build(),
                            )
                            .build()
                    }
                }
                if (mediaItems.isEmpty()) {
                    throw IllegalStateException("No playable audio tracks available")
                }
                val ctrl = ensureController()
                val safeIndex = startIndex.coerceIn(0, mediaItems.lastIndex)
                ctrl.setMediaItems(mediaItems, safeIndex, 0L)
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
        controller?.seekToNextMediaItem()
    }

    fun skipPrevious() {
        controller?.seekToPreviousMediaItem()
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
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val idx = ctrl.currentMediaItemIndex
                    _state.update {
                        it.copy(
                            currentIndex = idx,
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
                            currentIndex = ctrl.currentMediaItemIndex,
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

