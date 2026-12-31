package com.cloudvault.app.ui.gallery

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.gallery.AlbumCardModel
import com.cloudvault.app.domain.gallery.AlbumSortMode
import com.cloudvault.app.domain.gallery.FileCategoryFilter
import com.cloudvault.app.domain.gallery.FileSortMode
import com.cloudvault.app.domain.gallery.IntelligentClassificationMode
import com.cloudvault.app.domain.gallery.ScreenshotSubFilter
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory

private val SolidCardDark = Color(0xFF181A1F)
private val SolidChipDark = Color(0xFF21242B)
private val SolidTextLight = Color(0xFFF4F4F5)
private val SolidTextMuted = Color(0xFF9296A1)

private val SmartCategoryLabels = listOf(
    "Documents / Notes",
    "Plants",
    "Food",
    "Pets",
    "Receipts",
    "People",
)

@Composable
internal fun AlbumsTab(
    state: AlbumsUiState,
    detailState: PagedFilesUiState,
    selectionController: SelectionController,
    selectedIds: Set<Long>,
    onActiveVisibleIdsChange: (List<Long>) -> Unit,
    sourceBadgeFor: (FileRecordEntity) -> String,
    cachedThumbnailFor: (FileRecordEntity) -> java.io.File? = { null },
    onAlbumSortChange: (AlbumSortMode) -> Unit,
    onFileSortChange: (FileSortMode) -> Unit,
    onOpenAlbum: (AlbumCardModel) -> Unit,
    onCloseAlbum: () -> Unit,
    onScreenshotSubFilterChange: (ScreenshotSubFilter) -> Unit,
    onArchiveOldScreenshots: (AlbumCardModel) -> Unit,
    onLoadMoreAlbumItems: () -> Unit,
    onOpenRecord: (FileRecordEntity) -> Unit,
    onUploadRecord: (FileRecordEntity) -> Unit,
    onQueueRecordToTelegram: (FileRecordEntity) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    onOpenClassificationSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeAlbum = detailState.activeAlbum
    if (activeAlbum != null) {
        if (activeAlbum.isScreenshots) {
            ScreenshotOrganizerView(
                selectionController = selectionController,
                selectedIds = selectedIds,
                onVisibleIdsChange = onActiveVisibleIdsChange,
                onBackToAlbums = onCloseAlbum,
                onArchiveOldScreenshots = { onArchiveOldScreenshots(activeAlbum) },
                onQueueRecordToTelegram = onQueueRecordToTelegram,
                onDeleteRecord = onDeleteRecord,
                modifier = modifier,
            )
            return
        }
        AlbumDetailView(
            album = activeAlbum,
            state = detailState,
            selectionController = selectionController,
            selectedIds = selectedIds,
            onVisibleIdsChange = onActiveVisibleIdsChange,
            sourceBadgeFor = sourceBadgeFor,
            cachedThumbnailFor = cachedThumbnailFor,
            onBack = onCloseAlbum,
            onSortChange = onFileSortChange,
            onScreenshotSubFilterChange = onScreenshotSubFilterChange,
            onArchiveOldScreenshots = { onArchiveOldScreenshots(activeAlbum) },
            onLoadMore = onLoadMoreAlbumItems,
            onOpenRecord = onOpenRecord,
            onUploadRecord = onUploadRecord,
            onDeleteRecord = onDeleteRecord,
            modifier = modifier,
        )
        return
    }

    var sortMenuExpanded by remember { mutableStateOf(false) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${state.albums.size} Folder Albums",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SolidTextLight,
                )
                Box {
                    OutlinedButton(onClick = { sortMenuExpanded = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(state.sortMode.label, style = MaterialTheme.typography.labelMedium)
                    }
                    DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                        AlbumSortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = { Text(mode.label) },
                                onClick = {
                                    onAlbumSortChange(mode)
                                    sortMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }
        }

        if (state.albums.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = SolidCardDark),
                ) {
                    Text(
                        text = "No folders indexed yet. Grant access and tap Scan above.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = SolidTextLight,
                    )
                }
            }
        } else {
            items(state.albums, key = { it.key }) { album ->
                AlbumGridCard(
                    album = album,
                    coversById = state.coversById,
                    cachedThumbnailFor = cachedThumbnailFor,
                    onClick = { onOpenAlbum(album) },
                )
            }
        }

        // Intelligent Classification row — strictly battery-safe (OFF by default)
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Intelligent classification",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = SolidTextLight,
                        )
                    }
                    TextButton(onClick = onOpenClassificationSettings) {
                        Text(
                            text = when (state.classificationMode) {
                                IntelligentClassificationMode.OFF -> "Off · Settings"
                                IntelligentClassificationMode.CHARGING_IDLE -> "Idle Only"
                                IntelligentClassificationMode.SERVER_OFFLOADED -> "Server"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SmartCategoryLabels) { label ->
                        Surface(
                            color = SolidCardDark,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .width(112.dp)
                                .clickable { onOpenClassificationSettings() },
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SolidTextLight,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (state.classificationMode == IntelligentClassificationMode.OFF) {
                                        "Battery saver"
                                    } else {
                                        "Queued idle"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SolidTextMuted,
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
private fun AlbumGridCard(
    album: AlbumCardModel,
    coversById: Map<Long, FileRecordEntity>,
    cachedThumbnailFor: (FileRecordEntity) -> java.io.File? = { null },
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(SolidCardDark),
        ) {
            if (album.isOtherCollage && album.coverIds.isNotEmpty()) {
                val ids = album.coverIds.take(4)
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        CoverThumb(coversById[ids.getOrNull(0)], cachedThumbnailFor, Modifier.weight(1f).fillMaxSize().padding(1.dp))
                        CoverThumb(coversById[ids.getOrNull(1)], cachedThumbnailFor, Modifier.weight(1f).fillMaxSize().padding(1.dp))
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        CoverThumb(coversById[ids.getOrNull(2)], cachedThumbnailFor, Modifier.weight(1f).fillMaxSize().padding(1.dp))
                        CoverThumb(coversById[ids.getOrNull(3)], cachedThumbnailFor, Modifier.weight(1f).fillMaxSize().padding(1.dp))
                    }
                }
            } else {
                val cover = album.coverIds.firstOrNull()?.let { coversById[it] }
                CoverThumb(cover, cachedThumbnailFor, Modifier.fillMaxSize(), isCloudOnly = album.isCloudOnly)
            }
        }
        Text(
            text = album.title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = SolidTextLight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (album.isOtherCollage) {
                "${album.folderCount} folders · ${album.itemCount}"
            } else {
                "${album.itemCount} items"
            },
            style = MaterialTheme.typography.labelSmall,
            color = SolidTextMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun CoverThumb(
    record: FileRecordEntity?,
    cachedThumbnailFor: (FileRecordEntity) -> java.io.File?,
    modifier: Modifier = Modifier,
    isCloudOnly: Boolean = false,
) {
    val context = LocalContext.current
    if (record != null && (record.category == MediaCategory.IMAGE || record.category == MediaCategory.VIDEO)) {
        val model: Any = cachedThumbnailFor(record) ?: record.thumbnailPath ?: record.contentUri
        val req = remember(record.id, model, record.sha256) {
            ImageRequest.Builder(context)
                .data(model)
                .size(260)
                .memoryCacheKey("thumb_${record.sha256}")
                .diskCacheKey("thumb_${record.sha256}")
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = record.fileName,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(SolidCardDark),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isCloudOnly) Icons.Rounded.CloudDone else Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun AlbumDetailView(
    album: AlbumCardModel,
    state: PagedFilesUiState,
    selectionController: SelectionController,
    selectedIds: Set<Long>,
    onVisibleIdsChange: (List<Long>) -> Unit,
    sourceBadgeFor: (FileRecordEntity) -> String,
    cachedThumbnailFor: (FileRecordEntity) -> java.io.File? = { null },
    onBack: () -> Unit,
    onSortChange: (FileSortMode) -> Unit,
    onScreenshotSubFilterChange: (ScreenshotSubFilter) -> Unit,
    onArchiveOldScreenshots: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenRecord: (FileRecordEntity) -> Unit,
    onUploadRecord: (FileRecordEntity) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val gridState = rememberLazyGridState()
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val isSelectionMode = selectedIds.isNotEmpty()
    val orderedIds = remember(state.items) { state.items.map { it.id } }

    LaunchedEffect(orderedIds) { onVisibleIdsChange(orderedIds) }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 8
        }
    }
    LaunchedEffect(shouldLoadMore, state.hasMore) {
        if (shouldLoadMore && state.hasMore && !state.isLoadingMore) onLoadMore()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E0F12))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = SolidTextLight)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SolidTextLight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${state.totalCount} items (showing ${state.items.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = SolidTextMuted,
                )
            }
            Box {
                IconButton(onClick = { sortMenuExpanded = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort", tint = SolidTextLight)
                }
                DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                    FileSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = {
                                onSortChange(mode)
                                sortMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }

        if (album.isScreenshots) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ScreenshotSubFilter.entries) { filter ->
                    FilterChip(
                        selected = state.screenshotSubFilter == filter,
                        onClick = { onScreenshotSubFilterChange(filter) },
                        label = { Text(filter.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = SolidChipDark,
                            labelColor = SolidTextLight,
                        ),
                    )
                }
            }
            Button(
                onClick = onArchiveOldScreenshots,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Archive Old (>30d) Screenshots to Telegram")
            }
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .weight(1f)
                .dragSelectGrid(gridState, orderedIds, selectionController),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(state.items, key = { it.id }, contentType = { "media_tile" }) { item ->
                val isSelected = item.id in selectedIds
                val isVisual = item.category == MediaCategory.IMAGE || item.category == MediaCategory.VIDEO
                SelectableTileFrame(
                    isSelectionMode = isSelectionMode,
                    isSelected = isSelected,
                    onQuickPeek = if (isVisual) ({ onOpenRecord(item) }) else null,
                ) {
                    if (isVisual) {
                        val thumbModel: Any = cachedThumbnailFor(item) ?: item.thumbnailPath ?: item.contentUri
                        val req = remember(item.id, thumbModel, item.sha256) {
                            ImageRequest.Builder(context)
                                .data(thumbModel)
                                .size(256)
                                .precision(coil3.size.Precision.INEXACT)
                                .memoryCacheKey("thumb_${item.sha256}")
                                .diskCacheKey("thumb_${item.sha256}")
                                .crossfade(false)
                                .build()
                        }
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SolidCardDark)
                                .clickable {
                                    if (isSelectionMode) selectionController.toggle(item.id)
                                    else onOpenRecord(item)
                                },
                        ) {
                            AsyncImage(
                                model = req,
                                contentDescription = item.fileName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (item.category == MediaCategory.VIDEO) {
                                Icon(Icons.Rounded.PlayCircle, contentDescription = null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(28.dp))
                            }
                            if (item.localDeleted) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xCC142926))
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "Cloud Only",
                                        color = Color(0xFF5EEAD4),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            if (item.status == FileStatus.UPLOADED) {
                                Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = Color(0xFF5EEAD4), modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(15.dp))
                            }
                        }
                    } else {
                        Surface(
                            color = SolidCardDark,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clickable {
                                    if (isSelectionMode) selectionController.toggle(item.id)
                                    else onOpenRecord(item)
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = if (item.category == MediaCategory.AUDIO) Icons.Rounded.AudioFile else Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(item.fileName, style = MaterialTheme.typography.labelSmall, color = SolidTextLight, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(sourceBadgeFor(item), style = MaterialTheme.typography.labelSmall, color = SolidTextMuted)
                            }
                        }
                    }
                }
            }
            if (state.isLoadingMore) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PagedDocumentsAndFilesTab(
    state: PagedFilesUiState,
    searchQuery: String,
    selectionController: SelectionController,
    selectedIds: Set<Long>,
    onVisibleIdsChange: (List<Long>) -> Unit,
    sourceBadgeFor: (FileRecordEntity) -> String,
    onSearchChange: (String) -> Unit,
    onFilterChange: (FileCategoryFilter) -> Unit,
    onSortChange: (FileSortMode) -> Unit,
    onLoadMore: () -> Unit,
    onOpenRecord: (FileRecordEntity) -> Unit,
    onUploadRecord: (FileRecordEntity) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val orderedIds = remember(state.items) { state.items.map { it.id } }
    val isSelectionMode = selectedIds.isNotEmpty()
    LaunchedEffect(orderedIds) { onVisibleIdsChange(orderedIds) }

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 8
        }
    }
    LaunchedEffect(shouldLoadMore, state.hasMore) {
        if (shouldLoadMore && state.hasMore && !state.isLoadingMore) onLoadMore()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search files or folders...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = SolidCardDark,
                    unfocusedContainerColor = SolidCardDark,
                    focusedTextColor = SolidTextLight,
                    unfocusedTextColor = SolidTextLight,
                ),
                modifier = Modifier.weight(1f),
            )
            Box {
                OutlinedButton(onClick = { sortMenuExpanded = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort", modifier = Modifier.size(16.dp))
                }
                DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                    FileSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = {
                                onSortChange(mode)
                                sortMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(FileCategoryFilter.entries) { filter ->
                FilterChip(
                    selected = state.filter == filter,
                    onClick = { onFilterChange(filter) },
                    label = { Text(filter.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SolidChipDark,
                        labelColor = SolidTextLight,
                    ),
                )
            }
        }

        Text(
            text = "${state.totalCount} matching • ${state.sortMode.label} • paged ${state.items.size}/${state.totalCount}",
            style = MaterialTheme.typography.labelSmall,
            color = SolidTextMuted,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .dragSelectList(listState, orderedIds, selectionController),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.items.isEmpty() && !state.isLoadingMore) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = SolidCardDark),
                    ) {
                        Text(
                            text = "No matching files found. Adjust your search/filter, grant All Files Access, or tap + Pick File.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = SolidTextLight,
                        )
                    }
                }
            } else {
                items(state.items, key = { it.id }) { item ->
                    val isSelected = item.id in selectedIds
                    val ext = item.fileName.substringAfterLast('.', "").uppercase().take(4).ifBlank {
                        item.category.name.take(4)
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isSelectionMode) selectionController.toggle(item.id) else onOpenRecord(item)
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else SolidCardDark,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (isSelectionMode) {
                                DateHeaderCheckbox(
                                    allSelected = isSelected,
                                    someSelected = false,
                                    onClick = { selectionController.toggle(item.id) },
                                )
                            }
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
                                    color = SolidTextLight,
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
                                    color = SolidTextMuted,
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
            if (state.isLoadingMore) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}
