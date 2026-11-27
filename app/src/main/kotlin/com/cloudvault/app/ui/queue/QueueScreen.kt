package com.cloudvault.app.ui.queue

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.domain.model.FileStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QueueScreen(
    modifier: Modifier = Modifier,
    viewModel: QueueViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Upload Queue",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Pending: ${state.pendingCount} • Uploading: ${state.uploadingCount} • Uploaded: ${state.uploadedCount} • Failed: ${state.failedCount}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { viewModel.uploadNow() }) {
                            Text("Upload Now")
                        }
                        OutlinedButton(onClick = { viewModel.scanNow() }) {
                            Text("Scan Media")
                        }
                        if (state.failedCount > 0) {
                            OutlinedButton(onClick = { viewModel.retryAllFailed() }) {
                                Text("Retry Failed (${state.failedCount})")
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
                        text = "Queue is empty. New photos, videos, audio, documents and WhatsApp media will appear here.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            items(state.records, key = { it.id }) { item ->
                val accountName = item.targetAccountId?.let { state.accountsById[it]?.displayName }
                Card(modifier = Modifier.fillMaxWidth()) {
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
                        val destText = accountName?.let { " • -> $it" }.orEmpty()
                        Text(
                            text = "${Formatter.formatFileSize(context, item.sizeBytes)} • ${item.category.name} • $folderLabel$destText",
                            style = MaterialTheme.typography.bodySmall,
                        )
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
                                Text("Retry")
                            }
                        }
                    }
                }
            }
        }
    }
}
