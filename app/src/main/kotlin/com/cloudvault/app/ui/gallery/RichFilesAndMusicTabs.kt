package com.cloudvault.app.ui.gallery

import android.text.format.Formatter
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.cloudvault.app.data.local.dao.FolderCountRow
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.AudioId3Metadata
import com.cloudvault.app.domain.gallery.AudioFilterPill
import com.cloudvault.app.domain.gallery.AudioSortMode
import com.cloudvault.app.domain.gallery.FileCategoryFilter
import com.cloudvault.app.domain.gallery.FileSortMode
import com.cloudvault.app.domain.gallery.MediaRowFormatting
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.playback.AudioPlaybackState
import java.io.File

private val RichCardBg = Color(0xFF181A1F)
private val RichChipBg = Color(0xFF21242B)
private val RichSheetBg = Color(0xFF14161A)
private val RichInk = Color(0xFFF4F4F5)
private val RichMuted = Color(0xFF9296A1)

private fun syncDotColor(status: FileStatus): Color = when (status) {
    FileStatus.UPLOADED -> Color(0xFF4ADE80)
    FileStatus.PENDING, FileStatus.UPLOADING -> Color(0xFFE5B95C)
    FileStatus.FAILED -> Color(0xFFF08A7B)
    FileStatus.LOCAL_ONLY -> Color(0xFF6B7280)
}

@Composable
private fun FolderTabsBar(
    allLabel: String,
    folders: List<FolderCountRow>,
    selectedFolder: String?,
    onSelect: (String?) -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "__all__") {
            val active = selectedFolder == null
            FolderTabPill(label = allLabel, active = active, onClick = { onSelect(null) })
        }
        items(folders, key = { it.folderName }) { row ->
            val active = selectedFolder.equals(row.folderName, ignoreCase = true)
            FolderTabPill(label = "${row.folderName} (${row.itemCount})", active = active, onClick = { onSelect(row.folderName) })
        }
    }
}

@Composable
private fun FolderTabPill(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) MaterialTheme.colorScheme.primaryContainer else RichChipBg,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else RichInk,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun DateGroupHeaderRow(
    label: String,
    allSelected: Boolean,
    someSelected: Boolean,
    onToggleGroup: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(
                    when {
                        allSelected -> MaterialTheme.colorScheme.primary
                        someSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        else -> Color.Transparent
                    },
                )
                .border(
                    width = 1.5.dp,
                    color = if (allSelected || someSelected) MaterialTheme.colorScheme.primary else RichMuted,
                    shape = CircleShape,
                )
                .clickable(onClick = onToggleGroup),
            contentAlignment = Alignment.Center,
        ) {
            if (allSelected || someSelected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Toggle date group",
                    tint = if (allSelected) MaterialTheme.colorScheme.onPrimary else RichInk,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    tint: Color = RichInk,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label, color = tint, style = MaterialTheme.typography.bodyLarge) },
        leadingContent = { Icon(icon, contentDescription = null, tint = tint) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpgradedFilesTab(
    state: PagedFilesUiState,
    folders: List<FolderCountRow>,
    selectedFolder: String?,
    searchQuery: String,
    selectionController: SelectionController,
    selectedIds: Set<Long>,
    onVisibleIdsChange: (List<Long>) -> Unit,
    sourceBadgeFor: (FileRecordEntity) -> String,
    onFolderSelect: (String?) -> Unit,
    onSearchChange: (String) -> Unit,
    onFilterChange: (FileCategoryFilter) -> Unit,
    onSortChange: (FileSortMode) -> Unit,
    onLoadMore: () -> Unit,
    onOpenRecord: (FileRecordEntity) -> Unit,
    onOpenExternal: (FileRecordEntity) -> Unit,
    onUploadRecord: (FileRecordEntity) -> Unit,
    onShareRecord: (FileRecordEntity) -> Unit,
    onRenameRecord: (FileRecordEntity, String) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    loadPdfPreview: suspend (FileRecordEntity) -> File?,
    peekPreviewFile: (FileRecordEntity) -> File?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<FileRecordEntity?>(null) }
    var renameTarget by remember { mutableStateOf<FileRecordEntity?>(null) }
    var detailsTarget by remember { mutableStateOf<FileRecordEntity?>(null) }
    var renameInput by remember { mutableStateOf("") }

    val orderedIds = remember(state.items) { state.items.map { it.id } }
    val isSelectionMode = selectedIds.isNotEmpty()
    LaunchedEffect(orderedIds) { onVisibleIdsChange(orderedIds) }

    val showDateGroups = state.sortMode == FileSortMode.DATE_DESC || state.sortMode == FileSortMode.DATE_ASC
    val groupedSections = remember(state.items, showDateGroups) {
        if (!showDateGroups) {
            listOf("" to state.items)
        } else {
            val nowMs = System.currentTimeMillis()
            val map = LinkedHashMap<String, MutableList<FileRecordEntity>>()
            state.items.forEach { rec ->
                val ts = MediaRowFormatting.epochMillisFor(rec.dateAddedSeconds, rec.dateModifiedSeconds, rec.createdAtMillis)
                val header = MediaRowFormatting.formatDateHeader(ts, nowMs)
                map.getOrPut(header) { mutableListOf() }.add(rec)
            }
            map.entries.map { it.key to it.value }
        }
    }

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

    menuTarget?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { menuTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = RichSheetBg,
        ) {
            Column(modifier = Modifier.padding(bottom = 20.dp)) {
                Text(
                    text = target.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = RichInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                SheetActionRow(Icons.Rounded.Description, "Open / Preview") { menuTarget = null; onOpenRecord(target) }
                SheetActionRow(Icons.Rounded.OpenInNew, "Open with External App") { menuTarget = null; onOpenExternal(target) }
                SheetActionRow(Icons.Rounded.CloudUpload, "Sync Now / Cloud Status (${sourceBadgeFor(target)})") { menuTarget = null; onUploadRecord(target) }
                SheetActionRow(Icons.Rounded.Share, "Share") { menuTarget = null; onShareRecord(target) }
                SheetActionRow(Icons.Rounded.DriveFileRenameOutline, "Rename / File Details") {
                    menuTarget = null
                    renameInput = target.fileName
                    renameTarget = target
                    detailsTarget = target
                }
                SheetActionRow(Icons.Rounded.DeleteOutline, "Delete", tint = MaterialTheme.colorScheme.error) { menuTarget = null; onDeleteRecord(target) }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null; detailsTarget = null },
            title = { Text("Rename & File Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        label = { Text("File name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    detailsTarget?.let { d ->
                        Text("Folder: ${d.bucketName ?: d.relativePath ?: "Device"}", style = MaterialTheme.typography.labelSmall)
                        Text("Size: ${Formatter.formatFileSize(context, d.sizeBytes)}", style = MaterialTheme.typography.labelSmall)
                        Text("Status: ${sourceBadgeFor(d)} (${d.status.name})", style = MaterialTheme.typography.labelSmall)
                        Text("SHA-256: ${d.sha256.take(24)}…", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRenameRecord(target, renameInput)
                    renameTarget = null
                    detailsTarget = null
                }) { Text("Save Name") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null; detailsTarget = null }) { Text("Close") }
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 1. Top Horizontal Folder Tabs
        FolderTabsBar(
            allLabel = "All Folders",
            folders = folders,
            selectedFolder = selectedFolder,
            onSelect = onFolderSelect,
        )

        // Search + Sort bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search documents...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = RichCardBg,
                    unfocusedContainerColor = RichCardBg,
                    focusedTextColor = RichInk,
                    unfocusedTextColor = RichInk,
                ),
                modifier = Modifier.weight(1f),
            )
            Box {
                OutlinedButton(onClick = { sortMenuExpanded = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort", modifier = Modifier.size(16.dp))
                }
                DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                    listOf(FileSortMode.DATE_DESC, FileSortMode.DATE_ASC, FileSortMode.NAME_ASC, FileSortMode.SIZE_DESC).forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = { onSortChange(mode); sortMenuExpanded = false },
                        )
                    }
                }
            }
        }

        // Format Filter Chips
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
                    colors = FilterChipDefaults.filterChipColors(containerColor = RichChipBg, labelColor = RichInk),
                )
            }
        }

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
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = RichCardBg)) {
                        Text(
                            text = "No documents found in this folder. Tap Allow on All Files Access or use + Pick File.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = RichMuted,
                        )
                    }
                }
            } else {
                groupedSections.forEach { (header, sectionItems) ->
                    if (header.isNotEmpty()) {
                        val grpIds = sectionItems.map { it.id }
                        val allSel = grpIds.isNotEmpty() && grpIds.all { it in selectedIds }
                        val someSel = grpIds.any { it in selectedIds } && !allSel
                        item(key = "fhdr_$header") {
                            DateGroupHeaderRow(
                                label = header,
                                allSelected = allSel,
                                someSelected = someSel,
                                onToggleGroup = { selectionController.toggleGroup(grpIds) },
                            )
                        }
                    }
                    items(sectionItems, key = { it.id }) { item ->
                        val isSelected = item.id in selectedIds
                        DocumentListRow(
                            record = item,
                            isSelected = isSelected,
                            onRowClick = {
                                if (isSelectionMode) selectionController.toggle(item.id) else onOpenRecord(item)
                            },
                            onOverflowClick = { menuTarget = item },
                            loadPdfPreview = loadPdfPreview,
                            peekPreviewFile = peekPreviewFile,
                        )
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

@Composable
private fun DocumentListRow(
    record: FileRecordEntity,
    isSelected: Boolean,
    onRowClick: () -> Unit,
    onOverflowClick: () -> Unit,
    loadPdfPreview: suspend (FileRecordEntity) -> File?,
    peekPreviewFile: (FileRecordEntity) -> File?,
) {
    val context = LocalContext.current
    val isPdf = record.fileName.endsWith(".pdf", ignoreCase = true)
    var previewFile by remember(record.id, record.dateModifiedSeconds) { mutableStateOf(peekPreviewFile(record)) }
    LaunchedEffect(record.id, record.dateModifiedSeconds, isPdf) {
        if (isPdf && previewFile == null) {
            previewFile = loadPdfPreview(record)
        }
    }
    val ext = record.fileName.substringAfterLast('.', "").uppercase().take(4).ifBlank { "FILE" }
    val ts = MediaRowFormatting.epochMillisFor(record.dateAddedSeconds, record.dateModifiedSeconds, record.createdAtMillis)
    val smartTime = MediaRowFormatting.formatSmartTimestamp(ts)
    val subtitle = buildString {
        append(Formatter.formatFileSize(context, record.sizeBytes))
        append(" • ")
        append(smartTime)
        if (record.localDeleted) append(" • Cloud only")
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else RichCardBg,
        ),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (previewFile != null) {
                    AsyncImage(
                        model = previewFile,
                        contentDescription = record.fileName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = if (ext in setOf("ZIP", "RAR", "7Z")) Icons.Rounded.Archive else Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = ext,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                // Tiny unobtrusive sync status dot
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(syncDotColor(record.status))
                        .border(1.dp, Color.Black, CircleShape),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = record.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = RichInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = RichMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onOverflowClick) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = RichMuted)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpgradedMusicTab(
    tracks: List<FileRecordEntity>,
    folders: List<FolderCountRow>,
    playback: AudioPlaybackState,
    selectionController: SelectionController,
    selectedIds: Set<Long>,
    onVisibleIdsChange: (List<Long>) -> Unit,
    sourceBadgeFor: (FileRecordEntity) -> String,
    onPlayTracks: (List<FileRecordEntity>, Int) -> Unit,
    onPlayNext: (FileRecordEntity) -> Unit,
    onAddToQueue: (FileRecordEntity) -> Unit,
    onOpenExternal: (FileRecordEntity) -> Unit,
    onUploadTrack: (FileRecordEntity) -> Unit,
    onShareTrack: (FileRecordEntity) -> Unit,
    onDeleteTrack: (FileRecordEntity) -> Unit,
    loadAudioArtAndTags: suspend (FileRecordEntity) -> Pair<File?, AudioId3Metadata>,
    peekPreviewFile: (FileRecordEntity) -> File?,
    peekAudioTags: (FileRecordEntity) -> AudioId3Metadata?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var selectedFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedPill by rememberSaveable { mutableStateOf(AudioFilterPill.ALL) }
    var sortMode by rememberSaveable { mutableStateOf(AudioSortMode.DATE_DESC) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<FileRecordEntity?>(null) }
    var detailsTarget by remember { mutableStateOf<Pair<FileRecordEntity, AudioId3Metadata>?>(null) }

    val filtered = remember(tracks, selectedFolder, selectedPill, sortMode) {
        val base = tracks.filter { t ->
            val matchFolder = selectedFolder == null || (t.bucketName ?: "Other").equals(selectedFolder, ignoreCase = true)
            val matchPill = when (selectedPill) {
                AudioFilterPill.ALL -> true
                AudioFilterPill.MP3 -> t.fileName.endsWith(".mp3", true)
                AudioFilterPill.M4A -> t.fileName.endsWith(".m4a", true)
                AudioFilterPill.VOICE_NOTES -> MediaRowFormatting.isVoiceNotePath(t.bucketName, t.relativePath, t.fileName)
                AudioFilterPill.SYNCED -> t.status == FileStatus.UPLOADED
            }
            matchFolder && matchPill
        }
        when (sortMode) {
            AudioSortMode.DATE_DESC -> base.sortedByDescending { MediaRowFormatting.epochMillisFor(it.dateAddedSeconds, it.dateModifiedSeconds, it.createdAtMillis) }
            AudioSortMode.DATE_ASC -> base.sortedBy { MediaRowFormatting.epochMillisFor(it.dateAddedSeconds, it.dateModifiedSeconds, it.createdAtMillis) }
            AudioSortMode.NAME_ASC -> base.sortedBy { MediaRowFormatting.cleanTrackTitle(it.fileName).lowercase() }
            AudioSortMode.SIZE_DESC -> base.sortedByDescending { it.sizeBytes }
            AudioSortMode.DURATION_DESC -> base.sortedByDescending { it.durationMs ?: 0L }
        }
    }

    val orderedIds = remember(filtered) { filtered.map { it.id } }
    val isSelectionMode = selectedIds.isNotEmpty()
    LaunchedEffect(orderedIds) { onVisibleIdsChange(orderedIds) }

    val showDateGroups = sortMode == AudioSortMode.DATE_DESC || sortMode == AudioSortMode.DATE_ASC
    val groupedSections = remember(filtered, showDateGroups) {
        if (!showDateGroups) {
            listOf("" to filtered)
        } else {
            val nowMs = System.currentTimeMillis()
            val map = LinkedHashMap<String, MutableList<FileRecordEntity>>()
            filtered.forEach { tr ->
                val ts = MediaRowFormatting.epochMillisFor(tr.dateAddedSeconds, tr.dateModifiedSeconds, tr.createdAtMillis)
                val header = MediaRowFormatting.formatDateHeader(ts, nowMs)
                map.getOrPut(header) { mutableListOf() }.add(tr)
            }
            map.entries.map { it.key to it.value }
        }
    }

    menuTarget?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { menuTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = RichSheetBg,
        ) {
            Column(modifier = Modifier.padding(bottom = 20.dp)) {
                Text(
                    text = MediaRowFormatting.cleanTrackTitle(target.fileName),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = RichInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
                SheetActionRow(Icons.Rounded.PlayArrow, "Play Next") { menuTarget = null; onPlayNext(target) }
                SheetActionRow(Icons.Rounded.PlaylistAdd, "Add to Queue") { menuTarget = null; onAddToQueue(target) }
                SheetActionRow(Icons.Rounded.OpenInNew, "Open with External Player") { menuTarget = null; onOpenExternal(target) }
                SheetActionRow(Icons.Rounded.CloudDownload, "Sync Now / Cloud Status (${sourceBadgeFor(target)})") { menuTarget = null; onUploadTrack(target) }
                SheetActionRow(Icons.Rounded.Share, "Share") { menuTarget = null; onShareTrack(target) }
                SheetActionRow(Icons.Rounded.Info, "Track Details") {
                    val tags = peekAudioTags(target) ?: AudioId3Metadata()
                    menuTarget = null
                    detailsTarget = target to tags
                }
                SheetActionRow(Icons.Rounded.DeleteOutline, "Delete", tint = MaterialTheme.colorScheme.error) { menuTarget = null; onDeleteTrack(target) }
            }
        }
    }

    detailsTarget?.let { (track, tags) ->
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            title = { Text("Track Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Title: ${tags.title ?: MediaRowFormatting.cleanTrackTitle(track.fileName)}", style = MaterialTheme.typography.bodySmall)
                    Text("Artist: ${tags.artist ?: "Unknown"}", style = MaterialTheme.typography.bodySmall)
                    Text("Album: ${tags.album ?: "Unknown"}", style = MaterialTheme.typography.bodySmall)
                    Text("Bitrate: ${tags.bitrateKbps?.let { "$it kbps" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("Duration: ${MediaRowFormatting.formatDurationMs(tags.durationMs ?: track.durationMs)}", style = MaterialTheme.typography.bodySmall)
                    Text("Folder: ${track.bucketName ?: track.relativePath ?: "Device"}", style = MaterialTheme.typography.bodySmall)
                    Text("Size: ${Formatter.formatFileSize(context, track.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                    Text("Sync Status: ${sourceBadgeFor(track)}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { detailsTarget = null }) { Text("Close") }
            },
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 1. Top Horizontal Audio Folder Tabs
        FolderTabsBar(
            allLabel = "All Audio",
            folders = folders,
            selectedFolder = selectedFolder,
            onSelect = { selectedFolder = it },
        )

        // Format / Category Pills + Sort Menu
        Row(
            modifier = Modifier.fillMaxWidth().padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(AudioFilterPill.entries) { pill ->
                    FilterChip(
                        selected = selectedPill == pill,
                        onClick = { selectedPill = pill },
                        label = { Text(pill.label) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = RichChipBg, labelColor = RichInk),
                    )
                }
            }
            Box {
                IconButton(onClick = { sortMenuExpanded = true }) {
                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort audio", tint = RichInk)
                }
                DropdownMenu(expanded = sortMenuExpanded, onDismissRequest = { sortMenuExpanded = false }) {
                    AudioSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(mode.label) },
                            onClick = { sortMode = mode; sortMenuExpanded = false },
                        )
                    }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .dragSelectList(listState, orderedIds, selectionController),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filtered.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = RichCardBg)) {
                        Text("No audio tracks match this filter.", modifier = Modifier.padding(16.dp), color = RichMuted)
                    }
                }
            } else {
                groupedSections.forEach { (header, sectionTracks) ->
                    if (header.isNotEmpty()) {
                        val grpIds = sectionTracks.map { it.id }
                        val allSel = grpIds.isNotEmpty() && grpIds.all { it in selectedIds }
                        val someSel = grpIds.any { it in selectedIds } && !allSel
                        item(key = "mhdr_$header") {
                            DateGroupHeaderRow(
                                label = header,
                                allSelected = allSel,
                                someSelected = someSel,
                                onToggleGroup = { selectionController.toggleGroup(grpIds) },
                            )
                        }
                    }
                    items(sectionTracks, key = { it.id }) { track ->
                        val isCurrent = playback.currentTrack?.id == track.id
                        val isSelected = track.id in selectedIds
                        MusicListRow(
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && playback.isPlaying,
                            isSelected = isSelected,
                            onRowClick = {
                                if (isSelectionMode) {
                                    selectionController.toggle(track.id)
                                } else {
                                    val idx = filtered.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                                    onPlayTracks(filtered, idx)
                                }
                            },
                            onOverflowClick = { menuTarget = track },
                            loadAudioArtAndTags = loadAudioArtAndTags,
                            peekPreviewFile = peekPreviewFile,
                            peekAudioTags = peekAudioTags,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicListRow(
    track: FileRecordEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isSelected: Boolean,
    onRowClick: () -> Unit,
    onOverflowClick: () -> Unit,
    loadAudioArtAndTags: suspend (FileRecordEntity) -> Pair<File?, AudioId3Metadata>,
    peekPreviewFile: (FileRecordEntity) -> File?,
    peekAudioTags: (FileRecordEntity) -> AudioId3Metadata?,
) {
    val context = LocalContext.current
    var artFile by remember(track.id, track.dateModifiedSeconds) { mutableStateOf(peekPreviewFile(track)) }
    var tags by remember(track.id, track.dateModifiedSeconds) { mutableStateOf(peekAudioTags(track)) }
    LaunchedEffect(track.id, track.dateModifiedSeconds) {
        if (artFile == null || tags == null) {
            val (f, t) = loadAudioArtAndTags(track)
            artFile = f
            tags = t
        }
    }

    val title = tags?.title ?: MediaRowFormatting.cleanTrackTitle(track.fileName)
    val durText = MediaRowFormatting.formatDurationMs(tags?.durationMs ?: track.durationMs)
    val ts = MediaRowFormatting.epochMillisFor(track.dateAddedSeconds, track.dateModifiedSeconds, track.createdAtMillis)
    val artistOrTime = tags?.artist?.takeIf { it.isNotBlank() } ?: MediaRowFormatting.formatSmartTimestamp(ts)
    val subtitle = "$durText • ${Formatter.formatFileSize(context, track.sizeBytes)} • $artistOrTime"

    val pulseAlpha = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eq")
        val a by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(650, easing = LinearEasing), RepeatMode.Reverse),
            label = "eq_alpha",
        )
        a
    } else 1f

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f)
                else -> RichCardBg
            },
        ),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                if (artFile != null) {
                    AsyncImage(
                        model = artFile,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
                if (isCurrent) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Playing",
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = pulseAlpha),
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                // Tiny sync status dot
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(syncDotColor(track.status))
                        .border(1.dp, Color.Black, CircleShape),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else RichInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (track.localDeleted) "$subtitle • Cloud only" else subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = RichMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onOverflowClick) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = RichMuted)
            }
        }
    }
}
