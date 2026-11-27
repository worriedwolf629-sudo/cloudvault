package com.cloudvault.app.ui.accounts

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cloudvault.app.data.preferences.BackendPreferenceChoice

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
        }
    }
}

@Composable
fun TelegramGuideCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps = listOf(
        "Visit my.telegram.org and sign in with your Telegram phone number.",
        "Open 'API development tools', create an app, and copy your API ID & API Hash.",
        "In this project's local.properties, set TELEGRAM_API_ID and TELEGRAM_API_HASH (or use an already-configured build).",
        "In Dashboard -> Accounts -> + Telegram, enter your phone number, SMS/Telegram code, and 2FA password.",
        "CloudVault automatically creates a private channel where your backups are stored safely!",
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Send,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "How to Connect Telegram",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            steps.forEachIndexed { idx, step ->
                NumberedStepRow(
                    number = idx + 1,
                    text = step,
                    badgeColor = MaterialTheme.colorScheme.primary,
                    badgeTextColor = MaterialTheme.colorScheme.onPrimary,
                    textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org")))
                    }
                },
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("  Open my.telegram.org")
            }
        }
    }
}

@Composable
fun GoogleDriveGuideCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val steps = listOf(
        "Open Google Cloud Console -> APIs & Services -> Enable 'Google Drive API'.",
        "Go to Google Auth platform -> Clients -> Create an Android OAuth client (package: com.cloudvault.app + your SHA-1).",
        "Create a Web application OAuth client and copy its Client ID (ends with .apps.googleusercontent.com).",
        "Paste that Web Client ID into 'Advanced: Use My Own Google Key' (or GOOGLE_WEB_CLIENT_ID in local.properties).",
        "Tap Dashboard -> Accounts -> + Google Drive, pick any Google account on your phone, and allow the drive.file permission!",
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudQueue,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    text = "How to Connect Google Drive (Multi-Account)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            steps.forEachIndexed { idx, step ->
                NumberedStepRow(
                    number = idx + 1,
                    text = step,
                    badgeColor = MaterialTheme.colorScheme.secondary,
                    badgeTextColor = MaterialTheme.colorScheme.onSecondary,
                    textColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://console.cloud.google.com/auth/clients")),
                        )
                    }
                },
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("  Open Google Cloud Console")
            }
        }
    }
}

@Composable
private fun NumberedStepRow(
    number: Int,
    text: String,
    badgeColor: androidx.compose.ui.graphics.Color,
    badgeTextColor: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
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

