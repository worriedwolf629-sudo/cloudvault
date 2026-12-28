package com.cloudvault.app.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.domain.gallery.IntelligentClassificationMode
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import com.cloudvault.app.ui.accounts.AccountsDialog
import com.cloudvault.app.ui.accounts.SetupGuidesDialog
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
    var recoveryKeyInput by remember { mutableStateOf("") }
    var showImportKeyConfirm by remember { mutableStateOf(false) }
    var showPassphraseConfirm by remember { mutableStateOf(false) }
    var thresholdInput by remember(settings.tieredThresholdMb) {
        mutableStateOf(settings.tieredThresholdMb.toString())
    }
    var newFolderInput by remember { mutableStateOf("") }
    var showTelegramDialog by remember { mutableStateOf(false) }
    var showAccountsDialog by remember { mutableStateOf(false) }
    var showSetupGuides by remember { mutableStateOf(false) }

    val saveSnapshotLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) viewModel.saveSnapshotToUri(uri)
    }

    val restoreSnapshotLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.restoreFromSnapshotUri(uri)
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

    if (showImportKeyConfirm) {
        AlertDialog(
            onDismissRequest = { showImportKeyConfirm = false },
            title = { Text("Replace Encryption Key?") },
            text = {
                Text("Importing this Recovery Key replaces the key currently on your phone. Only do this to restore backups created with that key.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.importRecoveryKey(recoveryKeyInput)
                        recoveryKeyInput = ""
                        showImportKeyConfirm = false
                    },
                ) { Text("Replace Key") }
            },
            dismissButton = {
                TextButton(onClick = { showImportKeyConfirm = false }) { Text("Cancel") }
            },
        )
    }

    if (showPassphraseConfirm) {
        AlertDialog(
            onDismissRequest = { showPassphraseConfirm = false },
            title = { Text("Replace Key From Passphrase?") },
            text = {
                Text("This generates a new encryption key from your passphrase and replaces the current key. Any older files encrypted with the previous key will need the old Recovery Key to unlock.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setEncryptionPassphrase(passphraseInput)
                        passphraseInput = ""
                        showPassphraseConfirm = false
                    },
                ) { Text("Replace Key") }
            },
            dismissButton = {
                TextButton(onClick = { showPassphraseConfirm = false }) { Text("Cancel") }
            },
        )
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
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "How to Connect Telegram & Google Drive",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Follow easy numbered steps with direct links to set up Telegram, Google Drive, or Login Key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSetupGuides = true }) {
                            Text("Show Easy Steps")
                        }
                        OutlinedButton(onClick = { showTelegramDialog = true }) {
                            Text("Connect Telegram")
                        }
                        OutlinedButton(onClick = { showAccountsDialog = true }) {
                            Text("Manage Accounts")
                        }
                    }
                }
            }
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
                                    RoutingStrategy.SMART_TIERED -> "Smart Tiered (least-used Drive under 13 GB cap; large/RAW/overflow -> Telegram)"
                                    RoutingStrategy.PRIORITY -> "User priority order (switches to next Drive at 13 GB cap)"
                                    RoutingStrategy.MOST_FREE_SPACE -> "Most free space (least used first — switches Drive at 13 GB)"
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Auto-queue all photos, videos & files",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(
                                text = "ALWAYS ON",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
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
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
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
                                    Icon(Icons.Rounded.Lock, contentDescription = null)
                                    Text(
                                        text = "Privacy Encryption",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = MaterialTheme.shapes.small,
                                ) {
                                    Text(
                                        text = "ALWAYS ON",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            Text(
                                text = "Every file, filename, and thumbnail is encrypted (AES-256-GCM) on your phone before upload. Telegram and Google Drive only receive scrambled data.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Save your Recovery Key somewhere safe. Without it, even you cannot unlock cloud backups after a phone reset or reinstall.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.Medium,
                            )
                            val revealedKey = state.recoveryKeyB64
                            if (revealedKey != null) {
                                OutlinedTextField(
                                    value = revealedKey,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Your Recovery Key") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val clip = ClipData.newPlainText("CloudVault Recovery Key", revealedKey)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                clip.description.extras = PersistableBundle().apply {
                                                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                                }
                                            }
                                            cm.setPrimaryClip(clip)
                                        },
                                    ) {
                                        Text("Copy Key")
                                    }
                                    OutlinedButton(onClick = { viewModel.hideRecoveryKey() }) {
                                        Text("Hide")
                                    }
                                }
                            } else {
                                OutlinedButton(onClick = { viewModel.revealRecoveryKey() }) {
                                    Text("Show / Back Up Recovery Key")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = recoveryKeyInput,
                                    onValueChange = { recoveryKeyInput = it },
                                    label = { Text("Restore Recovery Key") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(
                                    onClick = { showImportKeyConfirm = true },
                                    enabled = recoveryKeyInput.trim().length >= 20,
                                ) {
                                    Text("Import")
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedTextField(
                                    value = passphraseInput,
                                    onValueChange = { passphraseInput = it },
                                    label = { Text("Optional Passphrase Key") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(
                                    onClick = { showPassphraseConfirm = true },
                                    enabled = passphraseInput.length >= 6,
                                ) {
                                    Text("Set")
                                }
                            }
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Lost Phone / New Phone Recovery",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "CloudVault has no central login or password server — only you hold your keys. On a new phone, you get back every file that was already backed up (un-uploaded files stay only on the old phone).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "1. Set a memorable Vault Password above (or save your Recovery Key).\n2. On a new phone, tap Log In & Restore (Telegram Phone + OTP), then enter your Vault Password.\n3. Or tap Restore Backup File to restore from a saved cloudvault_snapshot_*.enc.json file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showTelegramDialog = true }) {
                            Text("Log In & Restore")
                        }
                        OutlinedButton(onClick = { viewModel.exportEncryptedSnapshot() }) {
                            Text("Backup to Cloud")
                        }
                        OutlinedButton(onClick = { saveSnapshotLauncher.launch("cloudvault_snapshot.enc.json") }) {
                            Text("Save Backup File")
                        }
                        OutlinedButton(onClick = { restoreSnapshotLauncher.launch(arrayOf("application/json", "*/*")) }) {
                            Text("Restore Backup File")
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
                        text = "Battery, Cache & Queue Controls",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Max concurrent uploads (1–2 keeps scrolling & phone cool):",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2).forEach { count ->
                            FilterChip(
                                selected = settings.maxConcurrentUploads == count,
                                onClick = { viewModel.setMaxConcurrentUploads(count) },
                                label = { Text("$count worker${if (count > 1) "s" else ""}") },
                            )
                        }
                    }
                    Text(
                        text = "Cloud audio & media LRU cache limit:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(100, 200, 500).forEach { mb ->
                            FilterChip(
                                selected = settings.audioCacheMaxMb == mb,
                                onClick = { viewModel.setAudioCacheMaxMb(mb) },
                                label = { Text("$mb MB") },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { viewModel.setPauseAllUploads(!settings.pauseAllUploads) }) {
                            Text(if (settings.pauseAllUploads) "Resume Queue" else "Pause All")
                        }
                        OutlinedButton(onClick = viewModel::clearPendingQueue) {
                            Text("Clear Pending Queue")
                        }
                    }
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
                        text = "Intelligent Classification (Battery-Safe)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Folder albums (Camera, Screenshots, WhatsApp, Telegram) use zero AI and zero extra battery. Optional smart category tagging never runs while scrolling or on low battery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    IntelligentClassificationMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = settings.intelligentClassificationMode == mode.name,
                                onClick = { viewModel.setIntelligentClassificationMode(mode.name) },
                            )
                            Column {
                                Text(mode.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Folders to Auto-Sync & Destinations",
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
