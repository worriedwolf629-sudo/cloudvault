package com.cloudvault.app.ui.dashboard

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.ui.accounts.TelegramSetupDialog

@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val freeUpState by viewModel.freeUpState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showTelegramDialog by remember { mutableStateOf(false) }
    var consentRecords by remember { mutableStateOf<List<FileRecordEntity>>(emptyList()) }

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        viewModel.onUserConsentResult(
            records = consentRecords,
            approved = activityResult.resultCode == Activity.RESULT_OK,
        )
    }

    LaunchedEffect(freeUpState) {
        val current = freeUpState
        if (current is FreeUpSpaceState.ConsentNeeded) {
            consentRecords = current.pendingRecords
            deleteConsentLauncher.launch(
                IntentSenderRequest.Builder(current.pendingIntent.intentSender).build(),
            )
        }
    }

    if (showTelegramDialog) {
        TelegramSetupDialog(onDismiss = { showTelegramDialog = false })
    }

    FreeUpSpaceDialogHost(
        state = freeUpState,
        onConfirmDelete = { plan -> viewModel.confirmVerifiedDelete(plan) },
        onDismiss = viewModel::dismissFreeUpSpace,
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Storage Dashboard",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Button(onClick = { showTelegramDialog = true }) {
                    Text("Telegram")
                }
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
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Total Stored via CloudVault",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = Formatter.formatFileSize(context, state.totalUploadedBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Uploaded: ${state.uploadedCount}", style = MaterialTheme.typography.bodyMedium)
                        Text("Queued: ${state.pendingCount}", style = MaterialTheme.typography.bodyMedium)
                        Text("Failed: ${state.failedCount}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        text = "Reclaimable on phone: ${Formatter.formatFileSize(context, state.reclaimableBytes)} (${state.reclaimableFiles.size} files)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(
                        onClick = { viewModel.startFreeUpSpaceVerification() },
                        enabled = state.reclaimableFiles.isNotEmpty(),
                    ) {
                        Text("Free Up Space")
                    }
                }
            }
        }
        item {
            Text(
                text = "By Backend",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        items(state.backendSummaries, key = { it.backendType.name }) { summary ->
            val ratio = if (state.totalUploadedBytes > 0L) {
                (summary.appUploadedBytes.toFloat() / state.totalUploadedBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(summary.backendType.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("${summary.accountCount} account(s) • ${summary.fileCount} files", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = Formatter.formatFileSize(context, summary.appUploadedBytes),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            Text(
                text = "Connected Accounts",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        if (state.accounts.isEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No storage backends connected yet. Tap Telegram above or configure accounts in Settings.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        } else {
            items(state.accounts, key = { it.id }) { account ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = account.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${account.backendType.name} • Priority #${account.priority + 1} • ${if (account.isAuthenticated) "Connected" else "Needs auth"}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "App used: ${Formatter.formatFileSize(context, account.appUsedBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FreeUpSpaceDialogHost(
    state: FreeUpSpaceState,
    onConfirmDelete: (com.cloudvault.app.domain.cleanup.SafeDeletePlan) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    when (state) {
        FreeUpSpaceState.Idle,
        is FreeUpSpaceState.ConsentNeeded -> Unit
        FreeUpSpaceState.Verifying -> {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Verifying Remote Backups") },
                text = {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text("Checking remote records, sizes, and integrity...")
                    }
                },
                confirmButton = {},
            )
        }
        is FreeUpSpaceState.ConfirmPlan -> {
            val plan = state.plan
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Free Up Space") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Verified ready to delete: ${plan.verified.size} file(s) (${Formatter.formatFileSize(context, plan.reclaimableBytes)})")
                        if (state.strictMode) {
                            Text("Strict mode: remote files were downloaded and SHA-256 verified.", style = MaterialTheme.typography.bodySmall)
                        }
                        if (plan.rejected.isNotEmpty()) {
                            Text(
                                text = "Skipped ${plan.rejected.size} unverified file(s): ${plan.rejected.first().reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                confirmButton = {
                    if (plan.verified.isNotEmpty()) {
                        Button(onClick = { onConfirmDelete(plan) }) {
                            Text("Delete Local Copies")
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                },
            )
        }
        is FreeUpSpaceState.Finished -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Cleanup Complete") },
                text = {
                    Text("Removed ${state.deletedCount} local file(s). Remote cloud backups and cached thumbnails remain intact.")
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text("OK")
                    }
                },
            )
        }
    }
}
