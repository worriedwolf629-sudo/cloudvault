package com.cloudvault.app.ui.accounts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudvault.app.R
import com.cloudvault.app.data.preferences.BackendPreferenceChoice
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.ui.settings.SettingsViewModel
import org.json.JSONObject

private enum class OnboardingWizardTarget {
    CHOOSER,
    TELEGRAM,
    GOOGLE_DRIVE,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SetupGuidesDialog(
    onDismiss: () -> Unit,
    onOpenTelegramConnect: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    accountsViewModel: AccountsViewModel = hiltViewModel(),
    telegramAuthViewModel: TelegramAuthViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val accountsState by accountsViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val telegramAccounts = accountsState.accounts.filter { it.backendType == BackendType.TELEGRAM && it.isAuthenticated }
    val driveAccounts = accountsState.accounts.filter { it.backendType == BackendType.GOOGLE_DRIVE && it.isAuthenticated }
    val drivePool = accountsState.drivePoolSummary
    val savedClientId = settingsState.userSettings.customGoogleClientId

    var activeTarget by remember { mutableStateOf(OnboardingWizardTarget.CHOOSER) }
    var telegramStep by remember { mutableIntStateOf(1) }
    var driveStep by remember { mutableIntStateOf(1) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(min = 320.dp, max = 720.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (activeTarget) {
                    OnboardingWizardTarget.CHOOSER -> {
                        ProviderChooserContent(
                            telegramConnectedCount = telegramAccounts.size,
                            driveConnectedCount = driveAccounts.size,
                            driveFreeBytes = drivePool.freeBytes,
                            hasSavedGoogleClient = savedClientId.isNotBlank(),
                            onOpenTelegramWizard = {
                                telegramStep = 1
                                toastMsg = null
                                activeTarget = OnboardingWizardTarget.TELEGRAM
                            },
                            onOpenDriveWizard = {
                                driveStep = 1
                                toastMsg = null
                                activeTarget = OnboardingWizardTarget.GOOGLE_DRIVE
                            },
                            onQuickLinkDrive = {
                                driveStep = 6
                                toastMsg = null
                                activeTarget = OnboardingWizardTarget.GOOGLE_DRIVE
                            },
                            onDismiss = onDismiss,
                        )
                    }
                    OnboardingWizardTarget.TELEGRAM -> {
                        TelegramOnboardingWizard(
                            step = telegramStep,
                            isConnected = telegramAccounts.isNotEmpty(),
                            feedback = toastMsg,
                            onStepChange = {
                                toastMsg = null
                                telegramStep = it
                            },
                            onBackToChooser = {
                                toastMsg = null
                                activeTarget = OnboardingWizardTarget.CHOOSER
                            },
                            onSaveApiKeys = { idStr, hashStr ->
                                telegramAuthViewModel.saveByoApiKeys(idStr, hashStr)
                                toastMsg = "API keys saved encrypted! Continue to Step 4 to sign in."
                                telegramStep = 4
                            },
                            onOpenTelegramLogin = {
                                onDismiss()
                                onOpenTelegramConnect()
                            },
                            onFinish = onDismiss,
                        )
                    }
                    OnboardingWizardTarget.GOOGLE_DRIVE -> {
                        GoogleDriveOnboardingWizard(
                            step = driveStep,
                            savedClientId = savedClientId,
                            driveAccountsCount = driveAccounts.size,
                            driveFreeBytes = drivePool.freeBytes,
                            driveCapBytes = drivePool.effectiveCapBytes,
                            feedback = toastMsg,
                            onStepChange = {
                                toastMsg = null
                                driveStep = it
                            },
                            onBackToChooser = {
                                toastMsg = null
                                activeTarget = OnboardingWizardTarget.CHOOSER
                            },
                            onSaveOAuthClient = { clientId, clientSecret ->
                                settingsViewModel.setCustomGoogleCredentials(clientId, clientSecret)
                                toastMsg = "Google OAuth client saved encrypted! Now link your Gmail account(s)."
                                driveStep = 6
                            },
                            onOpenAccounts = {
                                onDismiss()
                                onOpenAccounts()
                            },
                            onCopied = { label -> toastMsg = "Copied $label!" },
                            onFinish = onDismiss,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderChooserContent(
    telegramConnectedCount: Int,
    driveConnectedCount: Int,
    driveFreeBytes: Long,
    hasSavedGoogleClient: Boolean,
    onOpenTelegramWizard: () -> Unit,
    onOpenDriveWizard: () -> Unit,
    onQuickLinkDrive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Connect Cloud Storage",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Choose a provider to start a guided step-by-step connection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Card 1: Telegram Unlimited Vault
        ProviderOptionCard(
            title = "Telegram Unlimited Vault",
            badge = "Unlimited · Up to 2GB/file",
            description = "Connect your personal Telegram account via MTProto to store large videos, RAW files, and overflow media in a private vault channel.",
            statusText = if (telegramConnectedCount > 0) "Connected ($telegramConnectedCount vault)" else "Not Connected",
            isConnected = telegramConnectedCount > 0,
            icon = { Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer) },
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = onOpenTelegramWizard,
        )

        // Card 2: Google Drive Storage Pool
        val driveStatus = if (driveConnectedCount > 0) {
            "$driveConnectedCount Account(s) Linked · ${Formatter.formatFileSize(context, driveFreeBytes)} Free"
        } else {
            "Not Connected"
        }
        ProviderOptionCard(
            title = "Google Drive Storage Pool",
            badge = "Fast Streaming · 13GB cap / 15GB account",
            description = "Link one or multiple Google Drive accounts using your own OAuth client to pool storage with automatic 13 GB safety caps.",
            statusText = driveStatus,
            isConnected = driveConnectedCount > 0,
            icon = { Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer) },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            onClick = onOpenDriveWizard,
        )

        if (hasSavedGoogleClient) {
            OutlinedButton(
                onClick = onQuickLinkDrive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("+ Link Another Gmail Account (OAuth Ready)")
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    }
}

@Composable
private fun ProviderOptionCard(
    title: String,
    badge: String,
    description: String,
    statusText: String,
    isConnected: Boolean,
    icon: @Composable () -> Unit,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        shape = RoundedCornerShape(16.dp),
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    icon()
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(text = badge, background = contentColor.copy(alpha = 0.14f), foreground = contentColor)
                StatusChip(
                    text = statusText,
                    background = if (isConnected) Color(0xFF1E7E34) else contentColor.copy(alpha = 0.22f),
                    foreground = if (isConnected) Color.White else contentColor,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor.copy(alpha = 0.90f),
            )
            Text(
                text = "Tap to start guided setup →",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun StatusChip(text: String, background: Color, foreground: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WizardHeader(
    title: String,
    step: Int,
    totalSteps: Int,
    onStepClick: (Int) -> Unit,
    onBack: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    text = "Step $step of $totalSteps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        LinearProgressIndicator(
            progress = { step.toFloat() / totalSteps.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            for (s in 1..totalSteps) {
                val active = s == step
                val done = s < step
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                active -> MaterialTheme.colorScheme.primary
                                done -> MaterialTheme.colorScheme.secondaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        )
                        .clickable { onStepClick(s) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = s.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            active -> MaterialTheme.colorScheme.onPrimary
                            done -> MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TelegramOnboardingWizard(
    step: Int,
    isConnected: Boolean,
    feedback: String?,
    onStepChange: (Int) -> Unit,
    onBackToChooser: () -> Unit,
    onSaveApiKeys: (apiId: String, apiHash: String) -> Unit,
    onOpenTelegramLogin: () -> Unit,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    var verifiedStep1 by remember { mutableStateOf(false) }
    var apiIdInput by remember { mutableStateOf("") }
    var apiHashInput by remember { mutableStateOf("") }
    var hideHash by remember { mutableStateOf(true) }

    val validApiId = apiIdInput.isNotBlank() && apiIdInput.all { it.isDigit() }
    val validApiHash = Regex("^[a-fA-F0-9]{32}$").matches(apiHashInput.trim())

    WizardHeader(
        title = "Connect Telegram Unlimited Vault",
        step = step,
        totalSteps = 5,
        onStepClick = onStepChange,
        onBack = { if (step <= 1) onBackToChooser() else onStepChange(step - 1) },
    )

    feedback?.let {
        StatusChip(text = it, background = MaterialTheme.colorScheme.secondaryContainer, foreground = MaterialTheme.colorScheme.onSecondaryContainer)
    }

    when (step) {
        1 -> {
            AnnotatedScreenshotCard(
                resId = R.drawable.guide_telegram_step1_login,
                caption = "Real screenshot · my.telegram.org (tap to zoom)",
                contentDescription = "Screenshot of my.telegram.org login highlighting country, phone number, and Next button",
            )
            Text("Sign In to Telegram Core", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "Open my.telegram.org in a new tab.",
                    "Enter your Telegram phone number with country code (e.g. +91...).",
                    "Copy the login code sent inside your official Telegram app (not SMS).",
                ),
            )
            GuideLinkButton("Open my.telegram.org", "https://my.telegram.org") { openUrl(context, it) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { verifiedStep1 = !verifiedStep1 },
            ) {
                Checkbox(checked = verifiedStep1, onCheckedChange = { verifiedStep1 = it })
                Text("I am signed in and see 'API development tools'.", style = MaterialTheme.typography.bodySmall)
            }
            WizardFooter(onBack = onBackToChooser, backLabel = "Providers", onNext = { onStepChange(2) }, nextEnabled = true)
        }
        2 -> {
            MiniMockupCard(
                header = "my.telegram.org/apps (diagram preview)",
                lines = listOf("App title: MyCloudGallery", "Short name: mygallery · Platform: Other"),
                highlightLabel = "App api_id & App api_hash",
                note = "Diagram preview — this page appears after signing in with your Telegram account.",
            )
            Text("Create Your Personal API App", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "Click 'API development tools' on Telegram Core.",
                    "Enter App title (e.g. MyCloudGallery) and Short name (e.g. mygallery).",
                    "Choose Platform: 'Web' or 'Other' and tap Create application.",
                    "Telegram allows one API ID per phone number — if you already made one, your keys appear automatically.",
                ),
            )
            GuideLinkButton("Open API Development Tools", "https://my.telegram.org/apps") { openUrl(context, it) }
            WizardFooter(onBack = { onStepChange(1) }, onNext = { onStepChange(3) })
        }
        3 -> {
            Text("Enter API ID & API Hash", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "Credentials are encrypted via Android Keystore on your phone and never shared externally.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = apiIdInput,
                onValueChange = { apiIdInput = it.filter { ch -> ch.isDigit() } },
                label = { Text("App api_id (digits only)") },
                placeholder = { Text("e.g. 12345678") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = apiIdInput.isNotEmpty() && !validApiId,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = apiHashInput,
                onValueChange = { apiHashInput = it.trim() },
                label = { Text("App api_hash (32 hex characters)") },
                placeholder = { Text("32-character hex string") },
                visualTransformation = if (hideHash) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = {
                    IconButton(onClick = { hideHash = !hideHash }) {
                        Icon(if (hideHash) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = "Toggle visibility")
                    }
                },
                isError = apiHashInput.isNotEmpty() && !validApiHash,
                supportingText = {
                    if (apiHashInput.isNotEmpty() && !validApiHash) {
                        Text("Must be exactly 32 hexadecimal characters (0–9, a–f).")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { onSaveApiKeys(apiIdInput, apiHashInput) },
                enabled = validApiId && validApiHash,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Validate & Save Keys")
            }
            WizardFooter(onBack = { onStepChange(2) }, onNext = { onStepChange(4) }, nextLabel = "Skip to Step 4")
        }
        4 -> {
            Text("Sign In to Your Telegram Session", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            StatusChip(
                text = if (isConnected) "Connected to Telegram ✓" else "Not connected yet",
                background = if (isConnected) Color(0xFF1E7E34) else MaterialTheme.colorScheme.surfaceVariant,
                foreground = if (isConnected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WizardBulletList(
                listOf(
                    "Tap the button below to open Phone + OTP sign-in right inside CloudVault.",
                    "Enter your phone number, the OTP code, and your 2FA Cloud Password if enabled.",
                    "All uploads stay encrypted (AES-256-GCM) with hidden filenames.",
                ),
            )
            Button(onClick = onOpenTelegramLogin, modifier = Modifier.fillMaxWidth()) {
                Text("Open Telegram Phone + OTP Login")
            }
            WizardFooter(onBack = { onStepChange(3) }, onNext = { onStepChange(5) })
        }
        5 -> {
            Text("Select or Create Your Private Vault Channel", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "CloudVault keeps your normal chats clean by creating/reusing a private 'CloudVault Backup' channel.",
                    "On a new phone, Phone + OTP + your Vault Password automatically finds this channel and restores backed-up files.",
                    "Telegram stays permanently unlimited (no 13 GB cap).",
                ),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenTelegramLogin) {
                    Text("Manage / Pick Vault Channel")
                }
                OutlinedButton(onClick = onFinish) {
                    Text("Done")
                }
            }
            WizardFooter(onBack = { onStepChange(4) }, onNext = onFinish, nextLabel = "Finish")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoogleDriveOnboardingWizard(
    step: Int,
    savedClientId: String,
    driveAccountsCount: Int,
    driveFreeBytes: Long,
    driveCapBytes: Long,
    feedback: String?,
    onStepChange: (Int) -> Unit,
    onBackToChooser: () -> Unit,
    onSaveOAuthClient: (clientId: String, clientSecret: String) -> Unit,
    onOpenAccounts: () -> Unit,
    onCopied: (String) -> Unit,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    var clientIdInput by remember(savedClientId) { mutableStateOf(savedClientId) }
    var clientSecretInput by remember { mutableStateOf("") }
    var hideSecret by remember { mutableStateOf(true) }

    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val obj = JSONObject(raw)
                val section = obj.optJSONObject("web") ?: obj.optJSONObject("installed") ?: obj
                val parsedId = section.optString("client_id", "")
                val parsedSecret = section.optString("client_secret", "")
                if (parsedId.isNotBlank()) clientIdInput = parsedId
                if (parsedSecret.isNotBlank()) clientSecretInput = parsedSecret
                onCopied("JSON auto-fill loaded")
            }
        }
    }

    val validClientId = clientIdInput.trim().endsWith(".apps.googleusercontent.com")

    WizardHeader(
        title = "Connect Google Drive Storage Pool",
        step = step,
        totalSteps = 6,
        onStepClick = onStepChange,
        onBack = { if (step <= 1) onBackToChooser() else onStepChange(step - 1) },
    )

    if (savedClientId.isNotBlank() && step < 6) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onStepChange(6) },
        ) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF1E7E34), modifier = Modifier.size(18.dp))
                Text(
                    text = "OAuth Client already saved — tap to skip straight to Step 6 to link another Gmail account.",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }

    feedback?.let {
        StatusChip(text = it, background = MaterialTheme.colorScheme.secondaryContainer, foreground = MaterialTheme.colorScheme.onSecondaryContainer)
    }

    when (step) {
        1 -> {
            AnnotatedScreenshotCard(
                resId = R.drawable.guide_gdrive_step1_project,
                caption = "Real screenshot · Google Cloud Console (personal info hidden · tap to zoom)",
                contentDescription = "Screenshot of Google Cloud Console highlighting the project dropdown button",
            )
            Text("Create a Google Cloud Project", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "Open Google Cloud Console below.",
                    "Tap the project dropdown in the top bar → 'New Project'.",
                    "Name it 'CloudVault', tap Create, and select it.",
                ),
            )
            GuideLinkButton("Open Google Cloud Console", "https://console.cloud.google.com/projectcreate") { openUrl(context, it) }
            WizardFooter(onBack = onBackToChooser, backLabel = "Providers", onNext = { onStepChange(2) })
        }
        2 -> {
            AnnotatedScreenshotCard(
                resId = R.drawable.guide_gdrive_step2_enable,
                caption = "Real screenshot · Google Drive API Library (tap to zoom)",
                contentDescription = "Screenshot of Google Drive API Library highlighting the Enable button",
            )
            Text("Enable the Google Drive API", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "Open the Google Drive API library page for your new project.",
                    "Click the blue 'Enable' button and wait until it turns into 'Manage'.",
                ),
            )
            GuideLinkButton("Enable Google Drive API", "https://console.cloud.google.com/apis/library/drive.googleapis.com") { openUrl(context, it) }
            WizardFooter(onBack = { onStepChange(1) }, onNext = { onStepChange(3) })
        }
        3 -> {
            AnnotatedScreenshotCard(
                resId = R.drawable.guide_gdrive_step3_auth,
                caption = "Real screenshot · Google Auth Platform (personal info hidden · tap to zoom)",
                contentDescription = "Screenshot of Google Auth Platform highlighting the menu button for Data Access and Audience",
            )
            Text("Set Up Google Auth Platform & Scopes", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "Open Overview → Get Started (avoid words like 'Google' or 'Drive' in the app name).",
                    "Under Data Access, add the scope below (tap to copy).",
                    "Under Audience → Test users, add EVERY Gmail address you plan to pool.",
                ),
            )
            CopyPill("https://www.googleapis.com/auth/drive.file", "recommended scope") {
                copyToClipboard(context, "Scope", "https://www.googleapis.com/auth/drive.file")
                onCopied("scope")
            }
            CopyPill("https://www.googleapis.com/auth/drive", "full Drive scope (optional)") {
                copyToClipboard(context, "Scope", "https://www.googleapis.com/auth/drive")
                onCopied("scope")
            }
            GuideLinkButton("Open Google Auth Platform", "https://console.cloud.google.com/auth/overview") { openUrl(context, it) }
            WizardFooter(onBack = { onStepChange(2) }, onNext = { onStepChange(4) })
        }
        4 -> {
            AnnotatedScreenshotCard(
                resId = R.drawable.guide_gdrive_step4_client,
                caption = "Real screenshot · OAuth Overview (tap to zoom)",
                contentDescription = "Screenshot of OAuth Overview highlighting the Create OAuth client button",
            )
            Text("Create Android & Web OAuth Clients", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            WizardBulletList(
                listOf(
                    "Create an 'Android' OAuth client using package name com.cloudvault.app and your keystore SHA-1.",
                    "Create a 'Web application' OAuth client and immediately copy its Client ID (and Secret if using BYO refresh tokens).",
                    "Tip: For CloudVault's desktop web companion, add http://127.0.0.1:8765/api/auth/google/callback as a Redirect URI.",
                ),
            )
            CopyPill("com.cloudvault.app", "package name") {
                copyToClipboard(context, "Package Name", "com.cloudvault.app")
                onCopied("package name")
            }
            GuideLinkButton("Open OAuth Clients Page", "https://console.cloud.google.com/auth/clients") { openUrl(context, it) }
            WizardFooter(onBack = { onStepChange(3) }, onNext = { onStepChange(5) })
        }
        5 -> {
            Text("Save Your OAuth Client Credentials", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = "You only do this once — this single client pools all your Gmail / Google Drive accounts with a 13 GB safety cap each.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = { jsonPicker.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Quick Auto-Fill: Upload Google OAuth JSON")
            }
            OutlinedTextField(
                value = clientIdInput,
                onValueChange = { clientIdInput = it.trim() },
                label = { Text("Google Web Client ID") },
                placeholder = { Text("xxxx.apps.googleusercontent.com") },
                isError = clientIdInput.isNotEmpty() && !validClientId,
                supportingText = {
                    if (clientIdInput.isNotEmpty() && !validClientId) {
                        Text("Must end with .apps.googleusercontent.com")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = clientSecretInput,
                onValueChange = { clientSecretInput = it },
                label = { Text("Google Client Secret (optional for Android)") },
                placeholder = { Text("GOCSPX-...") },
                visualTransformation = if (hideSecret) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = {
                    IconButton(onClick = { hideSecret = !hideSecret }) {
                        Icon(if (hideSecret) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = "Toggle visibility")
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Safety cap: 13 GB per account (leaves 2 GB free on 15 GB Gmail accounts; 10 accounts = 130 GB usable).",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { onSaveOAuthClient(clientIdInput, clientSecretInput) },
                enabled = validClientId,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save OAuth Client")
            }
            WizardFooter(onBack = { onStepChange(4) }, onNext = { onStepChange(6) }, nextLabel = "Skip to Step 6")
        }
        6 -> {
            Text("Link Your Google Drive Accounts to the Pool", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            StatusChip(
                text = if (driveAccountsCount > 0) {
                    "$driveAccountsCount Account(s) · ${Formatter.formatFileSize(context, driveFreeBytes)} Free / ${Formatter.formatFileSize(context, driveCapBytes)} Cap"
                } else {
                    "No Google Drive accounts linked yet"
                },
                background = if (driveAccountsCount > 0) Color(0xFF1E7E34) else MaterialTheme.colorScheme.surfaceVariant,
                foreground = if (driveAccountsCount > 0) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WizardBulletList(
                listOf(
                    "Tap '+ Link Google Account' below and pick any Gmail account on your phone.",
                    "If Google says 'Google hasn't verified this app', tap Advanced → Continue (normal for your personal OAuth client).",
                    "Repeat to pool multiple accounts — CloudVault picks the least-used Drive and skips full 13 GB accounts automatically.",
                ),
            )
            Button(onClick = onOpenAccounts, modifier = Modifier.fillMaxWidth()) {
                Text("+ Link Google Account")
            }
            WizardFooter(onBack = { onStepChange(5) }, onNext = onFinish, nextLabel = "Done")
        }
    }
}

@Composable
private fun AnnotatedScreenshotCard(
    @DrawableRes resId: Int,
    caption: String,
    contentDescription: String,
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0E171E))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable { expanded = true },
    ) {
        Image(
            painter = painterResource(id = resId),
            contentDescription = contentDescription,
            contentScale = ContentScale.FillWidth,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.92f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ZoomIn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (expanded) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.95f))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.4f
                                }
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            offset = if (newScale > 1.01f) offset + pan else Offset.Zero
                        }
                    },
            ) {
                Image(
                    painter = painterResource(id = resId),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        },
                )
                IconButton(
                    onClick = { expanded = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close zoom", tint = Color.White)
                }
                Text(
                    text = "Pinch or double-tap to zoom · $caption",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun MiniMockupCard(
    header: String,
    lines: List<String>,
    highlightLabel: String,
    note: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFE57373)))
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFFFD54F)))
            Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF81C784)))
            Spacer(Modifier.width(4.dp))
            Text(header, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        lines.forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(highlightLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        note?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f))
        }
    }
}

@Composable
private fun WizardBulletList(items: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEachIndexed { idx, line ->
            NumberedStepRow(
                number = idx + 1,
                text = line,
                badgeColor = MaterialTheme.colorScheme.primary,
                badgeTextColor = MaterialTheme.colorScheme.onPrimary,
                textColor = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun CopyPill(value: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun WizardFooter(
    onBack: () -> Unit,
    backLabel: String = "Back",
    onNext: () -> Unit,
    nextLabel: String = "Next",
    nextEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(onClick = onBack) {
            Text(backLabel)
        }
        Button(onClick = onNext, enabled = nextEnabled) {
            Text(nextLabel)
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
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

private fun openUrl(context: Context, url: String) {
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
