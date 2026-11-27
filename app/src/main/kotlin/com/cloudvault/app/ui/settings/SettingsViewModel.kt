package com.cloudvault.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.preferences.UserSettings
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.router.FolderRouteResolver
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsUiState(
    val userSettings: UserSettings = UserSettings(),
    val folderRoutes: List<FolderRouteEntity> = emptyList(),
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appPreferences: AppPreferences,
    private val folderRouteDao: FolderRouteDao,
    private val folderRouteResolver: FolderRouteResolver,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val uploadScheduler: UploadScheduler,
) : ViewModel() {

    init {
        viewModelScope.launch {
            folderRouteDao.insertAllIgnore(folderRouteResolver.defaultRoutes())
        }
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        appPreferences.settings,
        folderRouteDao.observeAll(),
    ) { settings, routes ->
        SettingsUiState(
            userSettings = settings,
            folderRoutes = routes,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun setRoutingStrategy(strategy: RoutingStrategy) {
        viewModelScope.launch { appPreferences.setRoutingStrategy(strategy) }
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

    fun setStrictDeleteVerification(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setStrictDeleteVerification(enabled) }
    }

    fun setEncryptionPlaceholderEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setEncryptionPlaceholderEnabled(enabled) }
    }

    fun setCustomGoogleClientId(clientId: String) {
        viewModelScope.launch { appPreferences.setCustomGoogleClientId(clientId) }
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
