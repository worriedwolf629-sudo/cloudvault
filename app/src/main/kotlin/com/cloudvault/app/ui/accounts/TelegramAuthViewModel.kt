package com.cloudvault.app.ui.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.remote.telegram.TdLibClientManager
import com.cloudvault.app.data.remote.telegram.TelegramAuthState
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
                }
            }
        }
    }

    fun startTdLib() {
        tdLib.ensureStarted()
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

