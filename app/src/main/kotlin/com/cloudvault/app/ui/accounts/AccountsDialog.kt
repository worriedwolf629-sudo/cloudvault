package com.cloudvault.app.ui.accounts

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.local.entity.BackendAccountEntity

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountsDialog(
    onDismiss: () -> Unit,
    onOpenTelegramSetup: () -> Unit,
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    var editingCapAccount by remember { mutableStateOf<BackendAccountEntity?>(null) }
    var showGuide by remember { mutableStateOf(false) }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (activity != null) {
            viewModel.onDriveConsentResult(
                activity = activity,
                data = result.data,
                approved = result.resultCode == Activity.RESULT_OK,
            )
        }
    }

    LaunchedEffect(state.pendingDriveConsent) {
        val pending = state.pendingDriveConsent
        if (pending != null) {
            consentLauncher.launch(
                IntentSenderRequest.Builder(pending.pendingIntent.intentSender).build(),
            )
        }
    }

    LaunchedEffect(state.statusMessage) {
        if (state.statusMessage?.contains("GOOGLE_WEB_CLIENT_ID") == true) {
            showGuide = true
        }
    }

    editingCapAccount?.let { target ->
        CapEditorDialog(
            account = target,
            onSaveGb = { capGb ->
                viewModel.updateCapGb(target, capGb)
                editingCapAccount = null
            },
            onDismiss = { editingCapAccount = null },
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage Storage Accounts") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (activity != null) {
                                viewModel.addGoogleDriveAccount(activity)
                            }
                        },
                        enabled = !state.isBusy && activity != null,
                    ) {
                        Text("+ Google Drive")
                    }
                    OutlinedButton(onClick = onOpenTelegramSetup) {
                        Text("+ Telegram")
                    }
                    OutlinedButton(
                        onClick = { viewModel.refreshAllQuotas() },
                        enabled = !state.isBusy,
                    ) {
                        Text("Sync Quotas")
                    }
                    TextButton(onClick = { showGuide = !showGuide }) {
                        Text(if (showGuide) "Hide Steps" else "How to Connect?")
                    }
                }

                state.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (showGuide) {
                        item {
                            GoogleDriveGuideCard()
                        }
                        item {
                            TelegramGuideCard()
                        }
                    }

                    if (state.accounts.isEmpty() && !showGuide) {
                        item {
                            Text(
                                text = "No accounts added yet. Tap '+ Google Drive', '+ Telegram', or 'How to Connect?' for step-by-step help.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    } else {
                        itemsIndexed(state.accounts, key = { _, item -> item.id }) { idx, account ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "#${idx + 1} ${account.displayName}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Text(
                                                text = "${account.backendType.name} • ${account.accountIdentifier}",
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                        Switch(
                                            checked = account.isEnabled,
                                            onCheckedChange = { viewModel.setAccountEnabled(account, it) },
                                        )
                                    }
                                    val capLabel = account.capBytes?.let {
                                        Formatter.formatFileSize(context, it)
                                    } ?: "Unlimited"
                                    Text(
                                        text = "Used: ${Formatter.formatFileSize(context, account.usedBytes)} • App: ${Formatter.formatFileSize(context, account.appUsedBytes)} • Cap: $capLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row {
                                            IconButton(
                                                onClick = { viewModel.movePriorityUp(account) },
                                                enabled = idx > 0,
                                            ) {
                                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move Up")
                                            }
                                            IconButton(
                                                onClick = { viewModel.movePriorityDown(account) },
                                                enabled = idx < state.accounts.lastIndex,
                                            ) {
                                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move Down")
                                            }
                                            TextButton(onClick = { editingCapAccount = account }) {
                                                Text("Set Cap")
                                            }
                                        }
                                        IconButton(onClick = { viewModel.removeAccount(account) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Remove")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
    )
}

@Composable
private fun CapEditorDialog(
    account: BackendAccountEntity,
    onSaveGb: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val currentGb = account.capBytes?.let { (it / (1024L * 1024L * 1024L)).toString() } ?: ""
    var input by remember(account.id) { mutableStateOf(currentGb) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Storage Cap for ${account.displayName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Default cap for Google Drive accounts is 14 GB. Leave blank for unlimited.")
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Cap in GB") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSaveGb(input.toLongOrNull()) }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
