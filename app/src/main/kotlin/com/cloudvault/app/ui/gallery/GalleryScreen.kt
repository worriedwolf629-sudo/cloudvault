package com.cloudvault.app.ui.gallery

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.playback.AudioPlaybackState
import com.cloudvault.app.util.PermissionHelper

private enum class FileFilter(val label: String) {
    ALL("All Files"),
    DOCS("Docs"),
    PDF("PDF"),
    PPT("PPT"),
    VIDEO("Video"),
    AUDIO("Music"),
    OTHER("Other"),
}

@Composable
fun GalleryScreen(
    modifier: Modifier = Modifier,
    viewModel: GalleryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val audioPlayback by viewModel.audioPlayback.collectAsStateWithLifecycle()
    val viewerState by viewModel.viewerState.collectAsStateWithLifecycle()
    val fileMessage by viewModel.fileActionMessage.collectAsStateWithLifecycle()
    val pendingDeleteConsent by viewModel.pendingDeleteConsent.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var hasMediaPerm by remember { mutableStateOf(PermissionHelper.hasMediaPermissions(context)) }
    var hasAllFiles by remember { mutableStateOf(PermissionHelper.hasAllFilesAccess()) }
    var uploadTargetRecord by remember { mutableStateOf<FileRecordEntity?>(null) }
    var deleteConfirmRecord by remember { mutableStateOf<FileRecordEntity?>(null) }
    var activeDeleteConsent by remember { mutableStateOf<PendingSingleDelete?>(null) }

    val singleDeleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pending = activeDeleteConsent
        activeDeleteConsent = null
        if (pending != null) {
            viewModel.onSingleDeleteConsentResult(
                record = pending.record,
                keepCloudRecord = pending.keepCloudRecord,
                approved = result.resultCode == Activity.RESULT_OK,
            )
        }
    }

    LaunchedEffect(pendingDeleteConsent) {
        val pending = pendingDeleteConsent ?: return@LaunchedEffect
        activeDeleteConsent = pending
        singleDeleteLauncher.launch(
            IntentSenderRequest.Builder(pending.pendingIntent.intentSender).build(),
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nowMedia = PermissionHelper.hasMediaPermissions(context)
                val nowAllFiles = PermissionHelper.hasAllFilesAccess()
                val newlyGrantedAll = !hasAllFiles && nowAllFiles
                hasMediaPerm = nowMedia
                hasAllFiles = nowAllFiles
                if (newlyGrantedAll) {
                    viewModel.scanNow()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
        visualItems = state.visualItems,
        onSelectRecord = viewModel::openMediaItem,
        onDismiss = viewModel::closeViewer,
        onChooseDestination = { record -> uploadTargetRecord = record },
        onDeleteRecord = { record -> deleteConfirmRecord = record },
        onCroppedImageSaved = viewModel::saveCroppedImage,
    )

    deleteConfirmRecord?.let { target ->
        val isBackedUp = target.status == FileStatus.UPLOADED && !target.remoteId.isNullOrBlank()
        AlertDialog(
            onDismissRequest = { deleteConfirmRecord = null },
            title = {
                Text(
                    when {
                        isBackedUp && target.localDeleted -> "Delete from Cloud?"
                        isBackedUp -> "Choose Delete Option"
                        else -> "Delete from Phone?"
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = when {
                            isBackedUp && target.localDeleted -> "\"${target.fileName}\" is stored only in your cloud backup. Delete it permanently from the cloud?"
                            isBackedUp -> "Where should \"${target.fileName}\" be deleted from?"
                            else -> "\"${target.fileName}\" is NOT backed up yet. Deleting it removes it permanently from your phone."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (isBackedUp && !target.localDeleted) {
                        Button(
                            onClick = {
                                viewModel.requestDeleteFromPhoneOnly(target)
                                deleteConfirmRecord = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Delete from Phone Only (Keep in Cloud)")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.requestDeleteFromBothCloudAndPhone(target)
                                deleteConfirmRecord = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Delete from Both (Cloud + Phone)",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else if (isBackedUp) {
                        Button(
                            onClick = {
                                viewModel.requestDeleteFromBothCloudAndPhone(target)
                                deleteConfirmRecord = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Delete from Cloud")
                        }
                    } else {
                        Button(
                            onClick = {
                                viewModel.requestDeleteFromPhoneOnly(target)
                                deleteConfirmRecord = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Delete from Phone")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { deleteConfirmRecord = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    uploadTargetRecord?.let { target ->
        UploadDestinationDialog(
            record = target,
            onDismiss = { uploadTargetRecord = null },
            onSelectDestination = { backendType ->
                viewModel.queueFileForDestination(target, backendType)
                uploadTargetRecord = null
            },
            onRemoveFromQueue = {
                viewModel.removeFromQueue(target)
                uploadTargetRecord = null
            },
        )
    }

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
                        text = "Allow Photos, Videos & Music access to browse your phone media here.",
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
        } else if (!hasAllFiles) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Allow All Files Access to see PDFs, PPTs, Word, Excel, ZIPs & Downloads here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Button(onClick = {
                        runCatching {
                            context.startActivity(PermissionHelper.allFilesAccessIntent(context))
                        }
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
                playback = audioPlayback,
                onPlayTrack = viewModel::playAudioTrack,
                onUploadTrack = { track -> uploadTargetRecord = track },
                onDeleteTrack = { track -> deleteConfirmRecord = track },
                onTogglePlayPause = viewModel::toggleAudioPlayPause,
                onSeek = viewModel::seekAudio,
                onSkipNext = viewModel::skipNextAudio,
                onSkipPrevious = viewModel::skipPreviousAudio,
                modifier = Modifier.weight(1f),
            )
            2 -> DocumentsAndFilesTab(
                allFiles = state.allFiles,
                sourceBadgeFor = viewModel::sourceBadgeFor,
                onOpenRecord = viewModel::openAnyRecord,
                onUploadRecord = { record -> uploadTargetRecord = record },
                onDeleteRecord = { record -> deleteConfirmRecord = record },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UploadDestinationDialog(
    record: FileRecordEntity,
    onDismiss: () -> Unit,
    onSelectDestination: (BackendType?) -> Unit,
    onRemoveFromQueue: () -> Unit,
) {
    val isQueued = record.status == FileStatus.PENDING || record.status == FileStatus.FAILED
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Where should we upload this?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = record.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "All uploads are encrypted on your phone before leaving it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = { onSelectDestination(BackendType.TELEGRAM) }) {
                        Text("Telegram (Encrypted)")
                    }
                    Button(onClick = { onSelectDestination(BackendType.GOOGLE_DRIVE) }) {
                        Text("Google Drive")
                    }
                    OutlinedButton(onClick = { onSelectDestination(null) }) {
                        Text("Auto Router")
                    }
                    if (isQueued) {
                        OutlinedButton(onClick = onRemoveFromQueue) {
                            Text("Remove from Queue")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun PhotoVideoGrid(
    groups: List<GalleryDateGroup>,
    grouping: String,
    onGroupingChange: (String) -> Unit,
    viewModel: GalleryViewModel,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    val (flatLabels, monthAnchors) = remember(groups) {
        val labels = ArrayList<String>(groups.sumOf { it.items.size + 1 })
        val anchors = ArrayList<Pair<String, Int>>(groups.size)
        groups.forEach { group ->
            anchors += group.dateLabel to labels.size
            labels += group.dateLabel // header item
            repeat(group.items.size) { labels += group.dateLabel }
        }
        labels to anchors
    }
    val totalGridItems = flatLabels.size
    val maxIndex = (totalGridItems - 1).coerceAtLeast(1)

    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showFastScroller by remember { mutableStateOf(false) }

    LaunchedEffect(gridState.isScrollInProgress, isDraggingBar) {
        if (gridState.isScrollInProgress || isDraggingBar) {
            showFastScroller = true
        } else if (showFastScroller) {
            delay(1_500L)
            showFastScroller = false
        }
    }

    val scrollFraction by remember(maxIndex) {
        derivedStateOf {
            if (totalGridItems <= 1) {
                0f
            } else {
                (gridState.firstVisibleItemIndex.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
            }
        }
    }
    val activeFraction = if (isDraggingBar) dragFraction else scrollFraction
    val activeLabel = remember(flatLabels, activeFraction, isDraggingBar, gridState.firstVisibleItemIndex) {
        if (flatLabels.isEmpty()) {
            ""
        } else if (isDraggingBar) {
            val idx = (activeFraction * (flatLabels.size - 1)).toInt().coerceIn(0, flatLabels.lastIndex)
            flatLabels[idx]
        } else {
            flatLabels[gridState.firstVisibleItemIndex.coerceIn(0, flatLabels.lastIndex)]
        }
    }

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

        if (grouping == "MONTH" && monthAnchors.size > 1) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(monthAnchors, key = { it.first }) { (label, targetIndex) ->
                    val isCurrent = activeLabel == label
                    FilterChip(
                        selected = isCurrent,
                        onClick = {
                            coroutineScope.launch {
                                gridState.scrollToItem(targetIndex)
                            }
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color(0xB8141812),
                            labelColor = Color(0xFFF8F6EF),
                        ),
                    )
                }
            }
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

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 110.dp),
                modifier = Modifier.fillMaxSize(),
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
                    val context = LocalContext.current
                    val thumbModel: Any = item.thumbnailPath ?: item.contentUri
                    val imageRequest = remember(item.id, thumbModel, item.sha256) {
                        ImageRequest.Builder(context)
                            .data(thumbModel)
                            .size(320)
                            .memoryCacheKey("thumb_${item.sha256}")
                            .diskCacheKey("thumb_${item.sha256}")
                            .crossfade(false)
                            .build()
                    }
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { viewModel.openMediaItem(item) },
                    ) {
                        AsyncImage(
                            model = imageRequest,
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
                        when (item.status) {
                            FileStatus.UPLOADED -> {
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
                            FileStatus.PENDING, FileStatus.UPLOADING, FileStatus.FAILED -> {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xCC5C4200))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = if (item.status == FileStatus.FAILED) "Retry" else "Queued",
                                        color = Color(0xFFFFE58A),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            FileStatus.LOCAL_ONLY -> Unit
                        }
                    }
                }
            }
        }

            // Right-side fast-scrollbar thumb — only appears while scrolling/dragging, then fades away
            if (totalGridItems > 20) {
                val thumbHeightDp = 48.dp
                val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
                val usableTrackPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                val thumbOffsetY = (activeFraction * usableTrackPx).roundToInt()

                androidx.compose.animation.AnimatedVisibility(
                    visible = showFastScroller,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(34.dp)
                            .padding(vertical = 8.dp)
                            .onSizeChanged { trackHeightPx = it.height.toFloat() }
                            .pointerInput(totalGridItems, usableTrackPx) {
                                detectTapGestures { offset ->
                                    val f = ((offset.y - thumbHeightPx / 2f) / usableTrackPx).coerceIn(0f, 1f)
                                    dragFraction = f
                                    val target = (f * (totalGridItems - 1)).toInt().coerceIn(0, totalGridItems - 1)
                                    coroutineScope.launch { gridState.scrollToItem(target) }
                                }
                            }
                            .pointerInput(totalGridItems, usableTrackPx) {
                                detectVerticalDragGestures(
                                    onDragStart = { offset ->
                                        isDraggingBar = true
                                        val f = ((offset.y - thumbHeightPx / 2f) / usableTrackPx).coerceIn(0f, 1f)
                                        dragFraction = f
                                        val target = (f * (totalGridItems - 1)).toInt().coerceIn(0, totalGridItems - 1)
                                        coroutineScope.launch { gridState.scrollToItem(target) }
                                    },
                                    onDragEnd = { isDraggingBar = false },
                                    onDragCancel = { isDraggingBar = false },
                                    onVerticalDrag = { change, _ ->
                                        change.consume()
                                        val f = ((change.position.y - thumbHeightPx / 2f) / usableTrackPx).coerceIn(0f, 1f)
                                        dragFraction = f
                                        val target = (f * (totalGridItems - 1)).toInt().coerceIn(0, totalGridItems - 1)
                                        coroutineScope.launch { gridState.scrollToItem(target) }
                                    },
                                )
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 10.dp)
                                .fillMaxHeight()
                                .width(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.22f)),
                        )
                        Surface(
                            color = if (isDraggingBar) MaterialTheme.colorScheme.primary else Color(0xE6DCE5D4),
                            shape = RoundedCornerShape(18.dp),
                            shadowElevation = 6.dp,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset { IntOffset(x = 0, y = thumbOffsetY) }
                                .size(width = 24.dp, height = thumbHeightDp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.UnfoldMore,
                                    contentDescription = "Fast scroll",
                                    tint = Color(0xFF141812),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                // Floating Month / Date bubble while dragging
                if (isDraggingBar && activeLabel.isNotBlank()) {
                    Surface(
                        color = Color(0xF01B2118),
                        shape = RoundedCornerShape(14.dp),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 42.dp, top = 8.dp)
                            .offset { IntOffset(x = 0, y = thumbOffsetY) },
                    ) {
                        Text(
                            text = activeLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF8F6EF),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentsAndFilesTab(
    allFiles: List<FileRecordEntity>,
    sourceBadgeFor: (FileRecordEntity) -> String,
    onOpenRecord: (FileRecordEntity) -> Unit,
    onUploadRecord: (FileRecordEntity) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selectedFilter by rememberSaveable { mutableStateOf(FileFilter.ALL) }

    val displayed = remember(allFiles, selectedFilter) {
        when (selectedFilter) {
            FileFilter.ALL -> allFiles
            FileFilter.DOCS -> allFiles.filter { it.category == MediaCategory.DOCUMENT }
            FileFilter.PDF -> allFiles.filter { it.fileName.endsWith(".pdf", ignoreCase = true) }
            FileFilter.PPT -> allFiles.filter {
                val ext = it.fileName.substringAfterLast('.', "").lowercase()
                ext in setOf("ppt", "pptx", "odp")
            }
            FileFilter.VIDEO -> allFiles.filter { it.category == MediaCategory.VIDEO }
            FileFilter.AUDIO -> allFiles.filter { it.category == MediaCategory.AUDIO }
            FileFilter.OTHER -> allFiles.filter {
                val ext = it.fileName.substringAfterLast('.', "").lowercase()
                it.category == MediaCategory.DOCUMENT && ext !in setOf("pdf", "ppt", "pptx", "odp")
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(FileFilter.entries) { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color(0xB8141812),
                        labelColor = Color(0xFFF8F6EF),
                    ),
                )
            }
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
                            text = "No matching files found yet. Tap Allow on the All Files Access banner above, then tap Scan — or use + Pick File.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            } else {
                items(displayed, key = { it.id }) { item ->
                    val ext = item.fileName.substringAfterLast('.', "").uppercase().take(4).ifBlank {
                        item.category.name.take(4)
                    }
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
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        when (item.category) {
                                            MediaCategory.DOCUMENT -> MaterialTheme.colorScheme.secondaryContainer
                                            else -> MaterialTheme.colorScheme.primaryContainer
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = when (item.category) {
                                            MediaCategory.IMAGE -> Icons.Rounded.Image
                                            MediaCategory.VIDEO -> Icons.Rounded.VideoFile
                                            MediaCategory.AUDIO -> Icons.Rounded.AudioFile
                                            MediaCategory.DOCUMENT -> Icons.Rounded.Description
                                        },
                                        contentDescription = item.category.name,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = ext,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val folder = item.bucketName ?: item.relativePath ?: "Device"
                                val statusText = when (item.status) {
                                    FileStatus.LOCAL_ONLY -> "On phone"
                                    FileStatus.PENDING -> "Queued"
                                    FileStatus.UPLOADING -> "Uploading"
                                    FileStatus.FAILED -> "Retry"
                                    FileStatus.UPLOADED -> sourceBadgeFor(item)
                                }
                                Text(
                                    text = "${Formatter.formatFileSize(context, item.sizeBytes)} • $statusText • $folder",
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
                            UploadStatusActionButton(
                                status = item.status,
                                onClick = { onUploadRecord(item) },
                            )
                            if (!item.localDeleted || (item.status == FileStatus.UPLOADED && !item.remoteId.isNullOrBlank())) {
                                IconButton(onClick = { onDeleteRecord(item) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete options",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadStatusActionButton(
    status: FileStatus,
    onClick: () -> Unit,
) {
    when (status) {
        FileStatus.UPLOADED -> {
            Icon(
                imageVector = Icons.Rounded.CloudDone,
                contentDescription = "Backed up",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        FileStatus.PENDING, FileStatus.UPLOADING, FileStatus.FAILED -> {
            IconButton(onClick = onClick) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = "Queued — tap to change or remove",
                    tint = MaterialTheme.colorScheme.secondary,
                )
            }
        }
        FileStatus.LOCAL_ONLY -> {
            IconButton(onClick = onClick) {
                Icon(
                    imageVector = Icons.Rounded.CloudUpload,
                    contentDescription = "Upload to Telegram or Google Drive",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun AudioLibraryTab(
    tracks: List<FileRecordEntity>,
    playback: AudioPlaybackState,
    onPlayTrack: (Int) -> Unit,
    onUploadTrack: (FileRecordEntity) -> Unit,
    onDeleteTrack: (FileRecordEntity) -> Unit,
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
                                val statusText = when (track.status) {
                                    FileStatus.LOCAL_ONLY -> "On phone"
                                    FileStatus.PENDING -> "Queued"
                                    FileStatus.UPLOADING -> "Uploading"
                                    FileStatus.FAILED -> "Retry"
                                    FileStatus.UPLOADED -> "Backed up"
                                }
                                Text(
                                    text = "${Formatter.formatFileSize(context, track.sizeBytes)} • $statusText • ${track.bucketName ?: "Music"}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            UploadStatusActionButton(
                                status = track.status,
                                onClick = { onUploadTrack(track) },
                            )
                            if (!track.localDeleted || (track.status == FileStatus.UPLOADED && !track.remoteId.isNullOrBlank())) {
                                IconButton(onClick = { onDeleteTrack(track) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete options",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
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
