package com.cloudvault.app.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.remote.telegram.TdLibClientManager
import com.cloudvault.app.data.remote.telegram.TelegramAuthState
import com.cloudvault.app.data.remote.telegram.TelegramChannelInfo
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    private val tdLib: TdLibClientManager,
    private val backendAccountDao: BackendAccountDao,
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

    private suspend fun ensureTelegramAccountAndChannel(ready: TelegramAuthState.Ready) {
        val existing = backendAccountDao.getByType(BackendType.TELEGRAM).firstOrNull()
        if (existing?.channelId != null) {
            _uiState.update { it.copy(channelId = existing.channelId) }
            return
        }

        val channelResult = tdLib.createPrivateBackupChannel()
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
