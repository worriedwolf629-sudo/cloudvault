package com.cloudvault.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.cloudvault.app.domain.gallery.MediaRowFormatting
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.playback.AudioPlayerController
import com.cloudvault.app.ui.dashboard.DashboardScreen
import com.cloudvault.app.ui.gallery.GalleryScreen
import com.cloudvault.app.ui.queue.QueueScreen
import com.cloudvault.app.ui.settings.SettingsScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class MiniPlayerViewModel @Inject constructor(
    private val audioPlayerController: AudioPlayerController,
) : ViewModel() {
    val state: StateFlow<AudioPlaybackState> = audioPlayerController.state
    fun togglePlayPause() = audioPlayerController.togglePlayPause()
    fun seekTo(posMs: Long) = audioPlayerController.seekTo(posMs)
    fun skipNext() = audioPlayerController.skipNext()
    fun skipPrevious() = audioPlayerController.skipPrevious()
    fun toggleShuffle() = audioPlayerController.toggleShuffle()
    fun cycleRepeat() = audioPlayerController.cycleRepeatMode()
    fun setSpeed(speed: Float) = audioPlayerController.setPlaybackSpeed(speed)
    fun setSleep(mins: Int?) = audioPlayerController.setSleepTimer(mins)
    fun playQueueAt(idx: Int) = audioPlayerController.playQueueAt(idx)
    fun dismiss() = audioPlayerController.stopAndDismiss()
}

@Composable
fun CloudVaultAppScaffold(
    modifier: Modifier = Modifier,
    miniPlayerViewModel: MiniPlayerViewModel = hiltViewModel(),
) {
    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.GALLERY) }
    var dashboardTab by rememberSaveable { mutableIntStateOf(0) }
    var hideBottomNavForSelection by rememberSaveable { mutableStateOf(false) }
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }
    val audioState by miniPlayerViewModel.state.collectAsStateWithLifecycle()

    if (showNowPlaying && audioState.currentTrack != null) {
        NowPlayingSheetDialog(
            state = audioState,
            onDismiss = { showNowPlaying = false },
            onTogglePlayPause = miniPlayerViewModel::togglePlayPause,
            onSeek = miniPlayerViewModel::seekTo,
            onSkipPrevious = miniPlayerViewModel::skipPrevious,
            onSkipNext = miniPlayerViewModel::skipNext,
            onToggleShuffle = miniPlayerViewModel::toggleShuffle,
            onCycleRepeat = miniPlayerViewModel::cycleRepeat,
            onSelectSpeed = miniPlayerViewModel::setSpeed,
            onSelectSleep = miniPlayerViewModel::setSleep,
            onPlayQueueAt = miniPlayerViewModel::playQueueAt,
            onStopAndClose = miniPlayerViewModel::dismiss,
        )
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        bottomBar = {
            Column {
                // Solid persistent mini-player bar with album art, tap to expand Now Playing
                audioState.currentTrack?.let { track ->
                    Surface(
                        color = Color(0xFF181A1F),
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showNowPlaying = true },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(thickness = 1.dp, color = Color(0xFF2A2E37))
                            val duration = audioState.durationMs.coerceAtLeast(1L)
                            val progress = (audioState.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF21242B)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (audioState.currentArtPath != null) {
                                        AsyncImage(
                                            model = audioState.currentArtPath,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = audioState.currentTitle ?: MediaRowFormatting.cleanTrackTitle(track.fileName),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFFF4F4F5),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = audioState.currentArtist ?: track.bucketName ?: "Tap to expand",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF9296A1),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = miniPlayerViewModel::togglePlayPause, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (audioState.isPlaying) "Pause" else "Play",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(onClick = miniPlayerViewModel::skipNext, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color(0xFFF4F4F5))
                                }
                                IconButton(onClick = miniPlayerViewModel::dismiss, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close player", tint = Color(0xFF9296A1))
                                }
                            }
                        }
                    }
                }
                if (!hideBottomNavForSelection || currentDestination != AppDestination.GALLERY) {
                    HorizontalDivider(thickness = 1.dp, color = Color(0xFF2A2E37))
                    NavigationBar(
                        containerColor = Color(0xFF14161A),
                        tonalElevation = 0.dp,
                    ) {
                        AppDestination.entries.forEach { destination ->
                            val selected = destination == currentDestination
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentDestination = destination },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                                        contentDescription = destination.label,
                                    )
                                },
                                label = { Text(destination.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Color(0xFFFFFFFF),
                                    selectedTextColor = Color(0xFFFFFFFF),
                                    indicatorColor = Color(0xFF272A32),
                                    unselectedIconColor = Color(0xFF9296A1),
                                    unselectedTextColor = Color(0xFF9296A1),
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        when (currentDestination) {
            AppDestination.GALLERY -> GalleryScreen(
                modifier = Modifier.padding(innerPadding),
                onNavigateToSettings = { currentDestination = AppDestination.SETTINGS },
                onSelectionModeChange = { hideBottomNavForSelection = it },
            )
            AppDestination.DASHBOARD -> Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
            ) {
                PrimaryTabRow(
                    selectedTabIndex = dashboardTab,
                    containerColor = Color(0xFF0E0F12),
                ) {
                    Tab(
                        selected = dashboardTab == 0,
                        onClick = { dashboardTab = 0 },
                        text = { Text("Overview") },
                    )
                    Tab(
                        selected = dashboardTab == 1,
                        onClick = { dashboardTab = 1 },
                        text = { Text("Uploads") },
                    )
                }
                if (dashboardTab == 0) {
                    DashboardScreen(modifier = Modifier.weight(1f))
                } else {
                    QueueScreen(modifier = Modifier.weight(1f))
                }
            }
            AppDestination.SETTINGS -> SettingsScreen(modifier = Modifier.padding(innerPadding))
        }
    }
}
