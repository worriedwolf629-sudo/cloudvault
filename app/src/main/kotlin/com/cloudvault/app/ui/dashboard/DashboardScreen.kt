package com.cloudvault.app.ui.dashboard

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import com.cloudvault.app.ui.accounts.AccountStatusBadge
import com.cloudvault.app.ui.accounts.AccountsDialog
import com.cloudvault.app.ui.accounts.GoogleDriveGuideCard
import com.cloudvault.app.ui.accounts.GoogleRefreshKeyGuideCard
import com.cloudvault.app.ui.accounts.SetupGuidesDialog
import com.cloudvault.app.ui.accounts.TelegramGuideCard
import com.cloudvault.app.ui.accounts.TelegramSetupDialog

private val ChartPalette = listOf(
    Color(0xFF0097A7),
    Color(0xFFE09F00),
    Color(0xFF0284C7),
    Color(0xFF00B8D4),
    Color(0xFFF59E0B),
    Color(0xFF0D9488),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val freeUpState by viewModel.freeUpState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showTelegramDialog by remember { mutableStateOf(false) }
    var showAccountsDialog by remember { mutableStateOf(false) }
    var showSetupGuides by remember { mutableStateOf(false) }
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

    if (showAccountsDialog) {
        AccountsDialog(
            onDismiss = { showAccountsDialog = false },
            onOpenTelegramSetup = {
                showAccountsDialog = false
                showTelegramDialog = true
            },
        )
    }

    if (showTelegramDialog) {
        TelegramSetupDialog(onDismiss = { showTelegramDialog = false })
    }

    if (showSetupGuides) {
        SetupGuidesDialog(
            onDismiss = { showSetupGuides = false },
            onOpenTelegramConnect = { showTelegramDialog = true },
            onOpenAccounts = { showAccountsDialog = true },
        )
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
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Dashboard",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showSetupGuides = true }) {
                        Text("Setup Guide")
                    }
                    Button(onClick = { showAccountsDialog = true }) {
                        Text("Accounts")
                    }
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Total Stored via CloudVault",
                            style = MaterialTheme.typography.labelLarge,
                        )
                        if (state.isPaused) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "QUEUE PAUSED",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                    Text(
                        text = Formatter.formatFileSize(context, state.totalUploadedBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("Uploaded: ${state.uploadedCount}", style = MaterialTheme.typography.bodyMedium)
                        val queuedSizeStr = Formatter.formatFileSize(context, state.pendingBytes)
                        Text(
                            text = "Queued: ${state.pendingCount} ($queuedSizeStr)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val failedLabel = if (state.failedCount > 0) {
                            "Failed: ${state.failedCount} (${Formatter.formatFileSize(context, state.failedBytes)})"
                        } else {
                            "Failed: 0"
                        }
                        Text(failedLabel, style = MaterialTheme.typography.bodyMedium)
                        if (state.localOnlyCount > 0) {
                            val localStr = Formatter.formatFileSize(context, state.localOnlyBytes)
                            Text(
                                text = "On phone (not queued): ${state.localOnlyCount} ($localStr)",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    val totalInternetBytes = state.pendingBytes + state.failedBytes
                    val scheduleLabel = when (state.uploadScheduleMode) {
                        UploadScheduleMode.ALWAYS -> if (state.wifiOnly) "Wi-Fi only" else "Auto"
                        UploadScheduleMode.NIGHT_ONLY -> "Scheduled: ${UploadSchedulePolicy.formatWindow(state.uploadWindowStartHour, state.uploadWindowEndHour)}"
                        UploadScheduleMode.MANUAL_ONLY -> "Manual only"
                    }
                    val networkNote = when {
                        state.isPaused -> "Paused — ${Formatter.formatFileSize(context, totalInternetBytes)} waiting (not using internet)"
                        state.uploadScheduleMode == UploadScheduleMode.MANUAL_ONLY -> "Manual only — ${Formatter.formatFileSize(context, totalInternetBytes)} waiting until you tap Upload Now"
                        else -> "Internet needed: ${Formatter.formatFileSize(context, totalInternetBytes)} ($scheduleLabel)"
                    }
                    Text(
                        text = networkNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state.isPaused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = if (state.isPaused) FontWeight.Medium else FontWeight.Normal,
                    )
                    Text(
                        text = "Reclaimable on phone: ${Formatter.formatFileSize(context, state.reclaimableBytes)} (${state.reclaimableFiles.size} files)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.togglePauseUploads() }) {
                            Text(if (state.isPaused) "Resume Queue" else "Pause Queue")
                        }
                        if (totalInternetBytes > 0L) {
                            OutlinedButton(onClick = { viewModel.uploadNow() }) {
                                Text("Upload Now")
                            }
                            OutlinedButton(onClick = { viewModel.clearQueueToLocalOnly() }) {
                                Text("Clear Queue")
                            }
                        }
                        OutlinedButton(
                            onClick = { viewModel.startFreeUpSpaceVerification() },
                            enabled = state.reclaimableFiles.isNotEmpty(),
                        ) {
                            Text("Free Up Space")
                        }
                        OutlinedButton(onClick = { viewModel.refreshQuotas() }) {
                            Text("Sync Quotas")
                        }
                    }
                }
            }
        }

        if (state.drivePoolSummary.accountCount > 0) {
            item {
                val pool = state.drivePoolSummary
                val pct = (pool.utilizationRatio * 100.0).toInt().coerceIn(0, 100)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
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
                                text = "Google Drive Pool (${pool.accountCount} acct • ${Formatter.formatFileSize(context, pool.effectiveCapBytes)} usable)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "$pct% used",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = "Free: ${Formatter.formatFileSize(context, pool.freeBytes)} • Used: ${Formatter.formatFileSize(context, pool.usedBytes)} / ${Formatter.formatFileSize(context, pool.effectiveCapBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        LinearProgressIndicator(
                            progress = { pool.utilizationRatio.toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Smart Tiered Routing overflows to Telegram when pool capacity crosses your configured threshold.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        if (state.accountBreakdowns.isNotEmpty()) {
            item {
                AccountBreakdownChartCard(
                    breakdowns = state.accountBreakdowns,
                    totalBytes = state.totalUploadedBytes,
                )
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
                        text = "Uploaded by app: ${Formatter.formatFileSize(context, summary.appUploadedBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (summary.backendType == BackendType.GOOGLE_DRIVE && summary.accountCount > 0) {
                        Text(
                            text = "Real Drive account usage: ${Formatter.formatFileSize(context, summary.realUsedBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            Text(
                text = "Account Capacity & Usage",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
        }
        if (state.accounts.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Text(
                        text = "No storage backends connected yet. Tap Accounts above, or follow the quick steps below:",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item { TelegramGuideCard() }
            item { GoogleDriveGuideCard() }
            item { GoogleRefreshKeyGuideCard() }
        } else {
            items(state.accounts, key = { it.id }) { account ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = account.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Priority #${account.priority + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${account.backendType.name} • ${account.accountIdentifier}",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            AccountStatusBadge(account.status)
                        }
                        Text(
                            text = "Uploaded by CloudVault: ${Formatter.formatFileSize(context, account.appUsedBytes)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (account.backendType == BackendType.GOOGLE_DRIVE) {
                            val limitStr = if (account.totalBytes == Long.MAX_VALUE) {
                                "Unlimited"
                            } else {
                                Formatter.formatFileSize(context, account.totalBytes)
                            }
                            val capStr = account.capBytes?.let {
                                Formatter.formatFileSize(context, it)
                            } ?: "Unlimited"
                            Text(
                                text = "Real Drive usage: ${Formatter.formatFileSize(context, account.usedBytes)} / $limitStr (App cap: $capStr)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val capDenominator = (account.capBytes ?: account.totalBytes).coerceAtLeast(1L)
                            val fillRatio = (account.usedBytes.toFloat() / capDenominator.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { fillRatio },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountBreakdownChartCard(
    breakdowns: List<AccountBreakdownItem>,
    totalBytes: Long,
) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Per-Account Breakdown",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (totalBytes > 0L) {
                    breakdowns.forEachIndexed { index, item ->
                        if (item.shareFraction > 0.005f) {
                            Box(
                                modifier = Modifier
                                    .weight(item.shareFraction)
                                    .fillMaxHeight()
                                    .background(ChartPalette[index % ChartPalette.size]),
                            )
                        }
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                breakdowns.forEachIndexed { index, item ->
                    val pct = (item.shareFraction * 100f).toInt()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(ChartPalette[index % ChartPalette.size]),
                        )
                        Text(
                            text = "${item.account.displayName}: ${Formatter.formatFileSize(context, item.appStoredBytes)} ($pct%)",
                            style = MaterialTheme.typography.labelSmall,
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
