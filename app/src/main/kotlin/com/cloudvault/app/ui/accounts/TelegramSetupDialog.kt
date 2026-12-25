package com.cloudvault.app.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.remote.telegram.TelegramAuthState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelegramSetupDialog(
    onDismiss: () -> Unit,
    viewModel: TelegramAuthViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var apiIdInput by remember { mutableStateOf("") }
    var apiHashInput by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var vaultPassword by remember { mutableStateOf("") }
    var showGuide by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.startTdLib()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect Telegram Channel") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (val auth = state.authState) {
                    TelegramAuthState.NeedsApiKeys -> {
                        Text(
                            text = "Enter your Telegram API ID & Hash (saved encrypted via Android Keystore — no rebuild needed!):",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedTextField(
                            value = apiIdInput,
                            onValueChange = { apiIdInput = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Telegram API ID") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = apiHashInput,
                            onValueChange = { apiHashInput = it },
                            label = { Text("Telegram API Hash") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { viewModel.saveByoApiKeys(apiIdInput, apiHashInput) },
                            enabled = !state.isBusy && apiIdInput.isNotBlank() && apiHashInput.isNotBlank(),
                        ) {
                            Text("Save & Connect")
                        }
                        TelegramGuideCard()
                    }
                    TelegramAuthState.Uninitialized -> {
                        CircularProgressIndicator()
                        Text("Initializing TDLib...", style = MaterialTheme.typography.bodyMedium)
                    }
                    TelegramAuthState.WaitPhoneNumber -> {
                        Text("Step 1: Enter your Telegram phone number with country code.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone number (e.g. +15551234567)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { viewModel.submitPhone(phone) },
                            enabled = !state.isBusy && phone.isNotBlank(),
                        ) {
                            Text("Send Code")
                        }
                    }
                    is TelegramAuthState.WaitCode -> {
                        Text("Step 2: Check your Telegram app or SMS for the ${auth.lengthHint}-digit code.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = code,
                            onValueChange = { code = it },
                            label = { Text("Verification code (${auth.lengthHint} digits)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { viewModel.submitCode(code) },
                            enabled = !state.isBusy && code.isNotBlank(),
                        ) {
                            Text("Verify Code")
                        }
                    }
                    is TelegramAuthState.WaitPassword -> {
                        Text("Step 3: Enter your Telegram Two-Step Verification password.", style = MaterialTheme.typography.bodySmall)
                        if (auth.hint.isNotBlank()) {
                            Text("Hint: ${auth.hint}", style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("2FA Cloud Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { viewModel.submitPassword(password) },
                            enabled = !state.isBusy && password.isNotBlank(),
                        ) {
                            Text("Unlock")
                        }
                    }
                    is TelegramAuthState.Ready -> {
                        Text("Signed in as ${auth.displayName}", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = state.channelId?.let { "Active Vault Channel ID: $it" }
                                ?: "Creating private backup channel...",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (state.availableChannels.isNotEmpty()) {
                            Text(
                                text = "Or pick an existing private channel:",
                                style = MaterialTheme.typography.labelMedium,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.availableChannels.forEach { ch ->
                                    FilterChip(
                                        selected = ch.chatId == state.channelId,
                                        onClick = { viewModel.selectVaultChannel(ch) },
                                        label = { Text(ch.title) },
                                    )
                                }
                            }
                        }
                        Text(
                            text = "New phone? Restore previous backups (optional):",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        OutlinedTextField(
                            value = vaultPassword,
                            onValueChange = { vaultPassword = it },
                            label = { Text("Vault Password (6+ chars)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { viewModel.autoRestoreWithVaultPassword(vaultPassword) },
                            enabled = !state.isBusy && vaultPassword.length >= 6,
                        ) {
                            Text("Restore My Backups")
                        }
                    }
                    is TelegramAuthState.Error -> {
                        Text(auth.message, color = MaterialTheme.colorScheme.error)
                    }
                }

                if (state.authState !is TelegramAuthState.NeedsApiKeys) {
                    TextButton(onClick = { showGuide = !showGuide }) {
                        Text(if (showGuide) "Hide Setup Steps" else "Show Setup Steps")
                    }
                    if (showGuide) {
                        TelegramGuideCard()
                    }
                }

                state.statusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}
