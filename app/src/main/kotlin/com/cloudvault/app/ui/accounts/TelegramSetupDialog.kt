package com.cloudvault.app.ui.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.data.remote.telegram.TelegramAuthState

@Composable
fun TelegramSetupDialog(
    onDismiss: () -> Unit,
    viewModel: TelegramAuthViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.startTdLib()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Connect Telegram Channel") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (val auth = state.authState) {
                    TelegramAuthState.NeedsApiKeys -> {
                        Text(
                            text = "TELEGRAM_API_ID and TELEGRAM_API_HASH are not configured in local.properties. Add your keys from my.telegram.org and rebuild to enable live Telegram login.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    TelegramAuthState.Uninitialized -> {
                        CircularProgressIndicator()
                        Text("Initializing TDLib...", style = MaterialTheme.typography.bodyMedium)
                    }
                    TelegramAuthState.WaitPhoneNumber -> {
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
                            text = state.channelId?.let { "Private Backup Channel ID: $it" }
                                ?: "Creating private backup channel...",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    is TelegramAuthState.Error -> {
                        Text(auth.message, color = MaterialTheme.colorScheme.error)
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

