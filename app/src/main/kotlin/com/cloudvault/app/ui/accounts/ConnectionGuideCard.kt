package com.cloudvault.app.ui.accounts

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloudvault.app.data.preferences.BackendPreferenceChoice

@Composable
fun SetupGuidesDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("How to Connect (Easy Steps)") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TelegramGuideCard()
                GoogleDriveGuideCard()
                GoogleRefreshKeyGuideCard()
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
fun BackendConnectionGuides(
    choice: BackendPreferenceChoice,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (choice == BackendPreferenceChoice.TELEGRAM || choice == BackendPreferenceChoice.BOTH) {
            TelegramGuideCard()
        }
        if (choice == BackendPreferenceChoice.GOOGLE_DRIVE || choice == BackendPreferenceChoice.BOTH) {
            GoogleDriveGuideCard()
            GoogleRefreshKeyGuideCard()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TelegramGuideCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps = listOf(
        "Log in with your phone number on Telegram's website.",
        "Open 'API development tools'. Name it CloudVault.",
        "Copy your API ID and API Hash.",
        "Tap Accounts -> + Telegram and paste both codes.",
        "Enter your phone, code, and pick or create a private channel!",
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                Text(
                    text = "Connect Telegram",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            steps.forEachIndexed { idx, step ->
                NumberedStepRow(idx + 1, step, MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary, MaterialTheme.colorScheme.onTertiaryContainer)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuideLinkButton("Log In", "https://my.telegram.org/auth") { url -> openUrl(context, url) }
                GuideLinkButton("Create App", "https://my.telegram.org/apps") { url -> openUrl(context, url) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoogleDriveGuideCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps = listOf(
        "Create a Google Cloud project named CloudVault.",
        "Turn ON 'Google Drive API'.",
        "Set up your app name under Google Auth -> Overview.",
        "Add your Gmail(s) under Audience -> Test users.",
        "Create Android (com.cloudvault.app) and Web keys, then tap + Google Drive!",
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Text(
                    text = "Connect Google Drive",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            steps.forEachIndexed { idx, step ->
                NumberedStepRow(idx + 1, step, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, MaterialTheme.colorScheme.onPrimaryContainer)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuideLinkButton("New Project", "https://console.cloud.google.com/projectcreate") { url -> openUrl(context, url) }
                GuideLinkButton("Enable Drive", "https://console.cloud.google.com/apis/library/drive.googleapis.com") { url -> openUrl(context, url) }
                GuideLinkButton("Test Users", "https://console.cloud.google.com/auth/audience") { url -> openUrl(context, url) }
                GuideLinkButton("Keys", "https://console.cloud.google.com/auth/clients") { url -> openUrl(context, url) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoogleRefreshKeyGuideCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps = listOf(
        "Add https://developers.google.com/oauthplayground to your Web key.",
        "Open Google Tool, tap the Gear icon, paste your Client ID & Secret.",
        "Paste scope: https://www.googleapis.com/auth/drive.file -> Authorize.",
        "Exchange code -> copy Refresh token -> tap + BYO Token!",
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    text = "Google Drive (Login Key)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            steps.forEachIndexed { idx, step ->
                NumberedStepRow(idx + 1, step, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.onSecondary, MaterialTheme.colorScheme.onSecondaryContainer)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuideLinkButton("Open Google Tool", "https://developers.google.com/oauthplayground/") { url -> openUrl(context, url) }
                GuideLinkButton("Open Keys", "https://console.cloud.google.com/auth/clients") { url -> openUrl(context, url) }
            }
        }
    }
}

@Composable
private fun GuideLinkButton(
    label: String,
    url: String,
    onOpen: (String) -> Unit,
) {
    OutlinedButton(onClick = { onOpen(url) }) {
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
        Text("  $label", style = MaterialTheme.typography.labelSmall)
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

@Composable
private fun NumberedStepRow(
    number: Int,
    text: String,
    badgeColor: Color,
    badgeTextColor: Color,
    textColor: Color,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(badgeColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeTextColor,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            modifier = Modifier.weight(1f),
        )
    }
}
