package com.cloudvault.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import com.cloudvault.app.data.backup.MetadataSnapshotManager
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.preferences.UserSettings
import com.cloudvault.app.data.remote.drive.GoogleDriveAuthManager
import com.cloudvault.app.data.security.PayloadKeyStore
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.router.FolderRouteResolver
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.domain.upload.UploadSchedulePolicy
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val userSettings: UserSettings = UserSettings(),
    val folderRoutes: List<FolderRouteEntity> = emptyList(),
    val statusMessage: String? = null,
    val recoveryKeyB64: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferences: AppPreferences,
    private val folderRouteDao: FolderRouteDao,
    private val folderRouteResolver: FolderRouteResolver,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val uploadScheduler: UploadScheduler,
    private val driveAuthManager: GoogleDriveAuthManager,
    private val payloadKeyStore: PayloadKeyStore,
    private val metadataSnapshotManager: MetadataSnapshotManager,
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)
    private val recoveryKey = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            folderRouteDao.insertAllIgnore(folderRouteResolver.defaultRoutes())
            appPreferences.setEncryptionPlaceholderEnabled(true)
            payloadKeyStore.getOrCreateDek()
        }
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        appPreferences.settings,
        folderRouteDao.observeAll(),
        message,
        recoveryKey,
    ) { settings, routes, msg, recKey ->
        SettingsUiState(
            userSettings = settings,
            folderRoutes = routes,
            statusMessage = msg,
            recoveryKeyB64 = recKey,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun setRoutingStrategy(strategy: RoutingStrategy) {
        viewModelScope.launch { appPreferences.setRoutingStrategy(strategy) }
    }

    fun setTieredThresholdMb(mb: Int) {
        viewModelScope.launch { appPreferences.setTieredThresholdMb(mb) }
    }

    fun setDriveOverflowPercent(percent: Int) {
        viewModelScope.launch { appPreferences.setDriveOverflowPercent(percent) }
    }

    fun setMaxConcurrentUploads(count: Int) {
        viewModelScope.launch { appPreferences.setMaxConcurrentUploads(count) }
    }

    fun setUploadThumbnailsToCloud(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setUploadThumbnailsToCloud(enabled) }
    }

    fun setAutoSnapshotEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setAutoSnapshotEnabled(enabled) }
    }

    fun setAutoQueueNewFiles(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setAutoQueueNewFiles(enabled)
            message.value = if (enabled) {
                "New phone files will be auto-added to the upload queue."
            } else {
                "Auto-queue OFF — files stay in Gallery until you choose Telegram or Google Drive."
            }
        }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setWifiOnly(enabled)
            uploadScheduler.enqueueUploads()
        }
    }

    fun setChargingOnly(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setChargingOnly(enabled)
            uploadScheduler.enqueueUploads()
        }
    }

    fun setPauseAllUploads(paused: Boolean) {
        viewModelScope.launch {
            appPreferences.setPauseAllUploads(paused)
            if (paused) {
                uploadScheduler.cancelScheduledUploads()
            } else {
                uploadScheduler.enqueueUploads()
            }
        }
    }

    fun setUploadScheduleMode(mode: UploadScheduleMode) {
        viewModelScope.launch {
            appPreferences.setUploadScheduleMode(mode)
            when (mode) {
                UploadScheduleMode.MANUAL_ONLY -> {
                    uploadScheduler.cancelScheduledUploads()
                    message.value = "Manual only: new files wait in queue until you tap Upload Now."
                }
                UploadScheduleMode.NIGHT_ONLY -> {
                    uploadScheduler.enqueueUploads(replaceExisting = true)
                    val s = uiState.value.userSettings
                    message.value = "Scheduled uploads set (${UploadSchedulePolicy.formatWindow(s.uploadWindowStartHour, s.uploadWindowEndHour)})."
                }
                UploadScheduleMode.ALWAYS -> {
                    uploadScheduler.enqueueUploads(replaceExisting = true)
                    message.value = "Always auto-upload enabled (follows Wi-Fi / charging rules)."
                }
            }
        }
    }

    fun setUploadWindow(startHour: Int, endHour: Int) {
        viewModelScope.launch {
            val s = ((startHour % 24) + 24) % 24
            val e = ((endHour % 24) + 24) % 24
            appPreferences.setUploadWindow(s, e)
            uploadScheduler.enqueueUploads(replaceExisting = true)
        }
    }

    fun setStrictDeleteVerification(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setStrictDeleteVerification(enabled) }
    }

    fun setEncryptionEnabled(enabled: Boolean) {
        viewModelScope.launch {
            appPreferences.setEncryptionPlaceholderEnabled(true)
            payloadKeyStore.getOrCreateDek()
            message.value = "Encryption is always on — Telegram and Drive cannot read your files."
        }
    }

    fun revealRecoveryKey() {
        viewModelScope.launch {
            recoveryKey.value = payloadKeyStore.exportDekBase64()
        }
    }

    fun hideRecoveryKey() {
        recoveryKey.value = null
    }

    fun importRecoveryKey(b64: String) {
        viewModelScope.launch {
            runCatching {
                payloadKeyStore.importDekBase64(b64)
            }.onSuccess {
                recoveryKey.value = null
                message.value = "Recovery key restored and saved in Android Keystore."
            }.onFailure { err ->
                message.value = "Invalid recovery key: ${err.message}"
            }
        }
    }

    fun setEncryptionPassphrase(passphrase: String) {
        viewModelScope.launch {
            runCatching {
                val saltB64 = payloadKeyStore.deriveAndSaveFromPassphrase(passphrase)
                appPreferences.setVaultKdfSaltB64(saltB64)
            }.onSuccess {
                recoveryKey.value = null
                message.value = "Vault Password saved! Remember it — it lets you restore on a new phone after Phone + OTP login."
            }.onFailure { err ->
                message.value = err.message
            }
        }
    }

    fun setCustomGoogleCredentials(clientId: String, clientSecret: String) {
        viewModelScope.launch {
            appPreferences.setCustomGoogleClientId(clientId)
            if (clientSecret.isNotBlank()) {
                driveAuthManager.saveByoClientSecret(clientSecret)
            }
            message.value = "Google OAuth settings saved securely."
        }
    }

    fun exportEncryptedSnapshot() {
        viewModelScope.launch {
            val res = metadataSnapshotManager.uploadEncryptedSnapshotToCloud()
            message.value = res.fold(
                onSuccess = { ref -> "Encrypted DB snapshot uploaded ($ref)" },
                onFailure = { err -> "Snapshot export failed: ${err.message}" },
            )
        }
    }

    fun saveSnapshotToUri(destinationUri: Uri) {
        viewModelScope.launch {
            runCatching {
                val file = metadataSnapshotManager.exportEncryptedSnapshotFile().getOrThrow()
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    file.inputStream().use { inp -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Cannot open destination file")
            }.onSuccess {
                message.value = "Encrypted backup file saved! Keep it safe alongside your Recovery Key."
            }.onFailure { err ->
                message.value = "Could not save backup file: ${err.message}"
            }
        }
    }

    fun restoreFromSnapshotUri(sourceUri: Uri) {
        viewModelScope.launch {
            val tempFile = File.createTempFile("cv_restore_", ".enc.json", context.cacheDir)
            try {
                context.contentResolver.openInputStream(sourceUri)?.use { inp ->
                    tempFile.outputStream().use { out -> inp.copyTo(out) }
                } ?: throw IllegalStateException("Cannot read selected backup file")

                val res = metadataSnapshotManager.restoreFromEncryptedFile(tempFile, onlyUploaded = true)
                message.value = res.fold(
                    onSuccess = { summary ->
                        buildString {
                            append("Restored ${summary.restoredCount} backed-up file(s) to Gallery!")
                            if (summary.skippedUnbackedCount > 0) {
                                append(" Skipped ${summary.skippedUnbackedCount} un-uploaded file(s).")
                            }
                            if (summary.skippedDuplicateCount > 0) {
                                append(" Skipped ${summary.skippedDuplicateCount} already in Gallery.")
                            }
                        }
                    },
                    onFailure = { err ->
                        "Restore failed (make sure you entered the right Recovery Key first): ${err.message}"
                    },
                )
            } catch (err: Throwable) {
                message.value = "Restore failed: ${err.message}"
            } finally {
                tempFile.delete()
            }
        }
    }

    fun setFolderRouteBackend(route: FolderRouteEntity, backendType: BackendType?) {
        viewModelScope.launch {
            folderRouteDao.upsert(route.copy(preferredBackendType = backendType))
        }
    }

    fun setFolderRouteEnabled(route: FolderRouteEntity, enabled: Boolean) {
        viewModelScope.launch {
            folderRouteDao.upsert(route.copy(isEnabled = enabled))
        }
    }

    fun addFolderRoute(folderKeyword: String, backendType: BackendType?) {
        val clean = folderKeyword.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            folderRouteDao.upsert(
                FolderRouteEntity(
                    folderKey = clean.lowercase(),
                    displayName = clean,
                    preferredBackendType = backendType,
                    isEnabled = true,
                ),
            )
        }
    }

    fun triggerMediaScan() {
        mediaStoreObserverManager.triggerImmediateScan()
    }

    fun reopenWalkthrough() {
        viewModelScope.launch { appPreferences.setOnboardingCompleted(false) }
    }
}
