package com.cloudvault.app.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cloudvault.app.data.local.dao.ScreenshotJoinedRow
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.screenshots.ScreenshotCategory
import kotlinx.coroutines.launch

private val ShotCardBg = Color(0xFF1A2018)
private val ShotInk = Color(0xFFF6F4EC)
private val ShotMuted = Color(0xFFBDC3B5)

private fun categoryIcon(cat: ScreenshotCategory): ImageVector = when (cat) {
    ScreenshotCategory.OTHER -> Icons.Rounded.Image
    ScreenshotCategory.SHOPPING -> Icons.Rounded.ShoppingBag
    ScreenshotCategory.FINANCE -> Icons.Rounded.AccountBalanceWallet
    ScreenshotCategory.WORK -> Icons.Rounded.Work
    ScreenshotCategory.SOCIAL_MEDIA -> Icons.Rounded.Tag
    ScreenshotCategory.MESSAGES -> Icons.AutoMirrored.Rounded.Chat
    ScreenshotCategory.DOCUMENTS -> Icons.Rounded.Description
    ScreenshotCategory.TRAVEL -> Icons.Rounded.Flight
    ScreenshotCategory.FOOD -> Icons.Rounded.Restaurant
}

@Composable
internal fun ScreenshotOrganizerView(
    selectionController: SelectionController,
    selectedIds: Set<Long>,
    onVisibleIdsChange: (List<Long>) -> Unit,
    onBackToAlbums: () -> Unit,
    onArchiveOldScreenshots: () -> Unit,
    onQueueRecordToTelegram: (FileRecordEntity) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ScreenshotOrganizerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val grid by viewModel.gridState.collectAsStateWithLifecycle()
    val detailRow by viewModel.detailRow.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val orderedIds = remember(grid.items, grid.mode) {
        if (grid.mode == ScreenshotOrganizerMode.HOME) emptyList() else grid.items.map { it.assetId }
    }
    val isSelectionMode = selectedIds.isNotEmpty()
    LaunchedEffect(orderedIds) { onVisibleIdsChange(orderedIds) }

    detailRow?.let { row ->
        ScreenshotDetailModal(
            row = row,
            onDismiss = viewModel::closeDetail,
            onChangeCategory = { cat -> viewModel.updateCategory(row.assetId, cat) },
            onArchiveToTelegram = {
                coroutineScope.launch {
                    viewModel.getFileRecord(row.assetId)?.let(onQueueRecordToTelegram)
                }
            },
            onDelete = {
                coroutineScope.launch {
                    viewModel.getFileRecord(row.assetId)?.let { rec ->
                        onDeleteRecord(rec)
                        viewModel.refreshAfterExternalDelete()
                    }
                }
            },
        )
    }

    val gridState = rememberLazyGridState()
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 6
        }
    }
    LaunchedEffect(shouldLoadMore, grid.hasMore, grid.mode) {
        if (grid.mode != ScreenshotOrganizerMode.HOME && shouldLoadMore && grid.hasMore && !grid.isLoadingMore) {
            viewModel.loadMore()
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF161B14))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(
                onClick = {
                    if (grid.mode != ScreenshotOrganizerMode.HOME) viewModel.backToHome() else onBackToAlbums()
                },
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = ShotInk)
            }
            if (grid.mode == ScreenshotOrganizerMode.HOME) {
                Icon(
                    imageVector = Icons.Rounded.Screenshot,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = when (grid.mode) {
                    ScreenshotOrganizerMode.HOME -> "Screenshots"
                    ScreenshotOrganizerMode.CATEGORY -> grid.activeCategory?.label ?: "Screenshots"
                    else -> "All Screenshots (${state.summary.totalCount})"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ShotInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (grid.mode == ScreenshotOrganizerMode.HOME) {
                OutlinedButton(onClick = viewModel::openAll) {
                    Text("All (${state.summary.totalCount})")
                }
            }
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(if (grid.mode == ScreenshotOrganizerMode.HOME) 2 else 3),
            modifier = Modifier
                .weight(1f)
                .then(
                    if (grid.mode != ScreenshotOrganizerMode.HOME) {
                        Modifier.dragSelectGrid(gridState, orderedIds, selectionController)
                    } else {
                        Modifier
                    },
                ),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (grid.mode == ScreenshotOrganizerMode.HOME) {
                items(state.categories, key = { it.category.id }) { catCount ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.openCategory(catCount.category) },
                        colors = CardDefaults.cardColors(containerColor = ShotCardBg),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = categoryIcon(catCount.category),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            Text(
                                text = catCount.category.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ShotInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${catCount.count}",
                                style = MaterialTheme.typography.labelLarge,
                                color = ShotMuted,
                            )
                        }
                    }
                }
            } else {
                if (grid.items.isEmpty() && !grid.isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Card(colors = CardDefaults.cardColors(containerColor = ShotCardBg)) {
                            Text("No screenshots here yet.", modifier = Modifier.padding(16.dp), color = ShotMuted)
                        }
                    }
                } else {
                    items(grid.items, key = { it.assetId }, contentType = { "screenshot_tile" }) { shot ->
                        val isSelected = shot.assetId in selectedIds
                        SelectableTileFrame(
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            onQuickPeek = { viewModel.openDetail(shot.assetId) },
                        ) {
                            ScreenshotThumbTile(
                                row = shot,
                                onClick = {
                                    if (isSelectionMode) {
                                        selectionController.toggle(shot.assetId)
                                    } else {
                                        viewModel.openDetail(shot.assetId)
                                    }
                                },
                            )
                        }
                    }
                }
                if (grid.isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(modifier = Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenshotThumbTile(
    row: ScreenshotJoinedRow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val model: Any = row.thumbnailPath ?: row.contentUri
    val req = remember(row.assetId, model, row.sha256) {
        ImageRequest.Builder(context)
            .data(model)
            .size(300)
            .memoryCacheKey("thumb_${row.sha256}")
            .diskCacheKey("thumb_${row.sha256}")
            .crossfade(false)
            .build()
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(12.dp))
            .background(ShotCardBg)
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = req,
            contentDescription = row.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenshotDetailModal(
    row: ScreenshotJoinedRow,
    onDismiss: () -> Unit,
    onChangeCategory: (ScreenshotCategory) -> Unit,
    onArchiveToTelegram: () -> Unit,
    onDelete: () -> Unit,
) {
    var catMenuExpanded by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(color = Color(0xFF0E120C), modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = row.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = ShotInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 8.dp),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = ShotInk)
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.1f) { scale = 1f; offset = Offset.Zero } else { scale = 2.5f }
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val next = (scale * zoom).coerceIn(1f, 4f)
                                scale = next
                                offset = if (next > 1.01f) offset + pan else Offset.Zero
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = row.localPath ?: row.contentUri,
                        contentDescription = row.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box {
                        OutlinedButton(onClick = { catMenuExpanded = true }) {
                            val currentCat = ScreenshotCategory.fromId(row.category)
                            Icon(categoryIcon(currentCat), contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(currentCat.label)
                            Icon(Icons.Rounded.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        DropdownMenu(expanded = catMenuExpanded, onDismissRequest = { catMenuExpanded = false }) {
                            ScreenshotCategory.entries.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat.label) },
                                    leadingIcon = { Icon(categoryIcon(cat), contentDescription = null, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        catMenuExpanded = false
                                        onChangeCategory(cat)
                                    },
                                )
                            }
                        }
                    }
                    Button(onClick = onArchiveToTelegram) {
                        Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Telegram")
                    }
                    OutlinedButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
