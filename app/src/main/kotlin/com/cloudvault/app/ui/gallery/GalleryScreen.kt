package com.cloudvault.app.ui.gallery

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.util.PermissionHelper

@Composable
fun GalleryScreen(
    modifier: Modifier = Modifier,
    viewModel: GalleryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val viewerState by viewModel.viewerState.collectAsStateWithLifecycle()
    val fileMessage by viewModel.fileActionMessage.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var hasMediaPerm by remember { mutableStateOf(PermissionHelper.hasMediaPermissions(context)) }

    val pickFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importPickedFiles(uris)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val granted = PermissionHelper.hasMediaPermissions(context)
        hasMediaPerm = granted
        viewModel.onPermissionsUpdated(granted)
    }

    MediaViewerDialog(
        state = viewerState,
        onDismiss = viewModel::closeViewer,
    )

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "CLOUDVAULT",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Gallery",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF8F6EF),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = {
                    if (!PermissionHelper.hasMediaPermissions(context)) {
                        permissionLauncher.launch(PermissionHelper.allRuntimePermissions().toTypedArray())
                    } else {
                        hasMediaPerm = true
                        viewModel.scanNow()
                    }
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("  Scan")
                }
                Button(onClick = { pickFilesLauncher.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("  Pick File")
                }
            }
        }

        if (!hasMediaPerm) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Allow Photos & Videos access to turn on Camera auto-sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Button(onClick = {
                        permissionLauncher.launch(PermissionHelper.allRuntimePermissions().toTypedArray())
                    }) {
                        Text("Allow")
                    }
                }
            }
        }

        PrimaryTabRow(
            selectedTabIndex = selectedTab,
            containerColor = Color(0x88141712),
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Photos & Video") },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Music (${state.audioItems.size})") },
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Docs & Files (${state.allFiles.size})") },
            )
        }

        fileMessage?.let { msg ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::clearFileMessage) {
                        Text("OK")
                    }
                }
            }
        }

        when (selectedTab) {
            0 -> PhotoVideoGrid(
                groups = state.visualGroups,
                grouping = state.timelineGrouping,
                onGroupingChange = viewModel::setTimelineGrouping,
                viewModel = viewModel,
                modifier = Modifier.weight(1f),
            )
            1 -> AudioLibraryTab(
                tracks = state.audioItems,
                playback = state.audioPlayback,
                onPlayTrack = viewModel::playAudioTrack,
                onTogglePlayPause = viewModel::toggleAudioPlayPause,
                onSeek = viewModel::seekAudio,
                onSkipNext = viewModel::skipNextAudio,
                onSkipPrevious = viewModel::skipPreviousAudio,
                modifier = Modifier.weight(1f),
            )
            2 -> DocumentsAndFilesTab(
                documents = state.documentItems,
                allFiles = state.allFiles,
                sourceBadgeFor = viewModel::sourceBadgeFor,
                onOpenRecord = viewModel::openAnyRecord,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PhotoVideoGrid(
    groups: List<GalleryDateGroup>,
    grouping: String,
    onGroupingChange: (String) -> Unit,
    viewModel: GalleryViewModel,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = grouping == "DAY",
                onClick = { onGroupingChange("DAY") },
                label = { Text("By Day") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color(0xB8141812),
                    labelColor = Color(0xFFF8F6EF),
                ),
            )
            FilterChip(
                selected = grouping == "MONTH",
                onClick = { onGroupingChange("MONTH") },
                label = { Text("By Month") },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color(0xB8141812),
                    labelColor = Color(0xFFF8F6EF),
                ),
            )
        }

        if (groups.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Text(
                        text = "No photos or videos indexed yet. Grant media access or tap Scan above.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            return@Column
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 110.dp),
            modifier = Modifier.weight(1f).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            groups.forEach { group ->
                item(
                    key = "hdr_${group.dateLabel}",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Text(
                        text = group.dateLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                }
                items(group.items, key = { it.id }) { item ->
                    LaunchedEffect(item.id) {
                        viewModel.prefetchThumbnail(item)
                    }
                    val thumbModel: Any = viewModel.cachedThumbnailFor(item) ?: item.contentUri
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { viewModel.openMediaItem(item) },
                    ) {
                        AsyncImage(
                            model = thumbModel,
                            contentDescription = item.fileName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (item.category == MediaCategory.VIDEO) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircle,
                                contentDescription = "Video",
                                tint = Color.White,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(32.dp),
                            )
                        }
                        if (!item.encryptionMetadata.isNullOrBlank()) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Encrypted",
                                tint = Color(0xFFFFD84D),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .size(15.dp),
                            )
                        }
                        if (item.status == FileStatus.UPLOADED) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.62f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = viewModel.sourceBadgeFor(item),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = "Backed up",
                                tint = Color(0xFF2CE3F5),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp)
                                    .size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentsAndFilesTab(
    documents: List<FileRecordEntity>,
    allFiles: List<FileRecordEntity>,
    sourceBadgeFor: (FileRecordEntity) -> String,
    onOpenRecord: (FileRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showAllFiles by rememberSaveable { mutableStateOf(false) }
    val displayed = if (showAllFiles) allFiles else documents

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = !showAllFiles,
                onClick = { showAllFiles = false },
                label = { Text("Documents (${documents.size})") },
            )
            FilterChip(
                selected = showAllFiles,
                onClick = { showAllFiles = true },
                label = { Text("All Files (${allFiles.size})") },
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (displayed.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    ) {
                        Text(
                            text = if (showAllFiles) {
                                "No files indexed yet. Tap Scan above after granting media access."
                            } else {
                                "No documents detected yet (PDFs, Word/Excel, ZIPs, WhatsApp Documents)."
                            },
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            } else {
                items(displayed, key = { it.id }) { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenRecord(item) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when (item.category) {
                                            MediaCategory.DOCUMENT -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = when (item.category) {
                                        MediaCategory.IMAGE -> Icons.Rounded.Image
                                        MediaCategory.VIDEO -> Icons.Rounded.VideoFile
                                        MediaCategory.AUDIO -> Icons.Rounded.AudioFile
                                        MediaCategory.DOCUMENT -> Icons.Rounded.Description
                                    },
                                    contentDescription = item.category.name,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val folder = item.bucketName ?: item.relativePath ?: "Device"
                                val badge = sourceBadgeFor(item)
                                Text(
                                    text = "${Formatter.formatFileSize(context, item.sizeBytes)} • $badge • $folder",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!item.encryptionMetadata.isNullOrBlank()) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "Encrypted",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            if (item.status == FileStatus.UPLOADED) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudDone,
                                    contentDescription = "Backed up",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioLibraryTab(
    tracks: List<FileRecordEntity>,
    playback: AudioPlaybackState,
    onPlayTrack: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (tracks.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Text(
                            text = "No music or voice notes detected yet.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            } else {
                itemsIndexed(tracks, key = { _, item -> item.id }) { index, track ->
                    val isCurrent = playback.currentTrack?.id == track.id
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayTrack(index) },
                        colors = if (isCurrent) {
                            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        } else {
                            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${Formatter.formatFileSize(context, track.sizeBytes)} • ${track.bucketName ?: "Music"}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (track.status == FileStatus.UPLOADED) {
                                Icon(Icons.Rounded.CloudDone, contentDescription = "Backed up", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        playback.currentTrack?.let { current ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = current.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val duration = playback.durationMs.coerceAtLeast(1L)
                    Slider(
                        value = playback.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                        onValueChange = { onSeek(it.toLong()) },
                        valueRange = 0f..duration.toFloat(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(formatTime(playback.positionMs), style = MaterialTheme.typography.labelSmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onSkipPrevious) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                            }
                            IconButton(onClick = onTogglePlayPause) {
                                Icon(
                                    imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playback.isPlaying) "Pause" else "Play",
                                )
                            }
                            IconButton(onClick = onSkipNext) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
                            }
                        }
                        Text(formatTime(playback.durationMs), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
