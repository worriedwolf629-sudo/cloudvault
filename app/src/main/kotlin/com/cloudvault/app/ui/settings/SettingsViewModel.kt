package com.cloudvault.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.preferences.UserSettings
import com.cloudvault.app.domain.model.RoutingStrategy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val appPreferences: AppPreferences,
) : ViewModel() {

    val settings: StateFlow<UserSettings> = appPreferences.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserSettings(),
    )

    fun setRoutingStrategy(strategy: RoutingStrategy) {
        viewModelScope.launch { appPreferences.setRoutingStrategy(strategy) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setWifiOnly(enabled) }
    }

    fun setChargingOnly(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setChargingOnly(enabled) }
    }

    fun setPauseAllUploads(paused: Boolean) {
        viewModelScope.launch { appPreferences.setPauseAllUploads(paused) }
    }

    fun setEncryptionPlaceholderEnabled(enabled: Boolean) {
        viewModelScope.launch { appPreferences.setEncryptionPlaceholderEnabled(enabled) }
    }

    fun setCustomGoogleClientId(clientId: String) {
        viewModelScope.launch { appPreferences.setCustomGoogleClientId(clientId) }
    }

    fun reopenWalkthrough() {
        viewModelScope.launch { appPreferences.setOnboardingCompleted(false) }
    }
}
