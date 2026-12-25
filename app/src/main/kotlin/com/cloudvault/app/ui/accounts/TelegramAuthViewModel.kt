package com.cloudvault.app.ui.accounts

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.backup.MetadataSnapshotManager
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.remote.telegram.TdLibClientManager
import com.cloudvault.app.data.remote.telegram.TelegramAuthState
import com.cloudvault.app.data.remote.telegram.TelegramChannelInfo
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class TelegramSetupUiState(
    val authState: TelegramAuthState = TelegramAuthState.Uninitialized,
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val channelId: Long? = null,
    val availableChannels: List<TelegramChannelInfo> = emptyList(),
)

@HiltViewModel
class TelegramAuthViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tdLib: TdLibClientManager,
    private val backendAccountDao: BackendAccountDao,
    private val metadataSnapshotManager: MetadataSnapshotManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TelegramSetupUiState())
    val uiState: StateFlow<TelegramSetupUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            tdLib.authState.collect { auth ->
                _uiState.update { it.copy(authState = auth) }
                if (auth is TelegramAuthState.Ready) {
                    ensureTelegramAccountAndChannel(auth)
                    loadExistingChannels()
                }
            }
        }
    }

    fun startTdLib() {
        tdLib.ensureStarted()
    }

    fun saveByoApiKeys(apiIdRaw: String, apiHash: String) {
        val apiId = apiIdRaw.trim().toIntOrNull()
        if (apiId == null || apiId <= 0 || apiHash.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Enter a valid numeric API ID and non-empty API Hash.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = null) }
            runCatching {
                tdLib.saveCustomApiCredentials(apiId, apiHash)
                tdLib.ensureStarted()
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, statusMessage = err.message) }
            }.onSuccess {
                _uiState.update { it.copy(isBusy = false, statusMessage = "API credentials saved (encrypted). Connecting...") }
            }
        }
    }

    fun submitPhone(phone: String) {
        if (phone.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = null) }
            val res = tdLib.submitPhoneNumber(phone)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = res.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun submitCode(code: String) {
        if (code.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = null) }
            val res = tdLib.submitAuthCode(code)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = res.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun submitPassword(password: String) {
        if (password.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = null) }
            val res = tdLib.submitPassword(password)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = res.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun selectVaultChannel(channel: TelegramChannelInfo) {
        viewModelScope.launch {
            val existing = backendAccountDao.getByType(BackendType.TELEGRAM).firstOrNull() ?: return@launch
            backendAccountDao.update(existing.copy(channelId = channel.chatId))
            _uiState.update {
                it.copy(
                    channelId = channel.chatId,
                    statusMessage = "Selected vault channel: ${channel.title}",
                )
            }
        }
    }

    private suspend fun loadExistingChannels() {
        val channels = tdLib.listAvailableChannels().getOrDefault(emptyList())
        _uiState.update { it.copy(availableChannels = channels) }
    }

    fun autoRestoreWithVaultPassword(vaultPassword: String) {
        if (vaultPassword.length < 6) {
            _uiState.update { it.copy(statusMessage = "Enter your Vault Password (at least 6 characters).") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, statusMessage = "Searching your private Telegram channel for your backup...") }
            val candidates = buildList {
                _uiState.value.channelId?.let { add(it) }
                _uiState.value.availableChannels
                    .filter { it.title.contains("CloudVault", ignoreCase = true) }
                    .forEach { if (it.chatId !in this) add(it.chatId) }
            }
            if (candidates.isEmpty()) {
                _uiState.update { it.copy(isBusy = false, statusMessage = "No CloudVault Backup channel found yet.") }
                return@launch
            }

            var foundPair: Pair<Long, Long>? = null
            for (chatId in candidates) {
                val msgId = tdLib.findLatestSnapshotMessage(chatId).getOrNull()
                if (msgId != null) {
                    foundPair = chatId to msgId
                    break
                }
            }
            if (foundPair == null) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "No backup snapshot found in your Telegram channel yet. (If your snapshot is in Google Drive, use Settings -> Restore Backup File.)",
                    )
                }
                return@launch
            }

            val (chatId, messageId) = foundPair
            val tempFile = File.createTempFile("tg_snap_", ".enc.json", context.cacheDir)
            try {
                tdLib.downloadMessageDocument(
                    chatId = chatId,
                    messageId = messageId,
                    destination = tempFile,
                    onProgress = { _, _ -> },
                ).getOrThrow()

                val summary = metadataSnapshotManager.restoreFromEncryptedFileWithPassword(
                    sourceFile = tempFile,
                    password = vaultPassword,
                    onlyUploaded = true,
                ).getOrThrow()

                // Point active Telegram account to the channel that held the backup
                backendAccountDao.getByType(BackendType.TELEGRAM).firstOrNull()?.let { existing ->
                    if (existing.channelId != chatId) {
                        backendAccountDao.update(existing.copy(channelId = chatId))
                    }
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        channelId = chatId,
                        statusMessage = "Restored ${summary.restoredCount} backed-up file(s) to Gallery! (Un-uploaded files excluded.)",
                    )
                }
            } catch (err: Throwable) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "Could not unlock backup (check your Vault Password): ${err.message}",
                    )
                }
            } finally {
                tempFile.delete()
            }
        }
    }

    private suspend fun ensureTelegramAccountAndChannel(ready: TelegramAuthState.Ready) {
        val existing = backendAccountDao.getByType(BackendType.TELEGRAM).firstOrNull()
        if (existing?.channelId != null) {
            _uiState.update { it.copy(channelId = existing.channelId) }
            return
        }

        // On a new phone, reuse the user's existing private CloudVault Backup channel before creating a new one
        val existingChannels = tdLib.listAvailableChannels().getOrDefault(emptyList())
        val reusedChannel = existingChannels.firstOrNull {
            it.title.equals("CloudVault Backup", ignoreCase = true)
        } ?: existingChannels.firstOrNull {
            it.title.contains("CloudVault", ignoreCase = true)
        }

        val channelResult = if (reusedChannel != null) {
            Result.success(reusedChannel.chatId)
        } else {
            tdLib.createPrivateBackupChannel()
        }
        val channelId = channelResult.getOrNull()
        val accounts = backendAccountDao.getAll()
        val nextPriority = (accounts.maxOfOrNull { it.priority } ?: -1) + 1

        val account = existing?.copy(
            displayName = "Telegram (${ready.displayName})",
            accountIdentifier = "tg-${ready.userId}",
            isAuthenticated = true,
            isEnabled = true,
            status = AccountStatus.ACTIVE,
            authMode = BackendAccountEntity.AUTH_MODE_TDLIB_SESSION,
            channelId = channelId ?: existing.channelId,
        ) ?: BackendAccountEntity(
            backendType = BackendType.TELEGRAM,
            displayName = "Telegram (${ready.displayName})",
            accountIdentifier = "tg-${ready.userId}",
            priority = nextPriority,
            isEnabled = true,
            isAuthenticated = true,
            capBytes = null,
            totalBytes = Long.MAX_VALUE,
            status = AccountStatus.ACTIVE,
            authMode = BackendAccountEntity.AUTH_MODE_TDLIB_SESSION,
            channelId = channelId,
        )
        backendAccountDao.upsert(account)
        _uiState.update {
            it.copy(
                channelId = channelId,
                statusMessage = channelResult.exceptionOrNull()?.message
                    ?: "Private channel ready for backups",
            )
        }
    }
}
