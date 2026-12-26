package com.cloudvault.app.ui.gallery

import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.canhub.cropper.CropImageContract
import com.canhub.cropper.CropImageContractOptions
import com.canhub.cropper.CropImageOptions
import com.canhub.cropper.CropImageView
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.ByteRange
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.playback.CloudRangeDataSource
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import java.io.InputStream

sealed interface ViewerState {
    data object Closed : ViewerState
    data class Downloading(val record: FileRecordEntity, val progressFraction: Float) : ViewerState
    data class Open(
        val record: FileRecordEntity,
        val uri: Uri,
        val fromCloudCache: Boolean,
        val sourceBadge: String = "Local",
        val rangeStreamProvider: (suspend (ByteRange) -> Result<InputStream>)? = null,
    ) : ViewerState
    data class Error(val record: FileRecordEntity, val message: String) : ViewerState
}

@Suppress("DEPRECATION")
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun MediaViewerDialog(
    state: ViewerState,
    visualItems: List<FileRecordEntity>,
    onSelectRecord: (FileRecordEntity) -> Unit,
    onDismiss: () -> Unit,
    onChooseDestination: (FileRecordEntity) -> Unit = {},
    onDeleteRecord: (FileRecordEntity) -> Unit = {},
    onCroppedImageSaved: (sourceRecord: FileRecordEntity, croppedUri: Uri) -> Unit = { _, _ -> },
) {
    if (state is ViewerState.Closed) return

    val activeRecord = when (state) {
        is ViewerState.Downloading -> state.record
        is ViewerState.Open -> state.record
        is ViewerState.Error -> state.record
        ViewerState.Closed -> return
    }

    val pages = remember(visualItems, activeRecord.id) {
        if (visualItems.any { it.id == activeRecord.id }) visualItems else listOf(activeRecord)
    }
    val initialIndex = remember(pages, activeRecord.id) {
        pages.indexOfFirst { it.id == activeRecord.id }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(initialPage = initialIndex, pageCount = { pages.size })
    val scope = rememberCoroutineScope()

    val cropLauncher = rememberLauncherForActivityResult(CropImageContract()) { result ->
        if (result.isSuccessful) {
            result.uriContent?.let { croppedUri ->
                onCroppedImageSaved(activeRecord, croppedUri)
            }
        }
    }

    LaunchedEffect(activeRecord.id, pages) {
        val targetIdx = pages.indexOfFirst { it.id == activeRecord.id }
        if (targetIdx >= 0 && pagerState.currentPage != targetIdx) {
            pagerState.scrollToPage(targetIdx)
        }
    }

    LaunchedEffect(pagerState, pages) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { pageIdx ->
                val item = pages.getOrNull(pageIdx) ?: return@collect
                if (item.id != activeRecord.id) {
                    onSelectRecord(item)
                }
            }
    }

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
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeRecord.fileName,
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (state is ViewerState.Open) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0xFF008B9A))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = state.sourceBadge,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (pages.size > 1) {
                                Text(
                                    text = "${pagerState.currentPage + 1} / ${pages.size}",
                                    color = Color.LightGray,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            if (!activeRecord.encryptionMetadata.isNullOrBlank()) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = "AES-256-GCM Encrypted",
                                    tint = Color(0xFFFFD84D),
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }

                    if (activeRecord.category == MediaCategory.IMAGE && state is ViewerState.Open && state.record.id == activeRecord.id) {
                        IconButton(
                            onClick = {
                                cropLauncher.launch(
                                    CropImageContractOptions(
                                        uri = state.uri,
                                        cropImageOptions = CropImageOptions(
                                            guidelines = CropImageView.Guidelines.ON,
                                            fixAspectRatio = false,
                                            allowRotation = true,
                                            allowFlipping = true,
                                            cropMenuCropButtonTitle = "Save",
                                            outputCompressFormat = Bitmap.CompressFormat.JPEG,
                                            outputCompressQuality = 92,
                                        ),
                                    ),
                                )
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Crop,
                                contentDescription = "Crop or Edit",
                                tint = Color.White,
                            )
                        }
                    }

                    if (activeRecord.status != FileStatus.UPLOADED) {
                        OutlinedButton(onClick = { onChooseDestination(activeRecord) }) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = "Upload",
                                tint = Color(0xFF2CE3F5),
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (activeRecord.status == FileStatus.PENDING || activeRecord.status == FileStatus.FAILED) " Queued" else " Upload",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }

                    val canDelete = !activeRecord.localDeleted ||
                        (activeRecord.status == FileStatus.UPLOADED && !activeRecord.remoteId.isNullOrBlank())
                    if (canDelete) {
                        IconButton(onClick = { onDeleteRecord(activeRecord) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete options",
                                tint = Color(0xFFFF8A80),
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
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                    ) { pageIndex ->
                        val pageItem = pages[pageIndex]
                        val isResolvedCurrent = state is ViewerState.Open && state.record.id == pageItem.id
                        val isDownloadingCurrent = state is ViewerState.Downloading && state.record.id == pageItem.id
                        val isErrorCurrent = state is ViewerState.Error && state.record.id == pageItem.id

                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isDownloadingCurrent && pageItem.localDeleted -> {
                                    val dl = state as ViewerState.Downloading
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        CircularProgressIndicator(color = Color(0xFF2CE3F5))
                                        Text(
                                            text = "Fetching from cloud (${(dl.progressFraction * 100).toInt()}%)...",
                                            color = Color.White,
                                        )
                                    }
                                }
                                isErrorCurrent && pageItem.localDeleted -> {
                                    val err = state as ViewerState.Error
                                    Text(
                                        text = err.message,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(24.dp),
                                    )
                                }
                                pageItem.category == MediaCategory.VIDEO -> {
                                    if (isResolvedCurrent && pagerState.currentPage == pageIndex) {
                                        val open = state as ViewerState.Open
                                        VideoPlayerSurface(
                                            uri = open.uri,
                                            totalSizeBytes = pageItem.sizeBytes,
                                            rangeStreamProvider = open.rangeStreamProvider,
                                        )
                                    } else {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            AsyncImage(
                                                model = Uri.parse(pageItem.contentUri),
                                                contentDescription = pageItem.fileName,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.PlayCircle,
                                                contentDescription = "Video",
                                                tint = Color.White,
                                                modifier = Modifier.size(56.dp),
                                            )
                                        }
                                    }
                                }
                                pageItem.category == MediaCategory.IMAGE -> {
                                    val modelUri = if (isResolvedCurrent) {
                                        (state as ViewerState.Open).uri
                                    } else {
                                        Uri.parse(pageItem.contentUri)
                                    }
                                    val zoomableState = rememberZoomableState(
                                        zoomSpec = ZoomSpec(maxZoomFactor = 5f),
                                    )
                                    val imageState = rememberZoomableImageState(zoomableState)

                                    LaunchedEffect(pagerState.currentPage) {
                                        if (pagerState.currentPage != pageIndex) {
                                            zoomableState.resetZoom()
                                        }
                                    }

                                    // Powered by saket/telephoto: pinch-to-zoom, double-tap zoom, pan & pager handoff
                                    ZoomableAsyncImage(
                                        model = modelUri,
                                        contentDescription = pageItem.fileName,
                                        state = imageState,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                else -> {
                                    Text(
                                        text = "Ready: ${pageItem.fileName}",
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }

                    if (pages.size > 1) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.56f))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    val prev = (pagerState.currentPage - 1).coerceAtLeast(0)
                                    scope.launch { pagerState.animateScrollToPage(prev) }
                                },
                                enabled = pagerState.currentPage > 0,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                    contentDescription = "Previous",
                                    tint = if (pagerState.currentPage > 0) Color.White else Color.Gray,
                                )
                            }
                            Text(
                                text = "Swipe or pinch to zoom",
                                color = Color.LightGray,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            IconButton(
                                onClick = {
                                    val next = (pagerState.currentPage + 1).coerceAtMost(pages.lastIndex)
                                    scope.launch { pagerState.animateScrollToPage(next) }
                                },
                                enabled = pagerState.currentPage < pages.lastIndex,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = "Next",
                                    tint = if (pagerState.currentPage < pages.lastIndex) Color.White else Color.Gray,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPlayerSurface(
    uri: Uri,
    totalSizeBytes: Long,
    rangeStreamProvider: (suspend (ByteRange) -> Result<InputStream>)?,
) {
    val context = LocalContext.current
    val player = remember(uri, rangeStreamProvider != null) {
        ExoPlayer.Builder(context).build().apply {
            if (rangeStreamProvider != null) {
                val factory = CloudRangeDataSource.Factory(
                    totalSizeBytes = totalSizeBytes,
                    openStream = rangeStreamProvider,
                )
                val source = ProgressiveMediaSource.Factory(factory)
                    .createMediaSource(MediaItem.fromUri(uri))
                setMediaSource(source)
            } else {
                setMediaItem(MediaItem.fromUri(uri))
            }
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
