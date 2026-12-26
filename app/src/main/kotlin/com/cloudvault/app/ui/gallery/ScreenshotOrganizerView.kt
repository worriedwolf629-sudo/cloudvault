package com.cloudvault.app.ui.gallery

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.cloudvault.app.domain.gallery.ScreenshotSubFilter
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.screenshots.ScreenshotCategory
import kotlinx.coroutines.launch

private val ShotCardBg = Color(0xFF1A2018)
private val ShotChipBg = Color(0xFF21281E)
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
    onBackToAlbums: () -> Unit,
    onArchiveOldScreenshots: () -> Unit,
    onQueueRecordToTelegram: (FileRecordEntity) -> Unit,
    onDeleteRecord: (FileRecordEntity) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ScreenshotOrganizerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val grid by viewModel.gridState.collectAsStateWithLifecycle()
    val searchInput by viewModel.searchInput.collectAsStateWithLifecycle()
    val detailRow by viewModel.detailRow.collectAsStateWithLifecycle()
    val toastMsg by viewModel.statusToast.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    var overflowOpen by remember { mutableStateOf(false) }
    var showAiDialog by remember { mutableStateOf(false) }
    var geminiKeyInput by remember { mutableStateOf("") }

    detailRow?.let { row ->
        ScreenshotDetailModal(
            row = row,
            onDismiss = viewModel::closeDetail,
            onChangeCategory = { cat -> viewModel.updateCategory(row.assetId, cat) },
            onSaveNote = { note -> viewModel.updateNote(row.assetId, note) },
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

    if (showAiDialog) {
        AlertDialog(
            onDismissRequest = { showAiDialog = false },
            title = { Text("AI Settings (Optional BYO Key)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "OFF by default. All screenshots are sorted locally using offline ML Kit OCR + fast keyword rules (zero API cost). Paste your own Gemini API key only if you want a manual 'Smart Sort Other' option in the ⋮ menu.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = geminiKeyInput,
                        onValueChange = { geminiKeyInput = it },
                        label = { Text("Gemini API Key") },
                        placeholder = { Text("AIza...") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.saveGeminiApiKey(geminiKeyInput)
                    geminiKeyInput = ""
                    showAiDialog = false
                }) { Text("Save Key") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.geminiConfigured) {
                        TextButton(onClick = {
                            viewModel.saveGeminiApiKey("")
                            showAiDialog = false
                        }) { Text("Remove") }
                    }
                    TextButton(onClick = { showAiDialog = false }) { Text("Cancel") }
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
        // 1. Header with 3-dot Overflow Menu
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
                Icon(Icons.Rounded.Screenshot, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            Text(
                text = when (grid.mode) {
                    ScreenshotOrganizerMode.HOME -> "Screenshots"
                    ScreenshotOrganizerMode.CATEGORY -> grid.activeCategory?.label ?: "Category"
                    ScreenshotOrganizerMode.ALL -> "All Screenshots (${state.summary.totalCount})"
                    ScreenshotOrganizerMode.SEARCH -> "Search Results (${grid.totalCount})"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = ShotInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { overflowOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Screenshot options", tint = ShotInk)
                }
                DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Scan New Screenshots") },
                        onClick = { overflowOpen = false; viewModel.scanNewScreenshots() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (state.workerStatus.paused) "Resume Indexing" else "Pause Indexing") },
                        onClick = { overflowOpen = false; viewModel.togglePauseResume() },
                    )
                    DropdownMenuItem(
                        text = { Text("Re-categorize All") },
                        onClick = { overflowOpen = false; viewModel.recategorizeAll() },
                    )
                    DropdownMenuItem(
                        text = { Text("AI Settings (Optional BYO Key)") },
                        onClick = { overflowOpen = false; showAiDialog = true },
                    )
                    if (state.geminiConfigured) {
                        DropdownMenuItem(
                            text = { Text("Smart Sort Other with Gemini API") },
                            onClick = { overflowOpen = false; viewModel.smartSortOtherWithGemini() },
                        )
                    }
                }
            }
        }

        toastMsg?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
                    TextButton(onClick = viewModel::clearToast) { Text("OK") }
                }
            }
        }

        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(if (grid.mode == ScreenshotOrganizerMode.HOME) 2 else 3),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 2. Pill Search Bar (100ms debounced FTS4)
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = searchInput,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = { Text("Search ${state.summary.totalCount} screenshots") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchInput.isNotEmpty()) {
                            IconButton(onClick = viewModel::clearSearch) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ShotCardBg,
                        unfocusedContainerColor = ShotCardBg,
                        focusedTextColor = ShotInk,
                        unfocusedTextColor = ShotInk,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 3. Indexing Status Card
            item(span = { GridItemSpan(maxLineSpan) }) {
                val w = state.workerStatus
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = ShotCardBg),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (w.running) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text("Indexing ${w.done} of ${w.total}…", style = MaterialTheme.typography.titleSmall, color = ShotInk)
                                    Text(
                                        text = if (w.paused) "Paused" else "Offline OCR · 1 image at a time",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ShotMuted,
                                    )
                                }
                                OutlinedButton(onClick = viewModel::togglePauseResume) {
                                    Text(if (w.paused) "Resume" else "Pause")
                                }
                            }
                            val pct = if (w.total > 0) (w.done.toFloat() / w.total.toFloat()).coerceIn(0f, 1f) else 0f
                            LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                        } else if (w.paused) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text("Indexing paused", style = MaterialTheme.typography.titleSmall, color = ShotInk)
                                    Text("${state.summary.pendingCount} waiting", style = MaterialTheme.typography.labelSmall, color = ShotMuted)
                                }
                                Button(onClick = viewModel::togglePauseResume) { Text("Resume") }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF4ADE80), modifier = Modifier.size(22.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${state.summary.indexedCount} screenshots indexed", style = MaterialTheme.typography.titleSmall, color = ShotInk)
                                    Text("All searchable", style = MaterialTheme.typography.labelSmall, color = ShotMuted)
                                }
                                if (state.summary.pendingCount > 0) {
                                    OutlinedButton(onClick = viewModel::scanNewScreenshots) {
                                        Text("Index ${state.summary.pendingCount}")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (grid.mode == ScreenshotOrganizerMode.HOME) {
                // 4. Exact 9-Category 2-column Grid
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "Categories",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ShotInk,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(state.categories, key = { it.category.id }) { catCount ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.openCategory(catCount.category) },
                        colors = CardDefaults.cardColors(containerColor = ShotCardBg),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = categoryIcon(catCount.category),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Text(catCount.category.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ShotInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${catCount.count}", style = MaterialTheme.typography.labelMedium, color = ShotMuted)
                        }
                    }
                }

                // 5. This Month 3-Column Preview Strip
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("This month", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ShotInk)
                            Text("${state.monthCount} screenshots", style = MaterialTheme.typography.labelSmall, color = ShotMuted)
                        }
                        OutlinedButton(onClick = viewModel::openAll) {
                            Text("All ${state.summary.totalCount} →")
                        }
                    }
                }
                if (state.monthPreview.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.monthPreview.take(3).forEach { shot ->
                                ScreenshotThumbTile(
                                    row = shot,
                                    showSnippet = false,
                                    onClick = { viewModel.openDetail(shot.assetId) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat((3 - state.monthPreview.size).coerceAtLeast(0)) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                // Keep existing Screenshots smart filter chips + 1-tap Archive Old inside All view
                if (grid.mode == ScreenshotOrganizerMode.ALL) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(ScreenshotSubFilter.entries) { filter ->
                                    FilterChip(
                                        selected = grid.subFilter == filter,
                                        onClick = { viewModel.setSubFilter(filter) },
                                        label = { Text(filter.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = ShotChipBg,
                                            labelColor = ShotInk,
                                        ),
                                    )
                                }
                            }
                            Button(
                                onClick = onArchiveOldScreenshots,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Archive Old (>30d) Screenshots to Telegram")
                            }
                        }
                    }
                }

                if (grid.items.isEmpty() && !grid.isLoadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Card(colors = CardDefaults.cardColors(containerColor = ShotCardBg)) {
                            Text("No matching screenshots found.", modifier = Modifier.padding(16.dp), color = ShotMuted)
                        }
                    }
                } else {
                    items(grid.items, key = { it.assetId }) { shot ->
                        ScreenshotThumbTile(
                            row = shot,
                            showSnippet = grid.mode == ScreenshotOrganizerMode.SEARCH,
                            onClick = { viewModel.openDetail(shot.assetId) },
                        )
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
    showSnippet: Boolean,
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
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ShotCardBg)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(0.75f)) {
            AsyncImage(
                model = req,
                contentDescription = row.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text(
                    text = ScreenshotCategory.fromId(row.category).label,
                    style = MaterialTheme.typography.labelSmall,
                    color = ShotInk,
                    maxLines = 1,
                )
            }
        }
        if (showSnippet) {
            val preview = row.userNote.ifBlank { row.ocrText }.replace('\n', ' ').take(48)
            if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.labelSmall,
                    color = ShotMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenshotDetailModal(
    row: ScreenshotJoinedRow,
    onDismiss: () -> Unit,
    onChangeCategory: (ScreenshotCategory) -> Unit,
    onSaveNote: (String) -> Unit,
    onArchiveToTelegram: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    var noteInput by remember(row.assetId, row.userNote) { mutableStateOf(row.userNote) }
    var catMenuExpanded by remember { mutableStateOf(false) }
    var ocrExpanded by remember(row.assetId) { mutableStateOf(row.ocrText.isNotBlank()) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = Color(0xFF0E120C),
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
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
                        .fillMaxWidth()
                        .height(380.dp)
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

                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Category badge dropdown (manual_override = true)
                    Box {
                        OutlinedButton(onClick = { catMenuExpanded = true }) {
                            val currentCat = ScreenshotCategory.fromId(row.category)
                            Icon(categoryIcon(currentCat), contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("${currentCat.label}${if (row.manualOverride) " (Pinned)" else ""}")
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

                    // Searchable note
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = noteInput,
                            onValueChange = { noteInput = it },
                            placeholder = { Text("Add a note (searchable)...") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = ShotCardBg,
                                unfocusedContainerColor = ShotCardBg,
                                focusedTextColor = ShotInk,
                                unfocusedTextColor = ShotInk,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = { onSaveNote(noteInput) }) { Text("Save") }
                    }

                    // Collapsible Extracted Text (OCR) panel with 1-tap Copy Text
                    Card(
                        colors = CardDefaults.cardColors(containerColor = ShotCardBg),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { ocrExpanded = !ocrExpanded },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(if (ocrExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = ShotInk)
                                    Text("Extracted Text (OCR)", style = MaterialTheme.typography.titleSmall, color = ShotInk)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Screenshot OCR", row.ocrText))
                                    },
                                    enabled = row.ocrText.isNotBlank(),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy Text")
                                }
                            }
                            AnimatedVisibility(visible = ocrExpanded) {
                                Text(
                                    text = row.ocrText.ifBlank { "No OCR text extracted yet." },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ShotMuted,
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .heightIn(max = 200.dp)
                                        .verticalScroll(rememberScrollState()),
                                )
                            }
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onArchiveToTelegram) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Archive to Telegram Vault")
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
}
