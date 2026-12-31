package com.cloudvault.app.ui.settings

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.domain.gallery.IntelligentClassificationMode
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import com.cloudvault.app.ui.accounts.AccountsDialog
import com.cloudvault.app.ui.accounts.SetupGuidesDialog
import com.cloudvault.app.ui.accounts.TelegramSetupDialog
import com.cloudvault.app.util.PermissionHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.userSettings
    val context = LocalContext.current
    var expandedSection by rememberSaveable { mutableStateOf<String?>(null) }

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
    var showTelegramDialog by remember { mutableStateOf(false) }
    var showAccountsDialog by remember { mutableStateOf(false) }
    var showSetupGuides by remember { mutableStateOf(false) }

    fun toggleSection(key: String) {
        expandedSection = if (expandedSection == key) null else key
    }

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

    val routingSummary = when (settings.routingStrategy) {
        RoutingStrategy.SMART_TIERED -> "Smart Tiered • ${settings.tieredThresholdMb} MB"
        RoutingStrategy.PRIORITY -> "Priority Order • 13 GB cap"
        RoutingStrategy.MOST_FREE_SPACE -> "Most Free Space • 13 GB cap"
    }
    val scheduleSummary = when (settings.uploadScheduleMode) {
        UploadScheduleMode.ALWAYS -> "Always auto-upload"
        UploadScheduleMode.NIGHT_ONLY -> "Night: ${UploadSchedulePolicy.formatWindow(settings.uploadWindowStartHour, settings.uploadWindowEndHour)}"
        UploadScheduleMode.MANUAL_ONLY -> "Manual only"
    }
    val rulesSummary = buildString {
        append(if (settings.wifiOnly) "Wi-Fi only" else "Wi-Fi + mobile")
        if (settings.chargingOnly) append(" • Charging")
        if (settings.pauseAllUploads) append(" • Paused")
        append(" • Encrypted")
    }
    val classificationMode = remember(settings.intelligentClassificationMode) {
        runCatching { IntelligentClassificationMode.valueOf(settings.intelligentClassificationMode) }
            .getOrDefault(IntelligentClassificationMode.OFF)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Tap any section below to expand its options.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.statusMessage?.let { msg ->
            item(key = "status_msg") {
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

        item(key = "guide") {
            SettingsAccordionCard(
                icon = Icons.AutoMirrored.Rounded.HelpOutline,
                iconTint = Color(0xFF38BDF8),
                title = "How to Connect & Guide",
                summary = "Step-by-step Telegram & Google Drive setup",
                expanded = expandedSection == "guide",
                onToggle = { toggleSection("guide") },
            ) {
                Text(
                    text = "Follow easy numbered steps with direct links to connect Telegram, Google Drive, or your Login Key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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

        item(key = "routing") {
            SettingsAccordionCard(
                icon = Icons.AutoMirrored.Rounded.AltRoute,
                iconTint = Color(0xFF2DD4BF),
                title = "Destination Routing Policy",
                summary = routingSummary,
                expanded = expandedSection == "routing",
                onToggle = { toggleSection("routing") },
            ) {
                RoutingStrategy.entries.forEach { strategy ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setRoutingStrategy(strategy) },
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

        item(key = "schedule") {
            SettingsAccordionCard(
                icon = Icons.Rounded.Schedule,
                iconTint = Color(0xFFF59E0B),
                title = "When to Upload Queue",
                summary = scheduleSummary,
                expanded = expandedSection == "schedule",
                onToggle = { toggleSection("schedule") },
            ) {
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

        item(key = "rules") {
            SettingsAccordionCard(
                icon = Icons.Rounded.Shield,
                iconTint = Color(0xFF93C5FD),
                title = "Upload Rules & Security",
                summary = rulesSummary,
                expanded = expandedSection == "rules",
                onToggle = { toggleSection("rules") },
            ) {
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
            }
        }

        item(key = "recovery") {
            val hasVaultPassword = settings.vaultKdfSaltB64.isNotBlank()
            val hasCloudBackup = settings.lastSnapshotAtMillis > 0L
            val lastBackupLabel = remember(settings.lastSnapshotAtMillis) {
                if (settings.lastSnapshotAtMillis > 0L) {
                    SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
                        .format(Date(settings.lastSnapshotAtMillis))
                } else {
                    "Not backed up yet"
                }
            }
            SettingsAccordionCard(
                icon = Icons.Rounded.Restore,
                iconTint = Color(0xFFA78BFA),
                title = "Lost Phone / New Phone Recovery",
                summary = if (hasCloudBackup) "Last backup: $lastBackupLabel" else "Easy steps to get your files on a new phone",
                expanded = expandedSection == "recovery",
                onToggle = { toggleSection("recovery") },
            ) {
                Text(
                    text = "CloudVault has no central login or server — only you hold the key to your encrypted files. On a new phone, you get back every file that was already backed up (un-uploaded files stay only on the old phone).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RecoveryStatusBadge(
                        label = if (hasVaultPassword) "Vault Password: Set" else "Vault Password: Not set",
                        isReady = hasVaultPassword,
                    )
                    RecoveryStatusBadge(
                        label = if (hasCloudBackup) "Backup: $lastBackupLabel" else "Cloud Backup: None yet",
                        isReady = hasCloudBackup,
                    )
                }

                Surface(
                    color = Color(0xFF121419),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF2A2E37)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Before you lose your phone (do once)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        RecoveryStepRow(
                            step = "1",
                            text = "Set a memorable Vault Password (6+ chars) — or copy and save your Recovery Key somewhere safe.",
                        )
                        RecoveryStepRow(
                            step = "2",
                            text = "Tap Backup to Cloud to save an encrypted list of your uploaded files to your private Telegram channel (or save a backup file yourself).",
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(onClick = { viewModel.exportEncryptedSnapshot() }) {
                                Text("Backup to Cloud")
                            }
                            OutlinedButton(onClick = { saveSnapshotLauncher.launch("cloudvault_snapshot.enc.json") }) {
                                Text("Save Backup File")
                            }
                            OutlinedButton(onClick = { expandedSection = "rules" }) {
                                Text(if (hasVaultPassword) "Password & Key" else "Set Password")
                            }
                        }
                    }
                }

                Surface(
                    color = Color(0xFF121419),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF2A2E37)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "On a new phone (get your files back)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        RecoveryStepRow(
                            step = "1",
                            text = "Install CloudVault and tap Log In & Restore below.",
                        )
                        RecoveryStepRow(
                            step = "2",
                            text = "Sign in to Telegram (API ID/Hash + Phone + OTP), then enter your Vault Password to restore all backed-up files into Gallery.",
                        )
                        RecoveryStepRow(
                            step = "3",
                            text = "If you also used Google Drive, reconnect it in Manage Accounts. Using a saved file instead? Import your Recovery Key first, then tap Restore Backup File.",
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Button(onClick = { showTelegramDialog = true }) {
                                Text("Log In & Restore")
                            }
                            OutlinedButton(onClick = { restoreSnapshotLauncher.launch(arrayOf("application/json", "*/*")) }) {
                                Text("Restore Backup File")
                            }
                            OutlinedButton(onClick = { showAccountsDialog = true }) {
                                Text("Manage Accounts")
                            }
                        }
                    }
                }
            }
        }

        item(key = "battery") {
            SettingsAccordionCard(
                icon = Icons.Rounded.BatterySaver,
                iconTint = Color(0xFFFB7185),
                title = "Battery, Cache & Queue Controls",
                summary = "${settings.maxConcurrentUploads} worker${if (settings.maxConcurrentUploads > 1) "s" else ""} • ${settings.audioCacheMaxMb} MB cache",
                expanded = expandedSection == "battery",
                onToggle = { toggleSection("battery") },
            ) {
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
                }
            }
        }

        item(key = "classification") {
            SettingsAccordionCard(
                icon = Icons.Rounded.AutoAwesome,
                iconTint = Color(0xFF34D399),
                title = "Intelligent Classification",
                summary = classificationMode.label,
                expanded = expandedSection == "classification",
                onToggle = { toggleSection("classification") },
            ) {
                Text(
                    text = "Folder albums (Camera, Screenshots, WhatsApp, Telegram) use zero AI and zero extra battery. Optional smart category tagging never runs while scrolling or on low battery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IntelligentClassificationMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setIntelligentClassificationMode(mode.name) },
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

        item(key = "advanced") {
            SettingsAccordionCard(
                icon = Icons.Rounded.Key,
                iconTint = Color(0xFFFBBF24),
                title = "BYO Credentials & Actions",
                summary = if (settings.customGoogleClientId.isNotBlank()) "Custom Google key saved" else "Custom Google key, snapshot & scan",
                expanded = expandedSection == "advanced",
                onToggle = { toggleSection("advanced") },
            ) {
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
                    OutlinedButton(onClick = { viewModel.reopenWalkthrough() }) {
                        Text("Replay Setup Walkthrough")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsAccordionCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Color(0xFF2A2E37)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF181A1F)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Option 1 Clean Obsidian OLED tinted icon badge
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(iconTint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        color = Color(0xFF2A2E37),
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryStatusBadge(
    label: String,
    isReady: Boolean,
) {
    val tint = if (isReady) Color(0xFF5EEAD4) else Color(0xFFFBBF24)
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RecoveryStepRow(
    step: String,
    text: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFFA78BFA).copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = step,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFC4B5FD),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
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
