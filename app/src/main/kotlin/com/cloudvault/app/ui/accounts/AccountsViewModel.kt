package com.cloudvault.app.ui.accounts

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.remote.drive.DriveAuthStepResult
import com.cloudvault.app.data.remote.drive.GoogleDriveAuthManager
import com.cloudvault.app.data.remote.drive.GoogleDrivePoolAdapter
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.router.DrivePoolQuotaSummary
import com.cloudvault.app.domain.router.HybridStorageRouter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PendingDriveConsent(
    val email: String,
    val displayName: String,
    val pendingIntent: PendingIntent,
)

data class AccountsUiState(
    val accounts: List<BackendAccountEntity> = emptyList(),
    val drivePoolSummary: DrivePoolQuotaSummary = DrivePoolQuotaSummary(0, 0L, 0L, 0L, 0L, 0.0),
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val pendingDriveConsent: PendingDriveConsent? = null,
)

@HiltViewModel
class AccountsViewModel @Inject constructor(
    private val backendAccountDao: BackendAccountDao,
    private val driveAuthManager: GoogleDriveAuthManager,
    private val drivePoolAdapter: GoogleDrivePoolAdapter,
    private val hybridStorageRouter: HybridStorageRouter,
    private val backendRegistry: BackendRegistry,
) : ViewModel() {

    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)
    private val consent = MutableStateFlow<PendingDriveConsent?>(null)

    val uiState: StateFlow<AccountsUiState> = combine(
        backendAccountDao.observeAll(),
        busy,
        message,
        consent,
    ) { accounts, isBusy, msg, pendingConsent ->
        AccountsUiState(
            accounts = accounts,
            drivePoolSummary = hybridStorageRouter.computeDrivePoolSummary(accounts),
            isBusy = isBusy,
            statusMessage = msg,
            pendingDriveConsent = pendingConsent,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AccountsUiState(),
    )

    fun addGoogleDriveAccount(activity: Activity) {
        viewModelScope.launch {
            busy.value = true
            message.value = null
            when (val res = driveAuthManager.pickAccountAndAuthorize(activity)) {
                is DriveAuthStepResult.Authorized -> {
                    saveAuthorizedDriveAccount(res.email, res.displayName, res.accessToken)
                }
                is DriveAuthStepResult.ResolutionRequired -> {
                    consent.value = PendingDriveConsent(
                        email = res.email,
                        displayName = res.displayName,
                        pendingIntent = res.pendingIntent,
                    )
                    busy.value = false
                }
                is DriveAuthStepResult.NeedsClientId -> {
                    message.value = res.message
                    busy.value = false
                }
                is DriveAuthStepResult.Error -> {
                    message.value = res.message
                    busy.value = false
                }
            }
        }
    }

    fun linkByoDriveRefreshAccount(
        email: String,
        clientId: String,
        clientSecret: String,
        refreshToken: String,
    ) {
        viewModelScope.launch {
            busy.value = true
            val res = drivePoolAdapter.authenticate(
                mapOf(
                    "email" to email,
                    "clientId" to clientId,
                    "clientSecret" to clientSecret,
                    "refreshToken" to refreshToken,
                ),
            )
            message.value = res.fold(
                onSuccess = {
                    runCatching { drivePoolAdapter.healthCheck() }
                    "Linked BYO Google Drive account: $email"
                },
                onFailure = { err -> err.message ?: "Failed to link BYO Drive account" },
            )
            busy.value = false
        }
    }

    fun onDriveConsentResult(activity: Activity, data: Intent?, approved: Boolean) {
        val pending = consent.value ?: return
        consent.value = null
        if (!approved) {
            message.value = "Google Drive permission cancelled for ${pending.email}"
            return
        }

        viewModelScope.launch {
            busy.value = true
            when (
                val res = driveAuthManager.extractAuthorizationFromIntent(
                    activity = activity,
                    data = data,
                    email = pending.email,
                    displayName = pending.displayName,
                )
            ) {
                is DriveAuthStepResult.Authorized -> {
                    saveAuthorizedDriveAccount(res.email, res.displayName, res.accessToken)
                }
                is DriveAuthStepResult.Error -> {
                    message.value = res.message
                    busy.value = false
                }
                else -> busy.value = false
            }
        }
    }

    private suspend fun saveAuthorizedDriveAccount(
        email: String,
        displayName: String,
        accessToken: String,
    ) {
        val existing = backendAccountDao.getByType(BackendType.GOOGLE_DRIVE)
            .firstOrNull { it.accountIdentifier.equals(email, ignoreCase = true) }
        val all = backendAccountDao.getAll()
        val nextPriority = (all.maxOfOrNull { it.priority } ?: -1) + 1
        val encrypted = driveAuthManager.encryptToken(accessToken)

        val account = existing?.copy(
            displayName = displayName,
            isAuthenticated = true,
            isEnabled = true,
            status = AccountStatus.ACTIVE,
            rateLimitedUntilMillis = null,
            encryptedCredentials = encrypted,
        ) ?: BackendAccountEntity(
            backendType = BackendType.GOOGLE_DRIVE,
            displayName = displayName,
            accountIdentifier = email,
            priority = nextPriority,
            isEnabled = true,
            isAuthenticated = true,
            capBytes = BackendAccountEntity.DEFAULT_DRIVE_CAP_BYTES,
            totalBytes = 15L * 1024L * 1024L * 1024L,
            encryptedCredentials = encrypted,
            status = AccountStatus.ACTIVE,
            authMode = BackendAccountEntity.AUTH_MODE_CREDENTIAL_MANAGER,
        )

        val id = backendAccountDao.upsert(account)
        val saved = backendAccountDao.getById(id) ?: account.copy(id = id)
        syncSingleAccountQuota(saved)
        message.value = "Connected Google Drive: $email"
        busy.value = false
    }

    fun refreshAllQuotas() {
        viewModelScope.launch {
            busy.value = true
            val accounts = backendAccountDao.getAll()
            accounts.filter { it.isAuthenticated }.forEach { syncSingleAccountQuota(it) }
            runCatching { drivePoolAdapter.healthCheck() }
            message.value = "Account quotas & health synced"
            busy.value = false
        }
    }

    private suspend fun syncSingleAccountQuota(account: BackendAccountEntity) {
        val backend = backendRegistry.getOrNull(account.backendType) ?: return
        backend.getQuota(account).onSuccess { quota ->
            backendAccountDao.updateQuota(
                id = account.id,
                usedBytes = quota.usedBytes,
                totalBytes = quota.totalBytes,
                appUsedBytes = account.appUsedBytes,
                syncedAt = System.currentTimeMillis(),
            )
            backendAccountDao.updateStatus(account.id, AccountStatus.ACTIVE, null)
        }
    }

    fun movePriorityUp(account: BackendAccountEntity) {
        reorderAccount(account, delta = -1)
    }

    fun movePriorityDown(account: BackendAccountEntity) {
        reorderAccount(account, delta = +1)
    }

    private fun reorderAccount(account: BackendAccountEntity, delta: Int) {
        viewModelScope.launch {
            val ordered = backendAccountDao.getAll().sortedBy { it.priority }.toMutableList()
            val idx = ordered.indexOfFirst { it.id == account.id }
            val targetIdx = idx + delta
            if (idx !in ordered.indices || targetIdx !in ordered.indices) return@launch
            val swapped = ordered.removeAt(idx)
            ordered.add(targetIdx, swapped)
            val reindexed = ordered.mapIndexed { newPriority, item -> item.copy(priority = newPriority) }
            backendAccountDao.updateAll(reindexed)
        }
    }

    fun setAccountEnabled(account: BackendAccountEntity, enabled: Boolean) {
        viewModelScope.launch {
            backendAccountDao.update(account.copy(isEnabled = enabled))
        }
    }

    fun updateCapGb(account: BackendAccountEntity, capGb: Long?) {
        // Only Google Drive / Gmail accounts have a storage cap; Telegram is always unlimited.
        val capBytes = if (account.backendType == BackendType.TELEGRAM) {
            null
        } else {
            capGb?.takeIf { it > 0L }?.let { it * 1024L * 1024L * 1024L }
        }
        viewModelScope.launch {
            backendAccountDao.update(account.copy(capBytes = capBytes))
        }
    }

    fun removeAccount(account: BackendAccountEntity) {
        viewModelScope.launch {
            backendAccountDao.deleteById(account.id)
        }
    }
}
