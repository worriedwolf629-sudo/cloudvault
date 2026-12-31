package com.cloudvault.app.ui.components

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.BackendType

private val BannerAmber = Color(0xFFF59E0B)
private val BannerCardBg = Color(0xFF181A1F)
private val BannerBorder = Color(0xFF2A2E37)

@Composable
fun LargeFilesApprovalBanner(
    largeFiles: List<FileRecordEntity>,
    onReviewClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (largeFiles.isEmpty()) return
    val context = LocalContext.current
    val totalBytes = remember(largeFiles) { largeFiles.sumOf { it.sizeBytes.coerceAtLeast(0L) } }

    Surface(
        onClick = onReviewClick,
        color = BannerCardBg,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BannerAmber.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(BannerAmber.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SdStorage,
                    contentDescription = null,
                    tint = BannerAmber,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "${largeFiles.size} large file${if (largeFiles.size == 1) "" else "s"} (> 1 GB • ${Formatter.formatFileSize(context, totalBytes)})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Not auto-queued. Tap to choose which ones to upload.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                color = BannerAmber,
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    text = "Choose",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF141005),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LargeFilesApprovalDialog(
    largeFiles: List<FileRecordEntity>,
    onConfirmQueue: (selectedIds: Set<Long>, backendType: BackendType?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (largeFiles.isEmpty()) {
        onDismiss()
        return
    }
    val context = LocalContext.current
    var checkedIds by remember(largeFiles) { mutableStateOf(emptySet<Long>()) }
    var destination by remember { mutableStateOf<BackendType?>(BackendType.TELEGRAM) }

    val selectedBytes = remember(largeFiles, checkedIds) {
        largeFiles.filter { it.id in checkedIds }.sumOf { it.sizeBytes.coerceAtLeast(0L) }
    }
    val allSelected = checkedIds.size == largeFiles.size

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BannerCardBg,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Large Files (> 1 GB)",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(
                    onClick = {
                        checkedIds = if (allSelected) emptySet() else largeFiles.map { it.id }.toSet()
                    },
                ) {
                    Text(if (allSelected) "None" else "All")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Files over 1 GB are paused from auto-queue to save your storage and data. Check the ones you want to upload:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = destination == BackendType.TELEGRAM,
                        onClick = { destination = BackendType.TELEGRAM },
                        label = { Text("Telegram") },
                    )
                    FilterChip(
                        selected = destination == null,
                        onClick = { destination = null },
                        label = { Text("Auto Router") },
                    )
                    FilterChip(
                        selected = destination == BackendType.GOOGLE_DRIVE,
                        onClick = { destination = BackendType.GOOGLE_DRIVE },
                        label = { Text("Google Drive") },
                    )
                }
                HorizontalDivider(color = BannerBorder)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(largeFiles, key = { it.id }) { file ->
                        val isChecked = file.id in checkedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isChecked) Color(0xFF21242B) else Color.Transparent)
                                .clickable {
                                    checkedIds = if (isChecked) checkedIds - file.id else checkedIds + file.id
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    checkedIds = if (checked) checkedIds + file.id else checkedIds - file.id
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.fileName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(BannerAmber))
                                    Text(
                                        text = "${Formatter.formatFileSize(context, file.sizeBytes)} • ${file.bucketName ?: file.category.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
                if (checkedIds.isNotEmpty()) {
                    Text(
                        text = "Selected: ${checkedIds.size} file(s) • ${Formatter.formatFileSize(context, selectedBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = BannerAmber,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmQueue(checkedIds, destination)
                    onDismiss()
                },
                enabled = checkedIds.isNotEmpty(),
            ) {
                Text("Add Selected (${checkedIds.size})")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                border = BorderStroke(1.dp, BannerBorder),
            ) {
                Text("Not Now")
            }
        },
    )
}
