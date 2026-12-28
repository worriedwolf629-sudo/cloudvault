package com.cloudvault.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.cloudvault.app.domain.gallery.MediaRowFormatting
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.playback.AudioRepeatMode

private val SpeedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val SleepOptions = listOf(null to "Off", 15 to "15m", 30 to "30m", 60 to "60m")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingSheetDialog(
    state: AudioPlaybackState,
    onDismiss: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectSleep: (Int?) -> Unit,
    onPlayQueueAt: (Int) -> Unit,
    onStopAndClose: () -> Unit,
) {
    val track = state.currentTrack ?: return
    val duration = state.durationMs.coerceAtLeast(1L)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color(0xFF131711),
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Minimize", tint = Color(0xFFF8F6EF))
                        }
                        Text("Now Playing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color(0xFFF8F6EF))
                        IconButton(onClick = { onStopAndClose(); onDismiss() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Stop playback", tint = Color(0xCCF5F3EC))
                        }
                    }
                }

                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF1D241B)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.currentArtPath != null) {
                            AsyncImage(
                                model = state.currentArtPath,
                                contentDescription = state.currentTitle ?: track.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AudioFile,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(88.dp),
                            )
                        }
                    }
                }

                item {
                    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.currentTitle ?: MediaRowFormatting.cleanTrackTitle(track.fileName),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF8F6EF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = state.currentArtist ?: track.bucketName ?: "Audio",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFBDC3B5),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Slider(
                            value = state.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                            onValueChange = { onSeek(it.toLong()) },
                            valueRange = 0f..duration.toFloat(),
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(MediaRowFormatting.formatDurationMs(state.positionMs), style = MaterialTheme.typography.labelSmall, color = Color(0xFFBDC3B5))
                            Text(MediaRowFormatting.formatDurationMs(state.durationMs), style = MaterialTheme.typography.labelSmall, color = Color(0xFFBDC3B5))
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onToggleShuffle) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (state.shuffleEnabled) MaterialTheme.colorScheme.primary else Color(0xFFBDC3B5),
                            )
                        }
                        IconButton(onClick = onSkipPrevious, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color(0xFFF8F6EF), modifier = Modifier.size(34.dp))
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable(onClick = onTogglePlayPause),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        IconButton(onClick = onSkipNext, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color(0xFFF8F6EF), modifier = Modifier.size(34.dp))
                        }
                        IconButton(onClick = onCycleRepeat) {
                            Icon(
                                imageVector = if (state.repeatMode == AudioRepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = "Repeat",
                                tint = if (state.repeatMode != AudioRepeatMode.OFF) MaterialTheme.colorScheme.primary else Color(0xFFBDC3B5),
                            )
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Speed", style = MaterialTheme.typography.labelLarge, color = Color(0xFFBDC3B5))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SpeedOptions.forEach { spd ->
                                FilterChip(
                                    selected = kotlin.math.abs(state.playbackSpeed - spd) < 0.01f,
                                    onClick = { onSelectSpeed(spd) },
                                    label = { Text("${if (spd == 1.0f) "1" else if (spd == 2.0f) "2" else spd}x") },
                                )
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Timer, contentDescription = null, tint = Color(0xFFBDC3B5), modifier = Modifier.size(16.dp))
                            Text(
                                text = state.sleepRemainingSec?.let {
                                    "Sleep Timer (${MediaRowFormatting.formatDurationMs(it * 1000L)} left)"
                                } ?: "Sleep Timer",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFBDC3B5),
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SleepOptions.forEach { (mins, label) ->
                                FilterChip(
                                    selected = state.sleepMinutes == mins,
                                    onClick = { onSelectSleep(mins) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }

                item {
                    HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                    Spacer(Modifier.height(4.dp))
                    Text("Up Next (${state.queue.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color(0xFFF8F6EF))
                }

                itemsIndexed(state.queue.take(50), key = { idx, it -> "${idx}_${it.id}" }) { idx, item ->
                    val active = idx == state.currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (active) Color(0xFF1E261B) else Color.Transparent)
                            .clickable { onPlayQueueAt(idx) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AudioFile,
                            contentDescription = null,
                            tint = if (active) MaterialTheme.colorScheme.primary else Color(0xFFBDC3B5),
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = MediaRowFormatting.cleanTrackTitle(item.fileName),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) MaterialTheme.colorScheme.primary else Color(0xFFF8F6EF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = MediaRowFormatting.formatDurationMs(item.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFBDC3B5),
                        )
                    }
                }
            }
        }
    }
}
