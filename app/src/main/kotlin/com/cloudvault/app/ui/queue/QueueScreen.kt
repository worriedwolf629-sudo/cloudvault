package com.cloudvault.app.ui.queue

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.upload.BulkSection
import com.cloudvault.app.domain.upload.DateRangeFilter
import com.cloudvault.app.domain.upload.QueueBulkSelector
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun sectionColor(section: BulkSection): Color = when (section) {
    BulkSection.PHOTOS -> Color(0xFF2CE3F5)
    BulkSection.VIDEOS -> Color(0xFFFFC107)
    BulkSection.MUSIC -> Color(0xFF26A69A)
    BulkSection.PDF -> Color(0xFFFF7043)
    BulkSection.PPT -> Color(0xFFAB47BC)
    BulkSection.DOCS_OTHER -> Color(0xFF8FA88B)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueueScreen(
    modifier: Modifier = Modifier,
    viewModel: QueueViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val largePendingFiles by viewModel.largePendingFiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showLargeFilesDialog by remember { mutableStateOf(false) }

    if (showLargeFilesDialog && largePendingFiles.isNotEmpty()) {
        com.cloudvault.app.ui.components.LargeFilesApprovalDialog(
            largeFiles = largePendingFiles,
            onConfirmQueue = viewModel::queueApprovedLargeFiles,
            onDismiss = { showLargeFilesDialog = false },
        )
    }

    var selectedSections by remember { mutableStateOf(setOf(BulkSection.PHOTOS, BulkSection.VIDEOS)) }
    var dateFilter by remember { mutableStateOf(DateRangeFilter.ALL_TIME) }
    var selectedMonthKey by remember { mutableStateOf<String?>(null) }
    var selectedFolder by remember { mutableStateOf<String?>(null) }
    var excludeUploaded by remember { mutableStateOf(true) }

    val matchedSelection = remember(
        state.allLibraryRecords,
        selectedSections,
        dateFilter,
        selectedMonthKey,
        selectedFolder,
        excludeUploaded,
    ) {
        QueueBulkSelector.filterRecords(
            records = state.allLibraryRecords,
            selectedSections = selectedSections,
            dateFilter = dateFilter,
            selectedMonthKey = selectedMonthKey,
            selectedFolder = selectedFolder,
            excludeUploaded = excludeUploaded,
        )
    }
    val matchedBytes = remember(matchedSelection) { matchedSelection.sumOf { it.sizeBytes } }
    val matchedRemovableCount = remember(matchedSelection) {
        matchedSelection.count { it.status == FileStatus.PENDING || it.status == FileStatus.FAILED }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Sync Queue & Storage Selector",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        if (largePendingFiles.isNotEmpty()) {
            item(key = "large_files_banner") {
                com.cloudvault.app.ui.components.LargeFilesApprovalBanner(
                    largeFiles = largePendingFiles,
                    onReviewClick = { showLargeFilesDialog = true },
                )
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Pending: ${state.pendingCount} • Uploading: ${state.uploadingCount} • Synced: ${state.uploadedCount} • Failed: ${state.failedCount}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Status: ${if (state.isPaused) "PAUSED" else "ACTIVE"} • Max parallel uploads: ${state.maxConcurrentUploads}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (state.lastSnapshotAtMillis > 0L) {
                        val timeLabel = Instant.ofEpochMilli(state.lastSnapshotAtMillis)
                            .atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
                        Text(
                            text = "Last encrypted DB snapshot: $timeLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.uploadNow() }) {
                            Text("Upload Now")
                        }
                        OutlinedButton(onClick = { viewModel.togglePauseAll() }) {
                            Text(if (state.isPaused) "Resume" else "Pause All")
                        }
                        OutlinedButton(onClick = { viewModel.scanNow() }) {
                            Text("Scan Media")
                        }
                        OutlinedButton(onClick = { viewModel.backupSnapshotNow() }) {
                            Text("Backup Index")
                        }
                        if (state.failedCount > 0) {
                            OutlinedButton(onClick = { viewModel.retryAllFailed() }) {
                                Text("Retry Failed (${state.failedCount})")
                            }
                        }
                        if (state.pendingCount + state.failedCount > 0) {
                            OutlinedButton(onClick = { viewModel.clearQueueToLocalOnly() }) {
                                Text("Clear Queue")
                            }
                        }
                    }
                    state.statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val capacityTitle = if (state.deviceTotalBytes > 0L) {
                        "Phone Storage (${Formatter.formatFileSize(context, state.deviceTotalBytes)})"
                    } else {
                        "Phone Storage (${state.phoneStorageTier})"
                    }
                    Text(
                        text = capacityTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (state.deviceTotalBytes > 0L) {
                        Text(
                            text = "${Formatter.formatFileSize(context, state.deviceUsedBytes)} used • ${Formatter.formatFileSize(context, state.deviceFreeBytes)} free • ${Formatter.formatFileSize(context, state.totalIndexedBytes)} indexed in CloudVault",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val barTotal = state.deviceTotalBytes.coerceAtLeast(1L).toFloat()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            state.sectionStats.forEach { stat ->
                                val fraction = (stat.totalBytes.toFloat() / barTotal).coerceIn(0f, 1f)
                                if (fraction > 0.004f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .weight(fraction)
                                            .background(sectionColor(stat.section)),
                                    )
                                }
                            }
                            val appsAndSystemBytes = (state.deviceUsedBytes - state.totalIndexedBytes).coerceAtLeast(0L)
                            val sysFrac = (appsAndSystemBytes.toFloat() / barTotal).coerceIn(0f, 1f)
                            if (sysFrac > 0.004f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .weight(sysFrac)
                                        .background(Color(0xFF5D655A)),
                                )
                            }
                            val freeFrac = (state.deviceFreeBytes.toFloat() / barTotal).coerceIn(0f, 1f)
                            if (freeFrac > 0.004f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .weight(freeFrac),
                                )
                            }
                        }
                        Text(
                            text = "Grey bar = Android OS & other apps • Colored bars = files scanned in Gallery",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Select by Section",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { selectedSections = BulkSection.entries.toSet() }) {
                                Text("All")
                            }
                            TextButton(onClick = { selectedSections = emptySet() }) {
                                Text("None")
                            }
                        }
                    }

                    state.sectionStats.forEach { stat ->
                        val checked = stat.section in selectedSections
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (checked) {
                                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .clickable {
                                    selectedSections = if (checked) {
                                        selectedSections - stat.section
                                    } else {
                                        selectedSections + stat.section
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedSections = if (isChecked) {
                                        selectedSections + stat.section
                                    } else {
                                        selectedSections - stat.section
                                    }
                                },
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(sectionColor(stat.section)),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${stat.section.label} (${stat.totalCount})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "${stat.localOnlyCount} on phone • ${stat.queuedCount} queued • ${stat.uploadedCount} synced",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = Formatter.formatFileSize(context, stat.totalBytes),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    Text(
                        text = "Date-Wise Filter",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(DateRangeFilter.entries) { filter ->
                            FilterChip(
                                selected = selectedMonthKey == null && dateFilter == filter,
                                onClick = {
                                    selectedMonthKey = null
                                    dateFilter = filter
                                },
                                label = { Text(filter.label) },
                            )
                        }
                    }

                    if (state.availableMonths.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedMonthKey == null,
                                    onClick = { selectedMonthKey = null },
                                    label = { Text("Any Month") },
                                )
                            }
                            items(state.availableMonths, key = { it.key }) { m ->
                                FilterChip(
                                    selected = selectedMonthKey == m.key,
                                    onClick = {
                                        selectedMonthKey = if (selectedMonthKey == m.key) null else m.key
                                    },
                                    label = { Text("${m.label} (${m.count})") },
                                )
                            }
                        }
                    }

                    if (state.topFolders.size > 1) {
                        Text(
                            text = "Folder Filter",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedFolder == null,
                                    onClick = { selectedFolder = null },
                                    label = { Text("All Folders") },
                                )
                            }
                            items(state.topFolders, key = { it.name }) { folder ->
                                FilterChip(
                                    selected = selectedFolder == folder.name,
                                    onClick = {
                                        selectedFolder = if (selectedFolder == folder.name) null else folder.name
                                    },
                                    label = { Text("${folder.name} (${folder.count})") },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Skip already-uploaded files",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Switch(checked = excludeUploaded, onCheckedChange = { excludeUploaded = it })
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Selected: ${matchedSelection.size} files • ${Formatter.formatFileSize(context, matchedBytes)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = { viewModel.queueSelectedBulk(matchedSelection, BackendType.TELEGRAM) },
                                    enabled = matchedSelection.isNotEmpty(),
                                ) {
                                    Text("Queue -> Telegram")
                                }
                                Button(
                                    onClick = { viewModel.queueSelectedBulk(matchedSelection, BackendType.GOOGLE_DRIVE) },
                                    enabled = matchedSelection.isNotEmpty(),
                                ) {
                                    Text("Queue -> Google Drive")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.queueSelectedBulk(matchedSelection, null) },
                                    enabled = matchedSelection.isNotEmpty(),
                                ) {
                                    Text("Queue -> Auto")
                                }
                                if (matchedRemovableCount > 0) {
                                    OutlinedButton(
                                        onClick = { viewModel.removeSelectedFromQueue(matchedSelection) },
                                    ) {
                                        Text("Remove Selected ($matchedRemovableCount)")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.records.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Queue is empty. Use the selector above to queue whole sections (Photos, Videos, Music, PDF, PPT) by date or folder — or pick individual files in Gallery.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            item {
                Text(
                    text = "Active Queue & Synced (${state.records.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            items(state.records, key = { it.id }) { item ->
                val accountName = item.targetAccountId?.let { state.accountsById[it]?.displayName }
                val queueMeta = state.queueEntriesByAssetId[item.id]
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.fileName,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = item.status.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = when (item.status) {
                                    FileStatus.FAILED -> MaterialTheme.colorScheme.error
                                    FileStatus.UPLOADED -> MaterialTheme.colorScheme.tertiary
                                    else -> MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                        val folderLabel = item.bucketName ?: item.relativePath ?: "Device"
                        val destText = accountName?.let { " • -> $it" }
                            ?: queueMeta?.targetProvider?.takeIf { it != "AUTO" }?.let { " • -> $it" }
                            .orEmpty()
                        Text(
                            text = "${Formatter.formatFileSize(context, item.sizeBytes)} • ${item.category.name} • $folderLabel$destText",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (queueMeta != null && queueMeta.retryCount > 0 && item.status != FileStatus.UPLOADED) {
                            val nextRetryLabel = if (queueMeta.nextRetryAt > System.currentTimeMillis()) {
                                val secLeft = ((queueMeta.nextRetryAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
                                " • next retry in ${secLeft}s"
                            } else {
                                " • ready to retry"
                            }
                            Text(
                                text = "Attempts: ${queueMeta.retryCount}$nextRetryLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (item.status == FileStatus.UPLOADING && item.sizeBytes > 0L) {
                            val pct = ((item.bytesUploaded * 100L) / item.sizeBytes).toInt().coerceIn(0, 100)
                            LinearProgressIndicator(
                                progress = {
                                    (item.bytesUploaded.toFloat() / item.sizeBytes.toFloat()).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "$pct% (${Formatter.formatFileSize(context, item.bytesUploaded)} / ${Formatter.formatFileSize(context, item.sizeBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                        if (item.status == FileStatus.FAILED) {
                            item.lastError?.let { error ->
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            TextButton(onClick = { viewModel.retryRecord(item.id) }) {
                                Text("Retry Now")
                            }
                        }
                    }
                }
            }
        }
    }
}
