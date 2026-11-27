package com.cloudvault.app.ui.gallery

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.MediaCategory

sealed interface ViewerState {
    data object Closed : ViewerState
    data class Downloading(val record: FileRecordEntity, val progressFraction: Float) : ViewerState
    data class Open(val record: FileRecordEntity, val uri: Uri, val fromCloudCache: Boolean) : ViewerState
    data class Error(val record: FileRecordEntity, val message: String) : ViewerState
}

@Composable
fun MediaViewerDialog(
    state: ViewerState,
    onDismiss: () -> Unit,
) {
    if (state is ViewerState.Closed) return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }
                    val title = when (state) {
                        is ViewerState.Downloading -> state.record.fileName
                        is ViewerState.Open -> state.record.fileName
                        is ViewerState.Error -> state.record.fileName
                        ViewerState.Closed -> ""
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        if (state is ViewerState.Open) {
                            Text(
                                text = if (state.fromCloudCache) "Restored from cloud cache" else "Local device copy",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    when (state) {
                        is ViewerState.Downloading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(color = Color.White)
                                Text(
                                    text = "Fetching from cloud (${(state.progressFraction * 100).toInt()}%)...",
                                    color = Color.White,
                                )
                            }
                        }
                        is ViewerState.Error -> {
                            Text(
                                text = state.message,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(24.dp),
                            )
                        }
                        is ViewerState.Open -> {
                            when (state.record.category) {
                                MediaCategory.VIDEO -> VideoPlayerSurface(uri = state.uri)
                                MediaCategory.IMAGE -> {
                                    AsyncImage(
                                        model = state.uri,
                                        contentDescription = state.record.fileName,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "Ready: ${state.record.fileName}",
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                        ViewerState.Closed -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlayerSurface(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

