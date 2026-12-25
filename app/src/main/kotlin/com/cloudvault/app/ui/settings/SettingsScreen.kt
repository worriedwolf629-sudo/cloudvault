package com.cloudvault.app.ui.settings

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import com.cloudvault.app.ui.accounts.AccountsDialog
import com.cloudvault.app.ui.accounts.TelegramSetupDialog
import com.cloudvault.app.util.PermissionHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.userSettings
    val context = LocalContext.current
    var clientIdInput by remember(settings.customGoogleClientId) {
        mutableStateOf(settings.customGoogleClientId)
    }
    var clientSecretInput by remember { mutableStateOf("") }
    var passphraseInput by remember { mutableStateOf("") }
    var thresholdInput by remember(settings.tieredThresholdMb) {
        mutableStateOf(settings.tieredThresholdMb.toString())
    }
    var newFolderInput by remember { mutableStateOf("") }
    var showTelegramDialog by remember { mutableStateOf(false) }
    var showAccountsDialog by remember { mutableStateOf(false) }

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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Settings & Storage Manager",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        state.statusMessage?.let { msg ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Text(
                        text = msg,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Destination Routing Policy",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    RoutingStrategy.entries.forEach { strategy ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = settings.routingStrategy == strategy,
                                onClick = { viewModel.setRoutingStrategy(strategy) },
                            )
                            Text(
                                text = when (strategy) {
                                    RoutingStrategy.SMART_TIERED -> "Smart Tiered (Drive <= ${settings.tieredThresholdMb} MB, large/RAW/90%+ -> Telegram)"
                                    RoutingStrategy.PRIORITY -> "User priority order"
                                    RoutingStrategy.MOST_FREE_SPACE -> "Most free space"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = thresholdInput,
                            onValueChange = { thresholdInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Drive threshold (MB)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                thresholdInput.toIntOrNull()?.let { viewModel.setTieredThresholdMb(it) }
                            },
                        ) {
                            Text("Apply")
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "When to Upload Queue",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = when (settings.uploadScheduleMode) {
                            UploadScheduleMode.ALWAYS -> "Uploads start automatically when new files are found (respecting Wi-Fi & charging)."
                            UploadScheduleMode.NIGHT_ONLY -> "Files wait in queue and upload only between ${UploadSchedulePolicy.formatWindow(settings.uploadWindowStartHour, settings.uploadWindowEndHour)}."
                            UploadScheduleMode.MANUAL_ONLY -> "Never auto-uploads. Files stay in queue until you tap Upload Now."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UploadScheduleMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.uploadScheduleMode == mode,
                                onClick = { viewModel.setUploadScheduleMode(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    if (settings.uploadScheduleMode == UploadScheduleMode.NIGHT_ONLY) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Start: ${UploadSchedulePolicy.formatHour(settings.uploadWindowStartHour)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { viewModel.setUploadWindow(settings.uploadWindowStartHour - 1, settings.uploadWindowEndHour) }) {
                                    Text("−1h")
                                }
                                OutlinedButton(onClick = { viewModel.setUploadWindow(settings.uploadWindowStartHour + 1, settings.uploadWindowEndHour) }) {
                                    Text("+1h")
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "End: ${UploadSchedulePolicy.formatHour(settings.uploadWindowEndHour)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { viewModel.setUploadWindow(settings.uploadWindowStartHour, settings.uploadWindowEndHour - 1) }) {
                                    Text("−1h")
                                }
                                OutlinedButton(onClick = { viewModel.setUploadWindow(settings.uploadWindowStartHour, settings.uploadWindowEndHour + 1) }) {
                                    Text("+1h")
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Upload Rules & Security",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    RuleSwitchRow(
                        label = "Wi-Fi only",
                        checked = settings.wifiOnly,
                        onCheckedChange = viewModel::setWifiOnly,
                    )
                    RuleSwitchRow(
                        label = "Charging only",
                        checked = settings.chargingOnly,
                        onCheckedChange = viewModel::setChargingOnly,
                    )
                    RuleSwitchRow(
                        label = "Pause all uploads",
                        checked = settings.pauseAllUploads,
                        onCheckedChange = viewModel::setPauseAllUploads,
                    )
                    RuleSwitchRow(
                        label = "Upload WebP thumbnails to Drive pool",
                        checked = settings.uploadThumbnailsToCloud,
                        onCheckedChange = viewModel::setUploadThumbnailsToCloud,
                    )
                    RuleSwitchRow(
                        label = "Auto encrypted DB snapshot backup",
                        checked = settings.autoSnapshotEnabled,
                        onCheckedChange = viewModel::setAutoSnapshotEnabled,
                    )
                    RuleSwitchRow(
                        label = "Strict safe-delete (download & re-hash)",
                        checked = settings.strictDeleteVerification,
                        onCheckedChange = viewModel::setStrictDeleteVerification,
                    )
                    RuleSwitchRow(
                        label = "AES-256-GCM zero-knowledge encryption",
                        checked = settings.encryptionPlaceholderEnabled,
                        onCheckedChange = viewModel::setEncryptionEnabled,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = passphraseInput,
                            onValueChange = { passphraseInput = it },
                            label = { Text("Optional Encryption Passphrase") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.setEncryptionPassphrase(passphraseInput)
                                passphraseInput = ""
                            },
                            enabled = passphraseInput.length >= 6,
                        ) {
                            Text("Derive")
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Max parallel uploads:", style = MaterialTheme.typography.bodyMedium)
                        listOf(1, 2, 3, 4).forEach { n ->
                            FilterChip(
                                selected = settings.maxConcurrentUploads == n,
                                onClick = { viewModel.setMaxConcurrentUploads(n) },
                                label = { Text("$n") },
                            )
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Per-Folder Destinations",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = newFolderInput,
                            onValueChange = { newFolderInput = it },
                            label = { Text("Add folder keyword") },
                            placeholder = { Text("Screenshots") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(
                            onClick = {
                                viewModel.addFolderRoute(newFolderInput, BackendType.TELEGRAM)
                                newFolderInput = ""
                            },
                        ) {
                            Text("Add")
                        }
                    }
                }
            }
        }
        items(state.folderRoutes, key = { it.folderKey }) { route ->
            FolderRouteCard(
                route = route,
                onToggleEnabled = { viewModel.setFolderRouteEnabled(route, it) },
                onSelectBackend = { viewModel.setFolderRouteBackend(route, it) },
            )
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "BYO Credentials, Snapshots & Actions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Phone storage: ${settings.phoneStorageTier} • Sources: ${settings.preferredSources.joinToString()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = clientIdInput,
                        onValueChange = { clientIdInput = it },
                        label = { Text("Custom Google Web Client ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = clientSecretInput,
                        onValueChange = { clientSecretInput = it },
                        label = { Text("Custom Google Client Secret (encrypted)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showAccountsDialog = true }) {
                            Text("Manage Accounts")
                        }
                        OutlinedButton(onClick = { showTelegramDialog = true }) {
                            Text("Connect Telegram")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.setCustomGoogleCredentials(clientIdInput, clientSecretInput)
                                clientSecretInput = ""
                            },
                        ) {
                            Text("Save Google Key")
                        }
                        OutlinedButton(onClick = { viewModel.exportEncryptedSnapshot() }) {
                            Text("Backup DB Snapshot")
                        }
                        OutlinedButton(onClick = { viewModel.triggerMediaScan() }) {
                            Text("Scan Media Now")
                        }
                        if (!PermissionHelper.isIgnoringBatteryOptimizations(context)) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(PermissionHelper.batteryOptimizationIntent(context))
                                    }
                                },
                            ) {
                                Text("Battery Exemption")
                            }
                        }
                        OutlinedButton(onClick = { viewModel.reopenWalkthrough() }) {
                            Text("Replay Setup Walkthrough")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FolderRouteCard(
    route: FolderRouteEntity,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectBackend: (BackendType?) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(route.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Match key: \"${route.folderKey}\"", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = route.isEnabled, onCheckedChange = onToggleEnabled)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = route.preferredBackendType == null,
                    onClick = { onSelectBackend(null) },
                    label = { Text("Auto Router") },
                )
                FilterChip(
                    selected = route.preferredBackendType == BackendType.TELEGRAM,
                    onClick = { onSelectBackend(BackendType.TELEGRAM) },
                    label = { Text("Telegram") },
                )
                FilterChip(
                    selected = route.preferredBackendType == BackendType.GOOGLE_DRIVE,
                    onClick = { onSelectBackend(BackendType.GOOGLE_DRIVE) },
                    label = { Text("Google Drive") },
                )
            }
        }
    }
}

@Composable
private fun RuleSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
